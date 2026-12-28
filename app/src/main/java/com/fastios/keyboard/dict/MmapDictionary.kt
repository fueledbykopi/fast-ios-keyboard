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
 * FKB2 Zero-heap-copy memory-mapped binary dictionary:
 * - O(log N) exact prefix completion + 26-bit Dynamic Hit-Box next-char bitmask
 * - O(log S) Consonant Skeleton lookup ("ktwa" -> "ketawa", "slmt" -> "selamat", "bngt" -> "banget")
 * - O(log D) SymSpell Delete-1 lookup (handles any 1-edit typo including 1st-letter typos in < 0.2 ms)
 * - Stretch/double-letter normalizer ("ketawwaa" -> "ketawa", "laaaugh" -> "laugh")
 * - 2D QWERTY spatial + transposition+neighbor reranking ("lauhf" -> "laugh")
 * - Context Bigram boost + Language-Lock (ID vs EN)
 */
class MmapDictionary(context: Context, assetName: String = "dict_id_en.bin") : Closeable {

    data class ScoredWord(val word: String, val score: Int)

    private var fis: FileInputStream? = null
    private var buffer: MappedByteBuffer? = null

    private var wordCount: Int = 0
    private var bigramCount: Int = 0
    private var skelCount: Int = 0
    private var del1Count: Int = 0

    private var wordOffsetsPos: Int = 32
    private var wordFreqsPos: Int = 32
    private var wordLangsPos: Int = 32
    private var bigramsPos: Int = 32
    private var skelsPos: Int = 32
    private var del1Pos: Int = 32
    private var stringPoolPos: Int = 32

    private val bucketStart = IntArray(26) { -1 }
    private val bucketEnd = IntArray(26) { -1 }

    // Reusable scratch buffers to keep allocations near zero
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
            if (m0 == 'F' && m1 == 'K' && m2 == 'B' && m3 == '2') {
                wordCount = mapped.getInt(4)
                bigramCount = mapped.getInt(8)
                skelCount = mapped.getInt(12)
                del1Count = mapped.getInt(16)
                stringPoolPos = mapped.getInt(20)

                wordOffsetsPos = 32
                wordFreqsPos = wordOffsetsPos + wordCount * 4
                wordLangsPos = wordFreqsPos + wordCount * 2
                bigramsPos = wordLangsPos + wordCount
                skelsPos = bigramsPos + bigramCount * 10
                del1Pos = skelsPos + skelCount * 12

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

    private fun readLang(id: Int): Int {
        val buf = buffer ?: return LANG_BOTH
        return buf.get(wordLangsPos + id).toInt() and 0xFF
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

    fun getWordLang(wordLower: String): Int {
        val id = findWordId(wordLower)
        return if (id >= 0) readLang(id) else 0
    }

    private fun prefixLowerBound(prefixBytes: ByteArray): Int {
        var lo = 0
        var hi = wordCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareWordWithPrefix(mid, prefixBytes) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun prefixUpperBound(loStart: Int, prefixBytes: ByteArray): Int {
        var lo = loStart
        var hi = wordCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (startsWithPrefix(mid, prefixBytes)) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * Returns a 26-bit mask of the most likely next characters ('a'..'z') for Dynamic Hit-Box.
     */
    fun getLikelyNextCharMask(prefixLower: String): Int {
        val buf = buffer ?: return 0
        if (wordCount == 0 || prefixLower.isEmpty()) return 0
        val prefixBytes = prefixLower.toByteArray(StandardCharsets.UTF_8)
        val lo = prefixLowerBound(prefixBytes)
        val hi = prefixUpperBound(lo, prefixBytes)
        if (lo >= hi) return 0

        val charScores = IntArray(26)
        val pLen = prefixBytes.size
        val step = if (hi - lo > 1200) (hi - lo) / 1200 else 1
        var idx = lo
        while (idx < hi) {
            val relOff = buf.getInt(wordOffsetsPos + idx * 4)
            val pos = stringPoolPos + relOff
            val len = buf.get(pos).toInt() and 0xFF
            if (len > pLen) {
                val nextCh = (buf.get(pos + 1 + pLen).toInt() and 0xFF) - 'a'.code
                if (nextCh in 0..25) {
                    val f = readFreq(idx)
                    if (f > charScores[nextCh]) charScores[nextCh] = f
                }
            }
            idx += step
        }

        var mask = 0
        repeat(3) {
            var bestC = -1
            var bestS = 2000
            for (c in 0 until 26) {
                if ((mask and (1 shl c)) == 0 && charScores[c] > bestS) {
                    bestS = charScores[c]
                    bestC = c
                }
            }
            if (bestC >= 0) mask = mask or (1 shl bestC)
        }
        return mask
    }

    /**
     * Context-aware full-range prefix completion:
     * - Scans the entire [lo, hi) prefix range reading only 2-byte freq + 1-byte lang
     * - Boosts words that match a known bigram following `prevWordLower` (e.g. "terima k" -> "kasih", "thank y" -> "you")
     */
    fun suggestPrefix(
        prefixLower: String,
        prevWordLower: String? = null,
        preferredLang: Int = 0,
        limit: Int = 5
    ): List<ScoredWord> {
        if (buffer == null || wordCount == 0 || prefixLower.isEmpty()) return emptyList()
        val prefixBytes = prefixLower.toByteArray(StandardCharsets.UTF_8)
        val lo = prefixLowerBound(prefixBytes)
        val hi = prefixUpperBound(lo, prefixBytes)
        if (lo >= hi) return emptyList()

        val contextNextIds = HashMap<Int, Int>()
        if (!prevWordLower.isNullOrBlank()) {
            collectBigramNextIds(prevWordLower, contextNextIds)
        }

        val pLen = prefixBytes.size
        val topIds = IntArray(limit) { -1 }
        val topScores = IntArray(limit) { -1 }
        var count = 0

        for (idx in lo until hi) {
            if (readWordLen(idx) == pLen) continue
            var score = readFreq(idx)
            if (preferredLang != 0 && (readLang(idx) and preferredLang) != 0) {
                score += 9000
            }
            val biFreq = contextNextIds[idx]
            if (biFreq != null) {
                score += 55_000 + (biFreq / 3)
            }
            if (count < limit || score > topScores[count - 1]) {
                var pos = count - 1
                while (pos >= 0 && topScores[pos] < score) {
                    if (pos + 1 < limit) {
                        topIds[pos + 1] = topIds[pos]
                        topScores[pos + 1] = topScores[pos]
                    }
                    pos--
                }
                val insertAt = pos + 1
                if (insertAt < limit) {
                    topIds[insertAt] = idx
                    topScores[insertAt] = score
                    if (count < limit) count++
                }
            }
        }

        val results = ArrayList<ScoredWord>(count)
        for (i in 0 until count) {
            results.add(ScoredWord(readWord(topIds[i]), topScores[i]))
        }
        return results
    }

    /**
     * Missing-space word splitter (O(L log N), < 0.1 ms):
     * Detects accidentally joined words like "mautanya" -> "mau tanya", "gakbisa" -> "gak bisa", "thankyou" -> "thank you".
     */
    fun suggestWordSplit(typedLower: String): ScoredWord? {
        if (buffer == null || wordCount == 0 || typedLower.length < 5 || typedLower.length > 24) return null
        var bestPhrase: String? = null
        var bestScore = 0

        for (split in 2..(typedLower.length - 2)) {
            val left = typedLower.substring(0, split)
            val right = typedLower.substring(split)
            val leftId = findWordId(left)
            if (leftId < 0) continue
            val leftFreq = readFreq(leftId)
            if (leftFreq < 18_000) continue

            val rightId = findWordId(right)
            if (rightId < 0) continue
            val rightFreq = readFreq(rightId)
            if (rightFreq < 18_000) continue

            // Check if (left, right) is a known bigram for massive confidence boost
            val nextMap = HashMap<Int, Int>()
            collectBigramNextIds(left, nextMap)
            val biFreq = nextMap[rightId]
            val score = if (biFreq != null) {
                125_000 + biFreq
            } else if (leftFreq >= 32_000 && rightFreq >= 32_000) {
                (leftFreq + rightFreq) / 2
            } else {
                0
            }

            if (score > bestScore) {
                bestScore = score
                bestPhrase = "$left $right"
            }
        }
        return bestPhrase?.let { ScoredWord(it, bestScore) }
    }

    /**
     * Ultra-fast hybrid typo & abbreviation engine (FKB2):
     * 1. Stretch normalizer ("ketawwaa" -> "ketawa", "laaaugh" -> "laugh")
     * 2. O(log S) Consonant Skeleton lookup ("ktwa" -> "ketawa", "slmt" -> "selamat")
     * 3. O(log D) SymSpell Delete-1 lookup (handles any 1-edit typo including 1st-letter typos)
     * 4. 2D QWERTY bucket fuzzy scan ("lauhf" -> "laugh", "kyebo" -> "keyboard")
     * 5. Context Bigram reranking + Language-Lock boost
     */
    fun suggestSmartTypos(
        typedLower: String,
        prevWordLower: String?,
        preferredLang: Int,
        limit: Int = 4
    ): List<ScoredWord> {
        if (buffer == null || wordCount == 0 || typedLower.length < 2 || typedLower.length > 26) {
            return emptyList()
        }

        // Map wordId -> best edit cost found
        val candidateIds = HashSet<Int>(48)

        // 1. Stretch/double-letter normalization ("ketawwaa" -> "ketawa")
        val stretched = collapseRepeatedChars(typedLower)
        if (stretched != typedLower) {
            val id = findWordId(stretched)
            if (id >= 0) candidateIds.add(id)
        }

        // 2. O(log S) Consonant Skeleton index ("ktwa" -> "ktw" -> "ketawa")
        val skel = consonantSkeleton(typedLower)
        if (skel.isNotEmpty()) {
            collectHashTableMatches(skelsPos, skelCount, fnv1a64(skel), maxHits = 14, out = candidateIds)
        }

        // 3. O(log D) SymSpell Delete-1 index
        // 3a. Missing-letter typos (typed is already a delete-1 of target, e.g. "elamat" -> "selamat")
        collectHashTableMatches(del1Pos, del1Count, fnv1a64(typedLower), maxHits = 12, out = candidateIds)
        // 3b. Extra-letter / wrong-letter / transposition typos (delete 1 char from typed)
        if (typedLower.length in 3..18) {
            for (i in typedLower.indices) {
                val d1 = typedLower.removeRange(i, i + 1)
                val exactId = findWordId(d1)
                if (exactId >= 0) candidateIds.add(exactId)
                collectHashTableMatches(del1Pos, del1Count, fnv1a64(d1), maxHits = 6, out = candidateIds)
            }
        }

        // 4. Context bigram set for prevWord so context-matching typo candidates jump to #1
        val contextNextIds = HashMap<Int, Int>()
        if (!prevWordLower.isNullOrBlank()) {
            collectBigramNextIds(prevWordLower, contextNextIds)
        }

        val maxCost = when {
            typedLower.length <= 3 -> 4
            typedLower.length <= 5 -> 6
            else -> 8
        }

        val results = ArrayList<ScoredWord>(limit + 1)

        // Score all fast-index candidates first
        for (wid in candidateIds) {
            scoreAndInsertCandidate(wid, typedLower, stretched, maxCost, preferredLang, contextNextIds, limit, results)
        }

        // 5. Fallback / supplement with primary letter bucket scan (catches "lauhf" -> "laugh" & fuzzy prefix "kyebo" -> "keyboard")
        val firstChar = typedLower[0]
        if (firstChar in 'a'..'z') {
            val bucket = firstChar - 'a'
            val start = bucketStart[bucket]
            val end = bucketEnd[bucket]
            if (start >= 0) {
                val typedLen = typedLower.length
                for (wid in start until end) {
                    if (wid in candidateIds) continue
                    val candLen = readWordLen(wid)
                    if (candLen < typedLen - 2 || candLen > typedLen + 5) continue
                    val freq = readFreq(wid)
                    if (results.size >= limit && freq < 1500 && results.last().score > 20_000) continue
                    scoreAndInsertCandidate(wid, typedLower, stretched, maxCost, preferredLang, contextNextIds, limit, results)
                }
            }
        }

        return results
    }

    private fun scoreAndInsertCandidate(
        wid: Int,
        typedLower: String,
        stretched: String,
        maxCost: Int,
        preferredLang: Int,
        contextNextIds: Map<Int, Int>,
        limit: Int,
        results: ArrayList<ScoredWord>
    ) {
        val cand = readWord(wid)
        if (cand == typedLower) return

        var bestCost = maxCost + 1

        // Exact match after stretch normalization (e.g. "ketawwa" -> "ketawa")
        if (cand == stretched) {
            bestCost = 1
        }

        // Subsequence / vowel-drop cost ("ktwa" -> "ketawa" = cost 2)
        if (cand.length > typedLower.length && cand.length <= typedLower.length + 4) {
            val sc = subsequenceCost(typedLower, cand, bestCost - 1)
            if (sc < bestCost) bestCost = sc
        }

        // 2D QWERTY Damerau-Levenshtein ("lauhf" -> "laugh" = cost 3)
        if (abs(cand.length - typedLower.length) <= 2) {
            val ec = weightedDamerauDistance(typedLower, cand, bestCost - 1)
            if (ec < bestCost) bestCost = ec
        }

        // Fuzzy prefix completion ("kyebo" -> "keyboard")
        if (typedLower.length >= 4 && cand.length > typedLower.length && cand.length <= typedLower.length + 5) {
            val pd = weightedDamerauDistance(typedLower, cand.substring(0, typedLower.length), minOf(3, bestCost - 2))
            if (pd <= 3) {
                val cc = pd + 2
                if (cc < bestCost) bestCost = cc
            }
        }

        if (bestCost > maxCost) return

        val freq = readFreq(wid)
        var score = (freq * 14) / (bestCost * bestCost + 3)

        // Language-Lock boost (keep Indonesian typos suggesting Indonesian, English suggesting English)
        if (preferredLang != 0 && (readLang(wid) and preferredLang) != 0) {
            score += 12_000
        }

        // Context Bigram boost (e.g. "mau mkn" -> "mau makan", "jangan ktwa" -> "jangan ketawa")
        val bigramFreq = contextNextIds[wid]
        if (bigramFreq != null) {
            score += 45_000 + (bigramFreq / 4)
        }

        if (results.size < limit || score > results.last().score) {
            insertTopK(results, ScoredWord(cand, score), limit)
        }
    }

    private fun collectHashTableMatches(
        tablePos: Int,
        count: Int,
        targetHash: Long,
        maxHits: Int,
        out: HashSet<Int>
    ) {
        val buf = buffer ?: return
        if (count == 0) return

        // Unsigned 64-bit binary search lower bound
        var lo = 0
        var hi = count
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val midHash = buf.getLong(tablePos + mid * 12)
            if (compareUnsignedLong(midHash, targetHash) < 0) lo = mid + 1 else hi = mid
        }

        var idx = lo
        var hits = 0
        while (idx < count && hits < maxHits) {
            val pos = tablePos + idx * 12
            if (buf.getLong(pos) != targetHash) break
            out.add(buf.getInt(pos + 8))
            idx++
            hits++
        }
    }

    private fun collectBigramNextIds(prevWordLower: String, out: HashMap<Int, Int>) {
        val buf = buffer ?: return
        if (bigramCount == 0) return
        val prevId = findWordId(prevWordLower)
        if (prevId < 0) return

        var lo = 0
        var hi = bigramCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val midPrev = buf.getInt(bigramsPos + mid * 10)
            if (midPrev < prevId) lo = mid + 1 else hi = mid
        }
        var idx = lo
        while (idx < bigramCount) {
            val pos = bigramsPos + idx * 10
            if (buf.getInt(pos) != prevId) break
            val nextId = buf.getInt(pos + 4)
            val freq = buf.getShort(pos + 8).toInt() and 0xFFFF
            out[nextId] = freq
            idx++
        }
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
        while (ci < cLen) {
            cost += if (isVowel(cand[ci])) 1 else 2
            if (cost > maxCost) return maxCost + 1
            ci++
        }
        return cost
    }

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
        const val LANG_ID = 1
        const val LANG_EN = 2
        const val LANG_BOTH = 3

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

        fun collapseRepeatedChars(s: String): String {
            if (s.length < 3) return s
            val sb = StringBuilder(s.length)
            var prev = '\u0000'
            for (ch in s) {
                if (ch != prev) {
                    sb.append(ch)
                    prev = ch
                }
            }
            return sb.toString()
        }

        fun consonantSkeleton(word: String): String {
            if (word.length < 3) return ""
            val sb = StringBuilder(word.length)
            sb.append(word[0])
            for (i in 1 until word.length) {
                val ch = word[i]
                if (!isVowel(ch) && ch != sb[sb.length - 1]) {
                    sb.append(ch)
                }
            }
            return if (sb.length >= 2) sb.toString() else ""
        }

        fun fnv1a64(text: String): Long {
            var h = -3750763034362895579L // 0xCBF29CE484222325 unsigned
            val bytes = text.toByteArray(StandardCharsets.UTF_8)
            for (b in bytes) {
                h = h xor (b.toLong() and 0xFFL)
                h *= 1099511628211L // 0x100000001B3
            }
            return h
        }

        fun compareUnsignedLong(a: Long, b: Long): Int {
            return java.lang.Long.compareUnsigned(a, b)
        }
    }
}
