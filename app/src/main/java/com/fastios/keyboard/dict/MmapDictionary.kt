package com.fastios.keyboard.dict

import android.content.Context
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import kotlin.math.abs

/**
 * Zero-heap-copy memory-mapped binary dictionary (FKB1 format).
 * Supports:
 * - O(log N) exact prefix search
 * - O(log M) next-word bigram lookup
 * - Fast QWERTY-aware Damerau-Levenshtein typo suggestions (< 1 ms, zero autocorrect)
 */
class MmapDictionary(context: Context, assetName: String = "dict_id_en.bin") : Closeable {

    data class ScoredWord(val word: String, val score: Int)

    private var fis: FileInputStream? = null
    private var buffer: MappedByteBuffer? = null
    private var wordCount: Int = 0
    private var bigramCount: Int = 0
    private var wordOffsetsPos: Int = 16
    private var wordFreqsPos: Int = 16
    private var bigramsPos: Int = 16
    private var stringPoolPos: Int = 16

    // Letter bucket ranges [startIdx, endIdx) for 'a'..'z' so fuzzy scan is instant
    private val bucketStart = IntArray(26) { -1 }
    private val bucketEnd = IntArray(26) { -1 }

    // Reusable buffers to avoid GC allocations on keystrokes
    private val scratch = ByteArray(64)
    private val dpPrev2 = IntArray(52)
    private val dpPrev1 = IntArray(52)
    private val dpCurr = IntArray(52)

    init {
        try {
            val afd = context.assets.openFd(assetName)
            val stream = FileInputStream(afd.fileDescriptor)
            val mapped = stream.channel.map(
                FileChannel.MapMode.READ_ONLY,
                afd.startOffset,
                afd.length
            )
            mapped.order(ByteOrder.LITTLE_ENDIAN)

            val m0 = mapped.get(0).toInt().toChar()
            val m1 = mapped.get(1).toInt().toChar()
            val m2 = mapped.get(2).toInt().toChar()
            val m3 = mapped.get(3).toInt().toChar()
            if (m0 == 'F' && m1 == 'K' && m2 == 'B' && m3 == '1') {
                wordCount = mapped.getInt(4)
                bigramCount = mapped.getInt(8)
                stringPoolPos = mapped.getInt(12)
                wordOffsetsPos = 16
                wordFreqsPos = wordOffsetsPos + wordCount * 4
                bigramsPos = wordFreqsPos + wordCount * 2
                buffer = mapped
                fis = stream
                buildLetterBuckets()
            } else {
                stream.close()
            }
            afd.close()
        } catch (_: Throwable) {
        }
    }

    private fun buildLetterBuckets() {
        val buf = buffer ?: return
        for (c in 0 until 26) {
            val ch = ('a'.code + c).toByte()
            val nextCh = ('a'.code + c + 1).toByte()
            val start = lowerBoundSingleByte(buf, ch)
            val end = lowerBoundSingleByte(buf, nextCh)
            if (start < end) {
                bucketStart[c] = start
                bucketEnd[c] = end
            }
        }
    }

    private fun lowerBoundSingleByte(buf: MappedByteBuffer, target: Byte): Int {
        var lo = 0
        var hi = wordCount
        val t = target.toInt() and 0xFF
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val relOff = buf.getInt(wordOffsetsPos + mid * 4)
            val pos = stringPoolPos + relOff
            val len = buf.get(pos).toInt() and 0xFF
            val first = if (len > 0) buf.get(pos + 1).toInt() and 0xFF else 0
            if (first < t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun readWord(id: Int): String {
        val buf = buffer ?: return ""
        val relOff = buf.getInt(wordOffsetsPos + id * 4)
        val pos = stringPoolPos + relOff
        val len = buf.get(pos).toInt() and 0xFF
        val safeLen = len.coerceAtMost(scratch.size)
        for (i in 0 until safeLen) {
            scratch[i] = buf.get(pos + 1 + i)
        }
        return String(scratch, 0, safeLen, StandardCharsets.UTF_8)
    }

    private fun readWordLen(id: Int): Int {
        val buf = buffer ?: return 0
        val relOff = buf.getInt(wordOffsetsPos + id * 4)
        return buf.get(stringPoolPos + relOff).toInt() and 0xFF
    }

    private fun readFreq(id: Int): Int {
        val buf = buffer ?: return 0
        return buf.getShort(wordFreqsPos + id * 2).toInt() and 0xFFFF
    }

    private fun compareWordWithPrefix(id: Int, prefixBytes: ByteArray): Int {
        val buf = buffer ?: return 0
        val relOff = buf.getInt(wordOffsetsPos + id * 4)
        val pos = stringPoolPos + relOff
        val len = buf.get(pos).toInt() and 0xFF
        val minLen = minOf(len, prefixBytes.size)
        for (i in 0 until minLen) {
            val a = buf.get(pos + 1 + i).toInt() and 0xFF
            val b = prefixBytes[i].toInt() and 0xFF
            if (a != b) return a - b
        }
        return len - prefixBytes.size
    }

    private fun startsWithPrefix(id: Int, prefixBytes: ByteArray): Boolean {
        val buf = buffer ?: return false
        val relOff = buf.getInt(wordOffsetsPos + id * 4)
        val pos = stringPoolPos + relOff
        val len = buf.get(pos).toInt() and 0xFF
        if (len < prefixBytes.size) return false
        for (i in prefixBytes.indices) {
            if (buf.get(pos + 1 + i) != prefixBytes[i]) return false
        }
        return true
    }

    fun findWordId(wordLower: String): Int {
        if (buffer == null || wordCount == 0) return -1
        val keyBytes = wordLower.toByteArray(StandardCharsets.UTF_8)
        var lo = 0
        var hi = wordCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareWordWithPrefix(mid, keyBytes)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    fun suggestPrefix(prefixLower: String, limit: Int = 5): List<ScoredWord> {
        if (buffer == null || wordCount == 0 || prefixLower.isEmpty()) return emptyList()
        val prefixBytes = prefixLower.toByteArray(StandardCharsets.UTF_8)

        var lo = 0
        var hi = wordCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareWordWithPrefix(mid, prefixBytes) < 0) lo = mid + 1 else hi = mid
        }

        val results = ArrayList<ScoredWord>(limit + 1)
        var idx = lo
        val maxScan = minOf(wordCount, lo + 160)
        while (idx < maxScan && startsWithPrefix(idx, prefixBytes)) {
            val freq = readFreq(idx)
            if (results.size < limit || freq > results.last().score) {
                val word = readWord(idx)
                if (word != prefixLower) {
                    insertTopK(results, ScoredWord(word, freq), limit)
                }
            }
            idx++
        }
        return results
    }

    /**
     * Fast typo-tolerant fuzzy suggestion (handles missing/extra/transposed/neighbor-key typos).
     * Scans only buckets for the first letter and its immediate QWERTY neighbors.
     */
    fun suggestFuzzy(typedLower: String, limit: Int = 4): List<ScoredWord> {
        if (buffer == null || wordCount == 0 || typedLower.length < 2 || typedLower.length > 28) {
            return emptyList()
        }
        val firstChar = typedLower[0]
        if (firstChar !in 'a'..'z') return emptyList()

        val maxCost = if (typedLower.length <= 4) 2 else 4 // cost units: 1 = neighbor typo, 2 = full edit
        val maxLenDiff = if (typedLower.length <= 4) 1 else 2

        val bucketsToScan = ArrayList<Int>(6)
        bucketsToScan.add(firstChar - 'a')
        // Also check QWERTY neighbors of first letter (in case user mistyped the very first char)
        for (nb in qwertyNeighbors(firstChar)) {
            if (nb in 'a'..'z') bucketsToScan.add(nb - 'a')
        }
        // If user swapped first two chars (e.g. "eslamat" -> "selamat"), also check second char's bucket
        val secondChar = typedLower[1]
        if (secondChar in 'a'..'z' && (secondChar - 'a') !in bucketsToScan) {
            bucketsToScan.add(secondChar - 'a')
        }

        val results = ArrayList<ScoredWord>(limit + 1)
        val typedLen = typedLower.length

        for (b in bucketsToScan) {
            val start = bucketStart[b]
            val end = bucketEnd[b]
            if (start < 0) continue

            val firstCharPenalty = if (b == firstChar - 'a') 0 else 1
            for (idx in start until end) {
                val candLen = readWordLen(idx)
                if (abs(candLen - typedLen) > maxLenDiff || candLen < 2 || candLen > 48) continue

                val cand = readWord(idx)
                if (cand == typedLower) continue

                val cost = weightedDamerauDistance(typedLower, cand, maxCost)
                if (cost in 1..maxCost) {
                    val freq = readFreq(idx)
                    // Lower edit cost & higher word frequency win
                    val effectiveCost = cost + firstCharPenalty
                    val score = (freq * 10) / (effectiveCost * effectiveCost + 2)
                    if (results.size < limit || score > results.last().score) {
                        insertTopK(results, ScoredWord(cand, score), limit)
                    }
                }
            }
        }
        return results
    }

    fun suggestNextWords(prevWordLower: String, limit: Int = 4): List<ScoredWord> {
        val buf = buffer ?: return emptyList()
        if (bigramCount == 0 || prevWordLower.isEmpty()) return emptyList()
        val prevId = findWordId(prevWordLower)
        if (prevId < 0) return emptyList()

        var lo = 0
        var hi = bigramCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val midPrev = buf.getInt(bigramsPos + mid * 10)
            if (midPrev < prevId) lo = mid + 1 else hi = mid
        }

        val out = ArrayList<ScoredWord>(limit)
        var idx = lo
        while (idx < bigramCount && out.size < limit) {
            val entryPos = bigramsPos + idx * 10
            if (buf.getInt(entryPos) != prevId) break
            val nextId = buf.getInt(entryPos + 4)
            val freq = buf.getShort(entryPos + 8).toInt() and 0xFFFF
            out.add(ScoredWord(readWord(nextId), freq))
            idx++
        }
        return out
    }

    /**
     * Weighted Damerau-Levenshtein distance with early exit:
     * - Exact char match: 0
     * - QWERTY adjacent key substitution: 1
     * - Non-adjacent substitution / insertion / deletion / transposition: 2
     */
    fun weightedDamerauDistance(a: String, b: String, maxCost: Int): Int {
        val m = a.length
        val n = b.length
        if (m > 48 || n > 48) return maxCost + 1

        for (j in 0..n) dpPrev1[j] = j * 2

        for (i in 1..m) {
            dpCurr[0] = i * 2
            var rowMin = dpCurr[0]
            val ai = a[i - 1]
            for (j in 1..n) {
                val bj = b[j - 1]
                val subCost = when {
                    ai == bj -> 0
                    areQwertyNeighbors(ai, bj) -> 1
                    else -> 2
                }
                var best = minOf(
                    dpPrev1[j] + 2,       // deletion
                    dpCurr[j - 1] + 2,    // insertion
                    dpPrev1[j - 1] + subCost
                )
                // Adjacent transposition (e.g. "selmat" / "teh" -> "the")
                if (i > 1 && j > 1 && ai == b[j - 2] && a[i - 2] == bj) {
                    val trans = dpPrev2[j - 2] + 2
                    if (trans < best) best = trans
                }
                dpCurr[j] = best
                if (best < rowMin) rowMin = best
            }
            if (rowMin > maxCost) return maxCost + 1

            System.arraycopy(dpPrev1, 0, dpPrev2, 0, n + 1)
            System.arraycopy(dpCurr, 0, dpPrev1, 0, n + 1)
        }
        return dpPrev1[n]
    }

    private fun insertTopK(list: ArrayList<ScoredWord>, item: ScoredWord, k: Int) {
        var i = list.size - 1
        while (i >= 0 && list[i].score < item.score) {
            i--
        }
        val insertPos = i + 1
        if (insertPos < k) {
            list.add(insertPos, item)
            if (list.size > k) {
                list.removeAt(list.size - 1)
            }
        }
    }

    override fun close() {
        try {
            fis?.close()
        } catch (_: Throwable) {
        }
        buffer = null
        fis = null
    }

    companion object {
        private val NEIGHBORS = mapOf(
            'q' to "wa", 'w' to "qesa", 'e' to "wrds", 'r' to "etfd", 't' to "rygf",
            'y' to "tuhg", 'u' to "yijh", 'i' to "uokj", 'o' to "iplk", 'p' to "ol",
            'a' to "qwsz", 's' to "awedxz", 'd' to "serfcx", 'f' to "drtgvc",
            'g' to "ftyhbv", 'h' to "gyujnb", 'j' to "huikmn", 'k' to "jiolm", 'l' to "kop",
            'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb",
            'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
        )

        fun qwertyNeighbors(c: Char): String = NEIGHBORS[c] ?: ""

        fun areQwertyNeighbors(a: Char, b: Char): Boolean {
            val n = NEIGHBORS[a] ?: return false
            return n.indexOf(b) >= 0
        }
    }
}
