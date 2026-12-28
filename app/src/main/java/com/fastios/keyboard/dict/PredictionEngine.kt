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
 * FKB3 Prediction Engine (v1.3.0):
 * - Exact (x, y) Spatial Touch-Coordinate decoding
 * - 2-Word Context Trigrams + User-Learned Trigrams + Backoff Smoothing
 * - Beam Search (width 6) Selection/Highlight Typo Repair for both single words and full sentences
 * - All smart features individually toggleable via Settings flags
 */
class PredictionEngine(
    context: Context,
    private val db: FastKeyboardDb
) : Closeable {

    private val mmapDict = MmapDictionary(context)
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val userWords = ConcurrentHashMap<String, Int>()
    private val shortcuts = ConcurrentHashMap<String, String>()

    init {
        reloadCachesAsync()
    }

    fun reloadCachesAsync() {
        ioExecutor.execute {
            val loadedWords = db.loadTopUserWords(2000)
            userWords.clear()
            userWords.putAll(loadedWords)

            val loadedShortcuts = db.getAllShortcuts()
            shortcuts.clear()
            for (s in loadedShortcuts) {
                shortcuts[s.trigger] = s.expansion
            }
        }
    }

    fun learnWordAsync(word: String, prevWord: String?, prev2Word: String?, enabled: Boolean) {
        if (!enabled) return
        val clean = word.trim()
        if (clean.length < 2 || clean.length > 48) return
        val current = userWords[clean] ?: 0
        if (userWords.size < 2500 || current > 0) {
            userWords[clean] = current + 1
        }
        ioExecutor.execute {
            try {
                db.recordWord(clean, prevWord, prev2Word)
            } catch (_: Throwable) {
            }
        }
    }

    fun forgetWordAsync(word: String) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val iter = userWords.keys.iterator()
        while (iter.hasNext()) {
            if (iter.next().equals(clean, ignoreCase = true)) iter.remove()
        }
        ioExecutor.execute {
            try {
                db.forgetUserWord(clean)
            } catch (_: Throwable) {
            }
        }
    }

    fun likelyNextCharMask(currentWord: String): Int {
        val lower = currentWord.lowercase()
        if (lower.isEmpty()) return 0
        return mmapDict.getLikelyNextCharMask(lower)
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
        tapPoints: List<TapPoint>? = null,
        useSpatial: Boolean = true,
        useContext: Boolean = true,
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
        val prevLower = prevWord?.lowercase()?.takeIf { it.isNotEmpty() }
        val prev2Lower = prev2Word?.lowercase()?.takeIf { it.isNotEmpty() }

        val preferredLang = if (useContext && prevLower != null) {
            val l = mmapDict.getWordLang(prevLower)
            if (l == MmapDictionary.LANG_ID || l == MmapDictionary.LANG_EN) l else 0
        } else 0

        // 1. Text Shortcuts
        if (lower.isNotEmpty()) {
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

        // 2. Active Word: Contractions + Context Prefix Completion + Word Split + Spatial/SymSpell Typos
        if (lower.isNotEmpty()) {
            val merged = LinkedHashMap<String, Int>()

            CONTRACTIONS[lower]?.let { merged[it] = 220_000 }

            for ((w, freq) in userWords) {
                if (w.lowercase().startsWith(lower) && !w.equals(currentWord, ignoreCase = true)) {
                    merged[w] = 160_000 + freq * 500
                }
            }

            for (m in mmapDict.suggestPrefix(lower, prevLower, prev2Lower, preferredLang, useContext, limit + 3)) {
                val displayWord = CONTRACTIONS[m.word] ?: m.word
                val score = 85_000 + m.score
                val prev = merged[displayWord]
                if (prev == null || score > prev) merged[displayWord] = score
            }

            val knownExact = mmapDict.isKnownWord(lower) || userWords.containsKey(currentWord) || CONTRACTIONS.containsKey(lower)

            if (!knownExact && lower.length >= 5) {
                mmapDict.suggestWordSplit(lower)?.let { split ->
                    val splitScore = 95_000 + split.score
                    val prev = merged[split.word]
                    if (prev == null || splitScore > prev) merged[split.word] = splitScore
                }
            }

            if (lower.length >= 2 && (merged.size < limit || !knownExact)) {
                val maxCost = if (lower.length <= 4) 5 else 7
                val activeTaps = if (useSpatial) tapPoints else null

                for ((w, freq) in userWords) {
                    val wl = w.lowercase()
                    if (wl == lower || merged.containsKey(w)) continue
                    if (wl.length < lower.length - 2 || wl.length > lower.length + 4) continue
                    val subCost = if (wl.length > lower.length) mmapDict.subsequenceCost(lower, wl, maxCost) else maxCost + 1
                    val editCost = mmapDict.weightedDamerauDistance(lower, wl, minOf(maxCost, subCost - 1), activeTaps)
                    val best = minOf(subCost, editCost)
                    if (best in 1..maxCost) {
                        merged[w] = (100_000 + freq * 400) / (best + 1)
                    }
                }

                for (f in mmapDict.suggestSmartTypos(lower, prevLower, prev2Lower, preferredLang, activeTaps, useContext, limit + 3)) {
                    val displayWord = CONTRACTIONS[f.word] ?: f.word
                    val typoScore = if (!knownExact) 95_000 + f.score else f.score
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

        // 3. Next-Word Prediction after Space (Backoff: User Trigram -> FKB3 Trigram -> User Bigram -> FKB3 Bigram -> Fallback)
        if (useContext && prevLower != null) {
            val seen = HashSet<String>()

            if (prev2Lower != null) {
                for ((w3, _) in db.getUserTrigrams(prev2Lower, prevLower, limit)) {
                    if (out.size >= limit) break
                    if (seen.add(w3.lowercase())) {
                        out.add(SuggestionItem(w3, "$w3 ", false))
                    }
                }
                for (t in mmapDict.suggestTrigrams(prev2Lower, prevLower, limit)) {
                    if (out.size >= limit) break
                    val dw = CONTRACTIONS[t.word] ?: t.word
                    if (seen.add(dw.lowercase())) {
                        out.add(SuggestionItem(dw, "$dw ", false))
                    }
                }
            }

            for ((nextW, _) in db.getUserBigrams(prevLower, limit)) {
                if (out.size >= limit) break
                if (seen.add(nextW.lowercase())) {
                    out.add(SuggestionItem(nextW, "$nextW ", false))
                }
            }

            for (b in mmapDict.suggestNextWords(prevLower, limit)) {
                if (out.size >= limit) break
                val dw = CONTRACTIONS[b.word] ?: b.word
                if (seen.add(dw.lowercase())) {
                    out.add(SuggestionItem(dw, "$dw ", false))
                }
            }

            val fallbacks = if (preferredLang == MmapDictionary.LANG_EN) {
                listOf("the", "to", "and", "is", "in", "for")
            } else {
                listOf("yang", "di", "dan", "ini", "bisa", "aja")
            }
            for (fb in fallbacks) {
                if (out.size >= limit) break
                if (fb != prevLower && seen.add(fb)) {
                    out.add(SuggestionItem(fb, "$fb ", false))
                }
            }
        }

        return out
    }

    // ---------- BEAM SEARCH SELECTION / HIGHLIGHT TYPO REPAIR ----------

    private data class BeamState(
        val words: List<String>,
        val rawTokens: List<String>,
        val score: Long,
        val langHint: Int
    )

    /**
     * Repairs highlighted text (1 typo word OR a full multi-word typo sentence).
     * Preserves punctuation, capitalization, numbers, @mentions, and URLs.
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
        val rawParts = trimmed.split(Regex("\\s+"))

        // Case 1: Single highlighted word -> return top `limit` accurate fixes
        if (rawParts.size == 1) {
            val (leadP, core, trailP) = splitPunctuation(rawParts[0])
            if (core.length < 2 || !core.all { it.isLetter() }) return emptyList()
            val lower = core.lowercase()
            val prevL = prevWord?.lowercase()
            val prev2L = prev2Word?.lowercase()
            val prefLang = if (prevL != null) mmapDict.getWordLang(prevL) else 0

            val cands = LinkedHashMap<String, Int>()
            CONTRACTIONS[lower]?.let { cands[it] = 240_000 }
            if (!mmapDict.isKnownWord(lower) && lower.length >= 5) {
                mmapDict.suggestWordSplit(lower)?.let { cands[it.word] = 160_000 + it.score }
            }
            for (f in mmapDict.suggestSmartTypos(lower, prevL, prev2L, prefLang, null, true, limit + 2)) {
                val dw = CONTRACTIONS[f.word] ?: f.word
                if (!cands.containsKey(dw)) cands[dw] = f.score
            }

            return cands.entries
                .sortedByDescending { it.value }
                .take(limit)
                .map { (w, _) ->
                    val formatted = applyCase(core, w)
                    SuggestionItem(
                        display = formatted,
                        insertText = "$leadWs$leadP$formatted$trailP$trailWs",
                        replaceCurrentWord = false,
                        isSelectionRepair = true
                    )
                }
        }

        // Case 2: Multi-word highlighted sentence -> Beam Search (width 6) combining typo + bigram + trigram + language consistency
        if (rawParts.size > 20) return emptyList()

        val initWords = buildList {
            if (!prev2Word.isNullOrBlank()) add(prev2Word.lowercase())
            if (!prevWord.isNullOrBlank()) add(prevWord.lowercase())
        }
        val initLang = prevWord?.lowercase()?.let { mmapDict.getWordLang(it) } ?: 0
        var beam = listOf(BeamState(initWords, emptyList(), 0L, initLang))
        var anyChanged = false

        for (rawTok in rawParts) {
            val (leadP, core, trailP) = splitPunctuation(rawTok)
            // Preserve URLs, @mentions, numbers, or non-letter tokens untouched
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

            // Gather top candidates for this token
            val tokenCands = ArrayList<Pair<String, Int>>(6)
            if (CONTRACTIONS.containsKey(lower)) {
                tokenCands.add(CONTRACTIONS[lower]!! to 110_000)
                anyChanged = true
            }
            if (isKnown && wordFreq >= 12_000) {
                // Strong known word: keep itself as top option, plus top 1 context typo just in case
                tokenCands.add(lower to (95_000 + wordFreq))
            } else {
                // Unknown or rare word -> likely typo!
                if (!isKnown && lower.length >= 5) {
                    mmapDict.suggestWordSplit(lower)?.let {
                        tokenCands.add(it.word to (95_000 + it.score))
                        anyChanged = true
                    }
                }
                val fuzzy = mmapDict.suggestSmartTypos(lower, null, null, 0, null, false, 4)
                for (f in fuzzy) {
                    val dw = CONTRACTIONS[f.word] ?: f.word
                    tokenCands.add(dw to (60_000 + f.score))
                    anyChanged = true
                }
                // Keep original as fallback with low score in case it's a proper noun
                tokenCands.add(lower to (if (isKnown) 45_000 + wordFreq else 15_000))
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
                        if (bf > 0) transition += 42_000L + bf
                        if (p2 != null) {
                            val tf = mmapDict.getTrigramFreq(p2, p1, candFirstWord)
                            if (tf > 0) transition += 75_000L + tf
                        }
                    }
                    val cLang = mmapDict.getWordLang(candLastWord)
                    if (st.langHint != 0 && cLang != 0 && (st.langHint and cLang) != 0) {
                        transition += 10_000L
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
            "im" to "I'm", "ive" to "I've", "id" to "I'd",
            "youre" to "you're", "youve" to "you've", "theyre" to "they're",
            "thats" to "that's", "whats" to "what's", "whos" to "who's",
            "heres" to "here's", "theres" to "there's",
            "didnt" to "didn't", "doesnt" to "doesn't",
            "isnt" to "isn't", "arent" to "aren't",
            "wasnt" to "wasn't", "werent" to "weren't",
            "wouldnt" to "wouldn't", "couldnt" to "couldn't", "shouldnt" to "shouldn't",
            "havent" to "haven't", "hasnt" to "hasn't"
        )
    }
}
