package com.fastios.keyboard.dict

import android.content.Context
import com.fastios.keyboard.data.FastKeyboardDb
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class SuggestionItem(
    val display: String,
    val insertText: String,
    val replaceCurrentWord: Boolean,
    val isShortcut: Boolean = false,
    val isUndo: Boolean = false,
    val isSelectionRepair: Boolean = false
)

/**
 * FKB3 Prediction Engine v2 (v1.5.0):
 * - Context Prediction v2: Interpolated Trigram + Bigram + Skip-Bigram + 2-Word Language Lock + Instant RAM Learning
 * - Typo Repair v2: Phonetic + Double-Letter + Shorthand/Common-Typo Map + Word-Split
 * - Highlight / Selection Repair v2: Beam Search with Real-Word Typo Repair ("saya mau makam" -> "saya mau makan")
 *   and Accidental-Space Merge ("se lamat pa gi" -> "selamat pagi")
 */
class PredictionEngine(
    context: Context,
    private val db: FastKeyboardDb
) : Closeable {

    private val mmapDict = MmapDictionary(context)
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val userWords = ConcurrentHashMap<String, Int>()
    private val userBigrams = ConcurrentHashMap<String, MutableList<Pair<String, Int>>>()
    private val userTrigrams = ConcurrentHashMap<String, MutableList<Pair<String, Int>>>()
    private val shortcuts = ConcurrentHashMap<String, String>()

    fun reloadCachesAsync(learningEnabled: Boolean = true) {
        ioExecutor.execute {
            if (learningEnabled) {
                val loadedWords = db.loadTopUserWords(2000)
                userWords.clear()
                userWords.putAll(loadedWords)

                val loadedBigrams = db.loadTopUserBigrams(1500)
                userBigrams.clear()
                for ((k, v) in loadedBigrams) userBigrams[k] = v.toMutableList()

                val loadedTrigrams = db.loadTopUserTrigrams(1500)
                userTrigrams.clear()
                for ((k, v) in loadedTrigrams) userTrigrams[k] = v.toMutableList()
            } else {
                // Free RAM immediately when Self-Learning is disabled!
                userWords.clear()
                userBigrams.clear()
                userTrigrams.clear()
            }

            val loadedShortcuts = db.getAllShortcuts()
            shortcuts.clear()
            for (s in loadedShortcuts) {
                shortcuts[s.trigger] = s.expansion
            }
        }
    }

    /**
     * Instant In-RAM Session Learning: updates userWords, userBigrams, and userTrigrams in memory
     * immediately so the keyboard adapts within the very same sentence, while persisting async to SQLite.
     */
    fun learnWordAsync(word: String, prevWord: String?, prev2Word: String?, enabled: Boolean) {
        if (!enabled) return
        val clean = word.trim()
        if (clean.length < 2 || clean.length > 48) return
        val current = userWords[clean] ?: 0
        if (userWords.size < 2500 || current > 0) {
            userWords[clean] = current + 1
        }
        if (!prevWord.isNullOrBlank() && prevWord.length <= 48) {
            val p1 = prevWord.lowercase()
            bumpInMemoryNgram(userBigrams, p1, clean)
            if (!prev2Word.isNullOrBlank() && prev2Word.length <= 48) {
                bumpInMemoryNgram(userTrigrams, "${prev2Word.lowercase()} $p1", clean)
            }
        }
        ioExecutor.execute {
            try {
                db.recordWord(clean, prevWord, prev2Word)
            } catch (_: Throwable) {
            }
        }
    }

    private fun bumpInMemoryNgram(
        map: ConcurrentHashMap<String, MutableList<Pair<String, Int>>>,
        key: String,
        nextWord: String
    ) {
        val list = map.getOrPut(key) { ArrayList(4) }
        synchronized(list) {
            val idx = list.indexOfFirst { it.first.equals(nextWord, ignoreCase = true) }
            if (idx >= 0) {
                val prev = list[idx]
                list[idx] = prev.first to (prev.second + 1)
            } else {
                list.add(nextWord to 1)
            }
            list.sortByDescending { it.second }
            if (list.size > 6) list.removeAt(list.size - 1)
        }
    }

    fun forgetWordAsync(word: String) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val iter = userWords.keys.iterator()
        while (iter.hasNext()) {
            if (iter.next().equals(clean, ignoreCase = true)) iter.remove()
        }
        userBigrams.remove(clean.lowercase())
        ioExecutor.execute {
            try {
                db.forgetUserWord(clean)
            } catch (_: Throwable) {
            }
        }
    }

    /** 2-Word Bilingual Context Lock: determines if recent 1-2 words are ID or EN. */
    private fun detectPreferredLang(prevLower: String?, prev2Lower: String?): Int {
        val l1 = if (prevLower != null) mmapDict.getWordLang(prevLower) else 0
        val l2 = if (prev2Lower != null) mmapDict.getWordLang(prev2Lower) else 0
        if (l1 == MmapDictionary.LANG_ID || l1 == MmapDictionary.LANG_EN) {
            return l1
        }
        if (l2 == MmapDictionary.LANG_ID || l2 == MmapDictionary.LANG_EN) {
            return l2
        }
        return 0
    }

    private fun applyCase(typed: String, suggestion: String): String {
        if (typed.isEmpty() || suggestion.isEmpty()) return suggestion
        if (suggestion.startsWith("I'")) return suggestion
        val allUpper = typed.length >= 2 && typed.all { !it.isLetter() || it.isUpperCase() }
        if (allUpper) return suggestion.uppercase()
        if (typed[0].isUpperCase()) {
            return suggestion[0].uppercaseChar() + suggestion.substring(1)
        }
        return suggestion
    }

    fun suggest(
        currentWord: String,
        prevWord: String?,
        prev2Word: String? = null,
        undoText: String? = null,
        useContext: Boolean = true,
        useLearning: Boolean = true,
        limit: Int = 4
    ): List<SuggestionItem> {
        val out = ArrayList<SuggestionItem>(limit + 1)

        if (!undoText.isNullOrEmpty()) {
            out.add(
                SuggestionItem(
                    display = "↶ Undo",
                    insertText = undoText,
                    replaceCurrentWord = false,
                    isUndo = true
                )
            )
        }

        val lower = currentWord.lowercase()
        val prevLower = if (useContext) prevWord?.lowercase()?.takeIf { it.isNotEmpty() } else null
        val prev2Lower = if (useContext) prev2Word?.lowercase()?.takeIf { it.isNotEmpty() } else null
        val preferredLang = if (useContext) detectPreferredLang(prevLower, prev2Lower) else 0

        // 1. Text Shortcuts
        if (lower.isNotEmpty() && shortcuts.isNotEmpty()) {
            val exactShortcut = shortcuts[lower]
            if (exactShortcut != null) {
                val preview = if (exactShortcut.length > 20) exactShortcut.take(20) + "…" else exactShortcut
                out.add(
                    SuggestionItem(
                        display = "⚡ $preview",
                        insertText = exactShortcut,
                        replaceCurrentWord = true,
                        isShortcut = true
                    )
                )
            } else {
                for ((trig, exp) in shortcuts) {
                    if (trig.startsWith(lower) && out.size < limit) {
                        val preview = if (exp.length > 16) exp.take(16) + "…" else exp
                        out.add(
                            SuggestionItem(
                                display = "⚡ $trig → $preview",
                                insertText = exp,
                                replaceCurrentWord = true,
                                isShortcut = true
                            )
                        )
                        break
                    }
                }
            }
        }

        // 2. Active Word: Contractions + Common Shorthand/Typo + Prefix Completion + Word Split + Smart Typos
        if (lower.isNotEmpty()) {
            val merged = LinkedHashMap<String, Int>(limit * 3)

            CONTRACTIONS[lower]?.let { merged[it] = 285_000 }
            COMMON_TYPO_OR_SHORTHAND[lower]?.let { merged[it] = 245_000 }

            if (useLearning && userWords.isNotEmpty()) {
                for ((w, freq) in userWords) {
                    if (w.length > lower.length && w.startsWith(lower, ignoreCase = true)) {
                        merged[w] = 195_000 + freq * 500
                    }
                }
            }

            val prefixHits = mmapDict.suggestPrefix(lower, prevLower, prev2Lower, preferredLang, useContext, limit + 3)
            for (m in prefixHits) {
                val displayWord = CONTRACTIONS[m.word] ?: m.word
                val score = 140_000 + m.score
                val prev = merged[displayWord]
                if (prev == null || score > prev) merged[displayWord] = score
            }

            val knownExact = mmapDict.isKnownWord(lower) ||
                (useLearning && userWords.containsKey(currentWord)) ||
                CONTRACTIONS.containsKey(lower)

            if (!knownExact && lower.length >= 5) {
                mmapDict.suggestWordSplit(lower)?.let { split ->
                    val splitScore = 158_000 + split.score
                    val prev = merged[split.word]
                    if (prev == null || splitScore > prev) merged[split.word] = splitScore
                }
            }

            if (lower.length >= 2 && (merged.size < limit || !knownExact)) {
                val maxCost = if (lower.length <= 4) 5 else 7

                if (useLearning && userWords.isNotEmpty()) {
                    for ((w, freq) in userWords) {
                        val wl = w.lowercase()
                        if (wl == lower || merged.containsKey(w)) continue
                        if (wl.length < lower.length - 2 || wl.length > lower.length + 4) continue
                        val subCost = if (wl.length > lower.length) mmapDict.subsequenceCost(lower, wl, maxCost) else maxCost + 1
                        val editCost = mmapDict.weightedDamerauDistance(lower, wl, minOf(maxCost, subCost - 1))
                        val best = minOf(subCost, editCost)
                        if (best in 1..maxCost) {
                            merged[w] = (120_000 + freq * 400) / (best + 1)
                        }
                    }
                }

                val typoBase = when {
                    !knownExact && prefixHits.isEmpty() -> 150_000
                    !knownExact -> 82_000
                    else -> 25_000
                }
                for (f in mmapDict.suggestSmartTypos(lower, prevLower, prev2Lower, preferredLang, useContext, limit + 3)) {
                    val displayWord = CONTRACTIONS[f.word] ?: f.word
                    val typoScore = typoBase + f.score
                    val existing = merged[displayWord]
                    if (existing == null || typoScore > existing) merged[displayWord] = typoScore
                }
            }

            val sorted = merged.entries.sortedByDescending { it.value }
            for ((rawWord, _) in sorted) {
                if (out.size >= limit) break
                val formatted = applyCase(currentWord, rawWord)
                out.add(
                    SuggestionItem(
                        display = formatted,
                        insertText = "$formatted ",
                        replaceCurrentWord = true
                    )
                )
            }
            return out
        }

        // 3. Context Prediction v2 after Space: Interpolated Trigram + Bigram + Skip-Bigram + User + Language Lock
        if (useContext && prevLower != null) {
            val scored = LinkedHashMap<String, Int>(limit * 3)
            val displayCase = HashMap<String, String>(limit * 3)

            fun addCandidate(raw: String, delta: Int) {
                val dw = CONTRACTIONS[raw.lowercase()] ?: raw
                val key = dw.lowercase()
                if (key == prevLower && key != "sama" && key != "hati") return
                displayCase.putIfAbsent(key, dw)
                scored[key] = (scored[key] ?: 0) + delta
            }

            if (prev2Lower != null) {
                if (useLearning) {
                    val uTri = userTrigrams["$prev2Lower $prevLower"]
                    if (uTri != null) {
                        synchronized(uTri) {
                            for ((w3, f) in uTri) addCandidate(w3, 145_000 + minOf(f, 30) * 900)
                        }
                    }
                }
                for (t in mmapDict.suggestTrigrams(prev2Lower, prevLower, limit + 2)) {
                    addCandidate(t.word, 120_000 + t.score)
                }
            }

            if (useLearning) {
                val uBi = userBigrams[prevLower]
                if (uBi != null) {
                    synchronized(uBi) {
                        for ((nextW, f) in uBi) addCandidate(nextW, 90_000 + minOf(f, 30) * 600)
                    }
                }
            }

            val fkbBigrams = mmapDict.suggestNextWords(prevLower, limit + 3)
            for (b in fkbBigrams) {
                addCandidate(b.word, 75_000 + b.score)
            }

            // Skip-Bigram fallback (w_{-2} -> w) if prevLower is a proper noun / rare word with <2 bigram hits
            if (prev2Lower != null && fkbBigrams.size < 2) {
                for (sb in mmapDict.suggestNextWords(prev2Lower, limit + 2)) {
                    addCandidate(sb.word, 42_000 + sb.score / 2)
                }
            }

            // Apply 2-word language-lock bonus so same-language continuations stay cohesive
            if (preferredLang != 0) {
                for (key in scored.keys.toList()) {
                    val wl = mmapDict.getWordLang(key.replace("'", ""))
                    if (wl != 0 && (wl and preferredLang) != 0) {
                        scored[key] = (scored[key] ?: 0) + 12_000
                    }
                }
            }

            for ((key, _) in scored.entries.sortedByDescending { it.value }) {
                if (out.size >= limit) break
                val dw = displayCase[key] ?: key
                out.add(SuggestionItem(dw, "$dw ", false))
            }

            val fallbacks = if (preferredLang == MmapDictionary.LANG_EN) {
                listOf("the", "to", "and", "is", "in", "for")
            } else {
                listOf("yang", "di", "dan", "ini", "bisa", "aja")
            }
            for (fb in fallbacks) {
                if (out.size >= limit) break
                if (fb != prevLower && !scored.containsKey(fb)) {
                    out.add(SuggestionItem(fb, "$fb ", false))
                }
            }
        }

        return out
    }

    // ---------- BEAM SEARCH v2 SELECTION / HIGHLIGHT TYPO REPAIR ----------

    private data class BeamState(
        val words: List<String>,
        val rawTokens: List<String>,
        val score: Long,
        val langHint: Int
    )

    /**
     * Pre-pass Accidental-Space Merge:
     * Merges adjacent tokens like ("se", "lamat") -> "selamat" or ("pa", "gi") -> "pagi"
     * when their concatenation is a high-frequency word and at least one part is unknown/rare.
     */
    private fun mergeAccidentalSpaces(rawParts: List<String>): Pair<List<String>, Boolean> {
        if (rawParts.size < 2) return rawParts to false
        val out = ArrayList<String>(rawParts.size)
        var mergedAny = false
        var i = 0
        while (i < rawParts.size) {
            if (i + 1 < rawParts.size) {
                val (lp1, c1, tp1) = splitPunctuation(rawParts[i])
                val (lp2, c2, tp2) = splitPunctuation(rawParts[i + 1])
                if (tp1.isEmpty() && lp2.isEmpty() &&
                    c1.isNotEmpty() && c2.isNotEmpty() &&
                    c1.all { it.isLetter() } && c2.all { it.isLetter() } &&
                    c1.length + c2.length in 4..18
                ) {
                    val l1 = c1.lowercase()
                    val l2 = c2.lowercase()
                    val f1 = mmapDict.getWordFreq(l1)
                    val f2 = mmapDict.getWordFreq(l2)
                    // Only merge if at least one piece is NOT a strong standalone word
                    if (f1 < 22_000 || f2 < 22_000) {
                        val combined = l1 + l2
                        val fComb = mmapDict.getWordFreq(combined)
                        if (fComb >= 28_000 && fComb > maxOf(f1, f2)) {
                            out.add("$lp1${applyCase(c1, combined)}$tp2")
                            mergedAny = true
                            i += 2
                            continue
                        }
                    }
                }
            }
            out.add(rawParts[i])
            i++
        }
        return out to mergedAny
    }

    /**
     * Repairs highlighted text (1 typo word OR a full multi-word typo sentence):
     * - Handles accidental-space merges ("se lamat pa gi" -> "selamat pagi")
     * - Handles real-word context typos ("saya mau makam" -> "saya mau makan")
     * - Handles missing-space splits ("maumakan" -> "mau makan")
     * - Preserves punctuation, capitalization, numbers, @mentions, and URLs.
     */
    fun repairHighlightedText(
        selectedText: String,
        prevWord: String?,
        prev2Word: String?,
        limit: Int = 4
    ): List<SuggestionItem> {
        val trimmed = selectedText.trim()
        if (trimmed.isEmpty() || trimmed.length > 220) return emptyList()

        val leadWs = selectedText.takeWhile { it.isWhitespace() }
        val trailWs = selectedText.takeLastWhile { it.isWhitespace() }
        val initialParts = trimmed.split(Regex("\\s+"))
        val (rawParts, mergedSpaces) = mergeAccidentalSpaces(initialParts)

        // Case 1: Single highlighted word -> return top `limit` accurate fixes
        if (rawParts.size == 1) {
            val (leadP, core, trailP) = splitPunctuation(rawParts[0])
            if (core.length < 2 || !core.all { it.isLetter() }) return emptyList()
            val lower = core.lowercase()
            val prevL = prevWord?.lowercase()
            val prev2L = prev2Word?.lowercase()
            val prefLang = detectPreferredLang(prevL, prev2L)

            val cands = LinkedHashMap<String, Int>()
            if (mergedSpaces) cands[lower] = 260_000
            CONTRACTIONS[lower]?.let { cands[it] = 250_000 }
            COMMON_TYPO_OR_SHORTHAND[lower]?.let { cands[it] = 240_000 }
            if (!mmapDict.isKnownWord(lower) && lower.length >= 5) {
                mmapDict.suggestWordSplit(lower)?.let { cands[it.word] = 175_000 + it.score }
            }
            for (f in mmapDict.suggestSmartTypos(lower, prevL, prev2L, prefLang, true, limit + 2)) {
                val dw = CONTRACTIONS[f.word] ?: f.word
                if (!cands.containsKey(dw)) cands[dw] = f.score
            }

            return cands.entries
                .sortedByDescending { it.value }
                .take(limit)
                .map { (w, _) ->
                    val formatted = applyCase(core, w)
                    SuggestionItem(
                        display = if (mergedSpaces) "✨ $formatted" else formatted,
                        insertText = "$leadWs$leadP$formatted$trailP$trailWs",
                        replaceCurrentWord = false,
                        isSelectionRepair = true
                    )
                }
        }

        // Case 2: Multi-word highlighted sentence -> Beam Search v2 (width 6)
        if (rawParts.size > 20) return emptyList()

        val initWords = buildList {
            if (!prev2Word.isNullOrBlank()) add(prev2Word.lowercase())
            if (!prevWord.isNullOrBlank()) add(prevWord.lowercase())
        }
        val initLang = detectPreferredLang(prevWord?.lowercase(), prev2Word?.lowercase())
        var beam = listOf(BeamState(initWords, emptyList(), 0L, initLang))
        var anyChanged = mergedSpaces

        for (rawTok in rawParts) {
            val (leadP, core, trailP) = splitPunctuation(rawTok)
            val skipToken = core.length < 2 ||
                rawTok.startsWith("@") ||
                rawTok.startsWith("http") ||
                !core.all { it.isLetter() }

            if (skipToken) {
                beam = beam.map { st ->
                    st.copy(
                        words = st.words + core.lowercase(),
                        rawTokens = st.rawTokens + rawTok
                    )
                }
                continue
            }

            val lower = core.lowercase()
            val isKnown = mmapDict.isKnownWord(lower) || userWords.containsKey(core)
            val wordFreq = mmapDict.getWordFreq(lower)

            val tokenCands = ArrayList<Pair<String, Int>>(6)
            CONTRACTIONS[lower]?.let {
                tokenCands.add(it to 125_000)
                anyChanged = true
            }
            COMMON_TYPO_OR_SHORTHAND[lower]?.let {
                tokenCands.add(it to 118_000)
                anyChanged = true
            }

            if (isKnown && wordFreq >= 12_000) {
                // Keep original strong word at full score
                tokenCands.add(lower to (100_000 + wordFreq))
                // Real-Word Typo Repair: also consider top 2 1-edit neighbors with a penalty
                // so they ONLY win if Bigram/Trigram context strongly proves a real-word typo (e.g. "mau makam" -> "mau makan")!
                for (nb in mmapDict.suggestRealWordNeighbors(lower, limit = 2)) {
                    if (tokenCands.none { it.first == nb.word }) {
                        tokenCands.add(nb.word to (74_000 + nb.score))
                        anyChanged = true
                    }
                }
            } else {
                if (!isKnown && lower.length >= 5) {
                    mmapDict.suggestWordSplit(lower)?.let {
                        tokenCands.add(it.word to (105_000 + it.score))
                        anyChanged = true
                    }
                }
                val fuzzy = mmapDict.suggestSmartTypos(lower, null, null, 0, false, 4)
                for (f in fuzzy) {
                    val dw = CONTRACTIONS[f.word] ?: f.word
                    if (tokenCands.none { it.first == dw }) {
                        tokenCands.add(dw to (68_000 + f.score))
                        anyChanged = true
                    }
                }
                tokenCands.add(lower to (if (isKnown) 48_000 + wordFreq else 15_000))
            }

            val nextBeam = ArrayList<BeamState>(beam.size * tokenCands.size)
            for (st in beam) {
                val p1 = st.words.lastOrNull()
                val p2 = if (st.words.size >= 2) st.words[st.words.size - 2] else null

                for ((candWord, baseScore) in tokenCands) {
                    val candLastWord = candWord.substringAfterLast(' ').lowercase().replace("'", "")
                    val candFirstWord = candWord.substringBefore(' ').lowercase().replace("'", "")
                    var transition = 0L
                    if (p1 != null) {
                        val bf = mmapDict.getBigramFreq(p1, candFirstWord)
                        if (bf > 0) transition += 48_000L + bf
                        if (p2 != null) {
                            val tf = mmapDict.getTrigramFreq(p2, p1, candFirstWord)
                            if (tf > 0) transition += 82_000L + tf
                        }
                    }
                    val cLang = mmapDict.getWordLang(candLastWord)
                    if (st.langHint != 0 && cLang != 0 && (st.langHint and cLang) != 0) {
                        transition += 12_000L
                    }
                    val nextLang = if (cLang == MmapDictionary.LANG_ID || cLang == MmapDictionary.LANG_EN) cLang else st.langHint
                    val formatted = "$leadP${applyCase(core, candWord)}$trailP"
                    nextBeam.add(
                        BeamState(
                            words = st.words + candLastWord,
                            rawTokens = st.rawTokens + formatted,
                            score = st.score + baseScore + transition,
                            langHint = nextLang
                        )
                    )
                }
            }
            beam = nextBeam.sortedByDescending { it.score }.take(6)
        }

        if (!anyChanged || beam.isEmpty()) return emptyList()
        val bestSentence = beam.first().rawTokens.joinToString(" ")
        if (bestSentence == trimmed) return emptyList()

        return listOf(
            SuggestionItem(
                display = "✨ $bestSentence",
                insertText = "$leadWs$bestSentence$trailWs",
                replaceCurrentWord = false,
                isSelectionRepair = true
            )
        )
    }

    private fun splitPunctuation(token: String): Triple<String, String, String> {
        var start = 0
        var end = token.length
        while (start < end && !token[start].isLetterOrDigit()) start++
        while (end > start && !token[end - 1].isLetterOrDigit()) end--
        return Triple(token.substring(0, start), token.substring(start, end), token.substring(end))
    }

    override fun close() {
        ioExecutor.shutdown()
        mmapDict.close()
    }

    companion object {
        private val CONTRACTIONS = mapOf(
            "dont" to "don't", "cant" to "can't", "wont" to "won't",
            "im" to "I'm", "ive" to "I've", "id" to "I'd", "ill" to "I'll",
            "youre" to "you're", "youve" to "you've", "youll" to "you'll",
            "weve" to "we've", "theyre" to "they're", "lets" to "let's",
            "thats" to "that's", "whats" to "what's", "whos" to "who's",
            "heres" to "here's", "theres" to "there's",
            "didnt" to "didn't", "doesnt" to "doesn't",
            "isnt" to "isn't", "arent" to "aren't",
            "wasnt" to "wasn't", "werent" to "weren't",
            "wouldnt" to "wouldn't", "couldnt" to "couldn't", "shouldnt" to "shouldn't",
            "havent" to "haven't", "hasnt" to "hasn't"
        )

        private val COMMON_TYPO_OR_SHORTHAND = mapOf(
            // Indonesian daily shorthands / frequent typos (non-autocorrect suggestions)
            "sy" to "saya", "sya" to "saya", "kmu" to "kamu", "tdk" to "tidak",
            "mkn" to "makan", "krj" to "kerja", "skrg" to "sekarang", "gmn" to "gimana",
            "knp" to "kenapa", "dmn" to "dimana", "blm" to "belum", "udh" to "udah",
            "bngtt" to "banget", "bgt" to "banget", "ktwa" to "ketawa", "tlg" to "tolong",
            "mksih" to "makasih", "bsk" to "besok", "kmrn" to "kemarin", "lgsg" to "langsung",
            // English frequent typos
            "teh" to "the", "recieve" to "receive", "definately" to "definitely",
            "tommorow" to "tomorrow", "seperate" to "separate", "occured" to "occurred",
            "becuase" to "because", "wich" to "which", "thier" to "their", "freind" to "friend",
            "lauhf" to "laugh", "wierd" to "weird", "untill" to "until", "beleive" to "believe"
        )
    }
}
