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
 * - O(log N) exact prefix completion
 * - O(log M) next-word bigram prediction
 * - Vowel-drop / subsequence matching (e.g. "ktwa" -> "ketawa", "slmt" -> "selamat")
 * - 2D QWERTY-aware Damerau-Levenshtein + fuzzy prefix matching (e.g. "lauhf" -> "laugh", "kyebo" -> "keyboard")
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

    // Letter bucket ranges [startIdx, endIdx) for 'a'..'z'
    private val bucketStart = IntArray(26) { -1 }
    private val bucketEnd = IntArray(26) { -1 }

    // Reusable buffers to keep GC allocations near zero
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

    fun isKnownWord(wordLower: String): Boolean = findWordId(wordLower) >= 0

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
        val maxScan = minOf(wordCount, lo + 250)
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
     * Multi-strategy typo & abbreviation matcher:
     * 1. Vowel-drop / subsequence match ("ktwa" -> "ketawa", "slmt" -> "selamat", "bngt" -> "banget")
     * 2. 2D QWERTY-aware Damerau-Levenshtein ("lauhf" -> "laugh", "bida" -> "bisa", "teh" -> "the")
     * 3. Fuzzy prefix completion ("kyebo" -> "keyboard", "selma" -> "selamat")
     */
    fun suggestFuzzy(typedLower: String, limit: Int = 4): List<ScoredWord> {
        if (buffer == null || wordCount == 0 || typedLower.length < 2 || typedLower.length > 26) {
            return emptyList()
        }
        val firstChar = typedLower[0]
        if (firstChar !in 'a'..'z') return emptyList()

        // Scaled edit costs (exact=0, transpose/adjKey/vowelDrop=2, transpose+adjKey=3, farEdit=4)
        val maxCost = when {
            typedLower.length <= 3 -> 4
            typedLower.length <= 5 -> 6
            else -> 8
        }

        val results = ArrayList<ScoredWord>(limit + 1)
        val primaryBucket = firstChar - 'a'
        scanBucketFuzzy(primaryBucket, typedLower, maxCost, firstCharPenalty = 0, limit = limit, results = results)

        // If primary bucket didn't yield strong matches, also check second char (first-2 swap) & first-char neighbors
        val topScore = results.firstOrNull()?.score ?: 0
        if (results.size < limit || topScore < 25_000) {
            val extraBuckets = ArrayList<Int>(5)
            val secondChar = typedLower[1]
            if (secondChar in 'a'..'z' && (secondChar - 'a') != primaryBucket) {
                extraBuckets.add(secondChar - 'a')
            }
            for (nb in qwertyNeighbors(firstChar)) {
                val b = nb - 'a'
                if (b in 0..25 && b != primaryBucket && b !in extraBuckets) {
                    extraBuckets.add(b)
                }
            }
            for (b in extraBuckets) {
                scanBucketFuzzy(b, typedLower, maxCost - 1, firstCharPenalty = 2, limit = limit, results = results)
            }
        }
        return results
    }

    private fun scanBucketFuzzy(
        bucket: Int,
        typedLower: String,
        maxCost: Int,
        firstCharPenalty: Int,
        limit: Int,
        results: ArrayList<ScoredWord>
    ) {
        val start = bucketStart[bucket]
        val end = bucketEnd[bucket]
        if (start < 0) return

        val typedLen = typedLower.length
        for (idx in start until end) {
            val candLen = readWordLen(idx)
            if (candLen < 2 || candLen > 28) continue
            // Quick length filter: allow longer words for vowel-drop / fuzzy-prefix completion
            if (candLen < typedLen - 2 || candLen > typedLen + 5) continue

            val freq = readFreq(idx)
            // Skip very rare words when we already have strong results
            if (results.size >= limit && freq < 1200 && results.last().score > 12_000) continue

            val cand = readWord(idx)
            if (cand == typedLower) continue

            var bestCost = maxCost + 1

            // Strategy A: Vowel-drop / ordered subsequence (e.g. "ktwa" -> "ketawa", "slmt" -> "selamat")
            if (firstCharPenalty == 0 && candLen > typedLen && candLen <= typedLen + 4) {
                val subCost = subsequenceCost(typedLower, cand, maxCost)
                if (subCost < bestCost) bestCost = subCost
            }

            // Strategy B: Full-word 2D QWERTY Damerau-Levenshtein ("lauhf" -> "laugh", "bida" -> "bisa")
            if (abs(candLen - typedLen) <= 2) {
                val editCost = weightedDamerauDistance(typedLower, cand, bestCost - 1)
                if (editCost < bestCost) bestCost = editCost
            }

            // Strategy C: Fuzzy prefix completion ("kyebo" -> "keyboard", "selma" -> "selamat")
            if (typedLen >= 4 && candLen > typedLen && candLen <= typedLen + 5 && firstCharPenalty == 0) {
                val prefDist = weightedDamerauDistance(typedLower, cand.substring(0, typedLen), minOf(3, bestCost - 2))
                if (prefDist <= 3) {
                    val compCost = prefDist + 2
                    if (compCost < bestCost) bestCost = compCost
                }
            }

            if (bestCost <= maxCost) {
                val totalCost = bestCost + firstCharPenalty
                // Favor low edit cost strongly, then high word frequency
                val score = (freq * 12) / (totalCost * totalCost + 3)
                if (results.size < limit || score > results.last().score) {
                    insertTopK(results, ScoredWord(cand, score), limit)
                }
            }
        }
    }

    /**
     * Checks if `typed` is an ordered subsequence of `cand` (with matching first letter).
     * Skipped vowels cost 1, skipped consonants cost 3.
     * Example: "ktwa" in "ketawa" skips 'e'(1) + 'a'(1) => cost 2!
     */
    fun subsequenceCost(typed: String, cand: String, maxCost: Int): Int {
        if (typed[0] != cand[0]) return maxCost + 1
        var ti = 1
        var ci = 1
        var cost = 0
        val tLen = typed.length
        val cLen = cand.length

        while (ti < tLen && ci < cLen) {
            if (typed[ti] == cand[ci]) {
                ti++
                ci++
            } else {
                cost += if (isVowel(cand[ci])) 1 else 3
                if (cost > maxCost) return maxCost + 1
                ci++
            }
        }
        if (ti < tLen) return maxCost + 1
        // Account for any trailing chars in cand
        while (ci < cLen) {
            cost += if (isVowel(cand[ci])) 1 else 2
            if (cost > maxCost) return maxCost + 1
            ci++
        }
        return cost
    }

    /**
     * Weighted Damerau-Levenshtein with QWERTY spatial awareness + transposition+neighbor support.
     * Costs:
     * - exact = 0
     * - adjacent QWERTY key = 2
     * - transposition (ab <-> ba) = 2
     * - transposition + adjacent QWERTY key ("lauhf" -> "laugh") = 3
     * - vowel insertion/deletion = 2
     * - near QWERTY key (dist <= 2.1) = 3
     * - far substitution / consonant insertion/deletion = 4
     */
    fun weightedDamerauDistance(a: String, b: String, maxCost: Int): Int {
        val m = a.length
        val n = b.length
        if (m > 48 || n > 48 || maxCost < 0) return maxCost + 1

        dpPrev1[0] = 0
        for (j in 1..n) {
            dpPrev1[j] = dpPrev1[j - 1] + if (isVowel(b[j - 1])) 2 else 4
        }

        for (i in 1..m) {
            val ai = a[i - 1]
            dpCurr[0] = dpPrev1[0] + if (isVowel(ai)) 2 else 4
            var rowMin = dpCurr[0]

            for (j in 1..n) {
                val bj = b[j - 1]
                val subCost = when {
                    ai == bj -> 0
                    areQwertyNeighbors(ai, bj) -> 2
                    areQwertyNear(ai, bj) -> 3
                    else -> 4
                }
                val delCost = if (isVowel(ai)) 2 else 4
                val insCost = if (isVowel(bj)) 2 else 4

                var best = minOf(
                    dpPrev1[j] + delCost,
                    dpCurr[j - 1] + insCost,
                    dpPrev1[j - 1] + subCost
                )

                // Adjacent transposition (e.g. "teh" -> "the", "lauhg" -> "laugh")
                // AND transposition + neighbor key (e.g. "lauhf" -> "laugh")
                if (i > 1 && j > 1) {
                    val prevA = a[i - 2]
                    val prevB = b[j - 2]
                    if (ai == prevB && prevA == bj) {
                        val trans = dpPrev2[j - 2] + 2
                        if (trans < best) best = trans
                    } else if ((prevA == bj && areQwertyNeighbors(ai, prevB)) ||
                        (ai == prevB && areQwertyNeighbors(prevA, bj))
                    ) {
                        val transAdj = dpPrev2[j - 2] + 3
                        if (transAdj < best) best = transAdj
                    }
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
        private val KEY_POS = mapOf(
            'q' to (0f to 0f), 'w' to (0f to 1f), 'e' to (0f to 2f), 'r' to (0f to 3f), 't' to (0f to 4f),
            'y' to (0f to 5f), 'u' to (0f to 6f), 'i' to (0f to 7f), 'o' to (0f to 8f), 'p' to (0f to 9f),
            'a' to (1f to 0.5f), 's' to (1f to 1.5f), 'd' to (1f to 2.5f), 'f' to (1f to 3.5f),
            'g' to (1f to 4.5f), 'h' to (1f to 5.5f), 'j' to (1f to 6.5f), 'k' to (1f to 7.5f), 'l' to (1f to 8.5f),
            'z' to (2f to 1.5f), 'x' to (2f to 2.5f), 'c' to (2f to 3.5f), 'v' to (2f to 4.5f),
            'b' to (2f to 5.5f), 'n' to (2f to 6.5f), 'm' to (2f to 7.5f)
        )

        private val NEIGHBORS = mapOf(
            'q' to "wa", 'w' to "qesa", 'e' to "wrds", 'r' to "etfd", 't' to "rygf",
            'y' to "tuhg", 'u' to "yijh", 'i' to "uokj", 'o' to "iplk", 'p' to "ol",
            'a' to "qwsz", 's' to "awedxz", 'd' to "serfcx", 'f' to "drtgvc",
            'g' to "ftyhbv", 'h' to "gyujnb", 'j' to "huikmn", 'k' to "jiolm", 'l' to "kop",
            'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb",
            'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
        )

        fun isVowel(c: Char): Boolean = c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u'

        fun qwertyNeighbors(c: Char): String = NEIGHBORS[c] ?: ""

        fun areQwertyNeighbors(a: Char, b: Char): Boolean {
            val n = NEIGHBORS[a] ?: return false
            return n.indexOf(b) >= 0
        }

        fun areQwertyNear(a: Char, b: Char): Boolean {
            val pa = KEY_POS[a] ?: return false
            val pb = KEY_POS[b] ?: return false
            val dr = pa.first - pb.first
            val dc = pa.second - pb.second
            return (dr * dr + dc * dc) <= 4.5f
        }
    }
}
