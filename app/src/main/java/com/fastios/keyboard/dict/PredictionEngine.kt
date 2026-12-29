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
 * Hybrid Neural + Noisy-Channel Prediction Engine v3 (v1.6.0):
 * - FNLM1 INT8 Quantized Neural Language Model (6-word long-range context, zero-copy mmap, toggleable)
 * - Noisy-Channel + Interpolated Trigram + Bigram + Skip-Bigram + 2-Word Language Lock
 * - Document/Chat Topic Cache (last 24 content words) + Sentence-Boundary Starters
 * - Fuzzy Prefix Completion ("skear" -> "sekarang", "tommor" -> "tomorrow") + Typo-Split ("maumkn" -> "mau makan")
 * - 2-Strike Anti-Typo Pollution Self-Learning (unknown words require >=2 uses before surfacing)
 * - Bidirectional Beam Search v3 (left + right lookahead + neural logit + real-word typo + accidental-space merge)
 */
class PredictionEngine(
    context: Context,
    private val db: FastKeyboardDb
) : Closeable {

    private val mmapDict = MmapDictionary(context)
    private val neuralLm = NeuralLanguageModel(context)
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val userWords = ConcurrentHashMap<String, Int>()
    private val userBigrams = ConcurrentHashMap<String, MutableList<Pair<String, Int>>>()
    private val userTrigrams = ConcurrentHashMap<String, MutableList<Pair<String, Int>>>()
    private val shortcuts = ConcurrentHashMap<String, String>()

    // Lightweight ring-buffer Topic Cache of the last 24 meaningful words typed in this session
    private val recentTopicWords = ArrayDeque<String>(28)

    fun setNeuralEnabledAsync(enabled: Boolean) {
        ioExecutor.execute {
            if (enabled) {
                neuralLm.ensureLoaded()
            } else {
                neuralLm.release()
            }
        }
    }

    fun reloadCachesAsync(learningEnabled: Boolean = true, neuralEnabled: Boolean = true) {
        ioExecutor.execute {
            if (neuralEnabled) neuralLm.ensureLoaded() else neuralLm.release()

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

    fun recordTopicWord(word: String) {
        val clean = word.trim().lowercase()
        if (clean.length < 4 || clean.length > 32) return
        synchronized(recentTopicWords) {
            recentTopicWords.remove(clean)
            recentTopicWords.addLast(clean)
            if (recentTopicWords.size > 24) recentTopicWords.removeFirst()
        }
    }

    private fun isTopicWord(wordLower: String): Boolean {
        synchronized(recentTopicWords) {
            return recentTopicWords.contains(wordLower)
        }
    }

    /**
     * Instant In-RAM Session Learning with 2-Strike Anti-Typo Gate:
     * - Updates userWords, userBigrams, and userTrigrams in memory immediately.
     * - Unknown words (not in FKB3) are stored with freq=1 on first use, and only surface
     *   in suggestions once freq >= 2 (preventing 1-time typos from polluting predictions!).
     */
    fun learnWordAsync(word: String, prevWord: String?, prev2Word: String?, enabled: Boolean, fromSuggestionTap: Boolean = false) {
        val clean = word.trim()
        if (clean.length < 2 || clean.length > 48) return
        recordTopicWord(clean)
        if (!enabled) return

        val bump = if (fromSuggestionTap) 2 else 1
        val current = userWords[clean] ?: 0
        if (userWords.size < 2500 || current > 0) {
            userWords[clean] = current + bump
        }
        val cleanLower = clean.lowercase()
        val isSafeForNgram = fromSuggestionTap || mmapDict.isKnownWord(cleanLower) || (current + bump) >= 2
        if (isSafeForNgram && !prevWord.isNullOrBlank() && prevWord.length <= 48) {
            val p1 = prevWord.lowercase()
            bumpInMemoryNgram(userBigrams, p1, clean)
            if (!prev2Word.isNullOrBlank() && prev2Word.length <= 48) {
                bumpInMemoryNgram(userTrigrams, "${prev2Word.lowercase()} $p1", clean)
            }
        }
        ioExecutor.execute {
            try {
                db.recordWord(clean, if (isSafeForNgram) prevWord else null, if (isSafeForNgram) prev2Word else null)
            } catch (_: Throwable) {
            }
        }
    }

    private fun isConfirmedUserWord(word: String, freq: Int): Boolean =
        freq >= 2 || mmapDict.isKnownWord(word.lowercase())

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
        if (l1 == MmapDictionary.LANG_ID || l1 == MmapDictionary.LANG_EN) return l1
        if (l2 == MmapDictionary.LANG_ID || l2 == MmapDictionary.LANG_EN) return l2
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
        contextWindow: List<String> = emptyList(),
        afterSentenceEnd: Boolean = false,
        undoText: String? = null,
        useContext: Boolean = true,
        useNeural: Boolean = true,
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
        val prevLower = if (useContext && !afterSentenceEnd) prevWord?.lowercase()?.takeIf { it.isNotEmpty() } else null
        val prev2Lower = if (useContext && !afterSentenceEnd) prev2Word?.lowercase()?.takeIf { it.isNotEmpty() } else null
        val langHintPrev = prevWord?.lowercase()?.takeIf { it.isNotEmpty() }
        val langHintPrev2 = prev2Word?.lowercase()?.takeIf { it.isNotEmpty() }
        val preferredLang = if (useContext) detectPreferredLang(langHintPrev, langHintPrev2) else 0

        // Encode 6-word long-range context in FNLM1 INT8 Neural LM when active
        val neuralActive = useContext && useNeural && !afterSentenceEnd && neuralLm.isLoaded &&
            contextWindow.isNotEmpty() && neuralLm.encodeContext(contextWindow)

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

        // 2. Active Word: Contractions + Shorthand + Exact Prefix + Fuzzy Prefix + Typo-Split + Smart Typos + Neural Re-Rank
        if (lower.isNotEmpty()) {
            val merged = LinkedHashMap<String, Int>(limit * 4)

            CONTRACTIONS[lower]?.let { merged[it] = 290_000 }
            COMMON_TYPO_OR_SHORTHAND[lower]?.let { merged[it] = 250_000 }

            if (useLearning && userWords.isNotEmpty()) {
                for ((w, freq) in userWords) {
                    if (!isConfirmedUserWord(w, freq)) continue
                    if (w.length > lower.length && w.startsWith(lower, ignoreCase = true)) {
                        merged[w] = 195_000 + minOf(freq, 40) * 500
                    }
                }
            }

            val prefixHits = mmapDict.suggestPrefix(lower, prevLower, prev2Lower, preferredLang, useContext, limit + 4)
            for (m in prefixHits) {
                val displayWord = CONTRACTIONS[m.word] ?: m.word
                var score = 145_000 + m.score
                if (isTopicWord(m.word)) score += 16_000
                val prev = merged[displayWord]
                if (prev == null || score > prev) merged[displayWord] = score
            }

            val knownExact = mmapDict.isKnownWord(lower) ||
                (useLearning && (userWords[currentWord] ?: 0) >= 2) ||
                CONTRACTIONS.containsKey(lower)

            // Fuzzy Prefix Completion when exact prefix is empty/weak (e.g. "skear" -> "sekarang", "tommor" -> "tomorrow")
            if (!knownExact && lower.length >= 3 && prefixHits.size < 2) {
                for (fp in mmapDict.suggestFuzzyPrefix(lower, prevLower, prev2Lower, preferredLang, useContext, limit)) {
                    val displayWord = CONTRACTIONS[fp.word] ?: fp.word
                    val score = 132_000 + fp.score
                    val prev = merged[displayWord]
                    if (prev == null || score > prev) merged[displayWord] = score
                }
            }

            if (!knownExact && lower.length >= 5) {
                mmapDict.suggestWordSplit(lower)?.let { split ->
                    val splitScore = 162_000 + split.score
                    val prev = merged[split.word]
                    if (prev == null || splitScore > prev) merged[split.word] = splitScore
                }
            }

            if (lower.length >= 2 && (merged.size < limit || !knownExact)) {
                val maxCost = if (lower.length <= 4) 5 else 7

                if (useLearning && userWords.isNotEmpty()) {
                    for ((w, freq) in userWords) {
                        if (!isConfirmedUserWord(w, freq)) continue
                        val wl = w.lowercase()
                        if (wl == lower || merged.containsKey(w)) continue
                        if (wl.length < lower.length - 2 || wl.length > lower.length + 4) continue
                        val subCost = if (wl.length > lower.length) mmapDict.subsequenceCost(lower, wl, maxCost) else maxCost + 1
                        val editCost = mmapDict.weightedDamerauDistance(lower, wl, minOf(maxCost, subCost - 1))
                        val best = minOf(subCost, editCost)
                        if (best in 1..maxCost) {
                            merged[w] = (120_000 + minOf(freq, 40) * 400) / (best + 1)
                        }
                    }
                }

                val typoBase = when {
                    !knownExact && prefixHits.isEmpty() -> 152_000
                    !knownExact -> 84_000
                    else -> 25_000
                }
                for (f in mmapDict.suggestSmartTypos(lower, prevLower, prev2Lower, preferredLang, useContext, limit + 4)) {
                    val displayWord = CONTRACTIONS[f.word] ?: f.word
                    var typoScore = typoBase + f.score
                    if (isTopicWord(f.word)) typoScore += 14_000
                    val existing = merged[displayWord]
                    if (existing == null || typoScore > existing) merged[displayWord] = typoScore
                }
            }

            // Hybrid Neural Re-Ranking (O(D) per candidate -> < 0.03 ms total!)
            if (neuralActive && merged.size > 1) {
                for (candKey in merged.keys.toList()) {
                    val cleanCand = candKey.substringBefore(' ').lowercase().replace("'", "")
                    val logit = neuralLm.scoreCandidate(cleanCand)
                    if (logit != 0f) {
                        val neuralBonus = (logit.coerceIn(-4f, 8f) * 5_500f).toInt()
                        merged[candKey] = (merged[candKey] ?: 0) + neuralBonus
                    }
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

        // 3. Sentence-Boundary Starters (right after ". ", "? ", "! ", "\n")
        if (useContext && afterSentenceEnd) {
            val starters = if (preferredLang == MmapDictionary.LANG_EN) {
                listOf("i", "you", "we", "the", "but", "if")
            } else {
                listOf("aku", "saya", "kalau", "tapi", "jadi", "kamu")
            }
            for (st in starters) {
                if (out.size >= limit) break
                out.add(SuggestionItem(st, "$st ", false))
            }
            return out
        }

        // 4. Hybrid Neural + Noisy-Channel Next-Word Prediction after Space
        if (useContext && prevLower != null) {
            val scored = LinkedHashMap<String, Int>(limit * 4)
            val displayCase = HashMap<String, String>(limit * 4)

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

            // Skip-Bigram fallback when prevLower is a proper noun / rare word
            if (prev2Lower != null && fkbBigrams.size < 2) {
                for (sb in mmapDict.suggestNextWords(prev2Lower, limit + 2)) {
                    addCandidate(sb.word, 42_000 + sb.score / 2)
                }
            }

            // FNLM1 INT8 Neural LM Next-Word Generation + Re-Ranking (6-word context!)
            if (neuralActive) {
                for ((nw, logit) in neuralLm.predictTopNextWords(limit = limit + 4, scanTopVocab = 1500)) {
                    if (logit > 0.5f) {
                        addCandidate(nw, 62_000 + (logit.coerceIn(0f, 10f) * 8_500f).toInt())
                    }
                }
                // Also re-score all statistical candidates with Neural LM logit
                for (key in scored.keys.toList()) {
                    val cleanCand = key.replace("'", "")
                    val logit = neuralLm.scoreCandidate(cleanCand)
                    if (logit != 0f) {
                        scored[key] = (scored[key] ?: 0) + (logit.coerceIn(-4f, 8f) * 6_500f).toInt()
                    }
                }
            }

            // Apply 2-word language-lock & Topic Cache boost
            for (key in scored.keys.toList()) {
                val cleanKey = key.replace("'", "")
                if (preferredLang != 0) {
                    val wl = mmapDict.getWordLang(cleanKey)
                    if (wl != 0 && (wl and preferredLang) != 0) {
                        scored[key] = (scored[key] ?: 0) + 12_000
                    }
                }
                if (isTopicWord(cleanKey)) {
                    scored[key] = (scored[key] ?: 0) + 14_000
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

    // ---------- BIDIRECTIONAL BEAM SEARCH v3 SELECTION / HIGHLIGHT TYPO REPAIR ----------

    private data class BeamState(
        val words: List<String>,
        val rawTokens: List<String>,
        val score: Long,
        val langHint: Int
    )

    /**
     * Pre-pass Accidental-Space Merge (including 1-edit typo'd splits like "se lmat" -> "selamat"):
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
                    if (f1 < 22_000 || f2 < 22_000) {
                        val combined = l1 + l2
                        val fComb = mmapDict.getWordFreq(combined)
                        if (fComb >= 28_000 && fComb > maxOf(f1, f2)) {
                            out.add("$lp1${applyCase(c1, combined)}$tp2")
                            mergedAny = true
                            i += 2
                            continue
                        }
                        // Also try 1-edit typo fix on merged token if BOTH halves are weak/unknown ("se lmat" -> "selamat")
                        if (f1 < 12_000 && f2 < 12_000) {
                            val fix = mmapDict.suggestSmartTypos(combined, null, null, 0, false, 1).firstOrNull()
                            if (fix != null && fix.score >= 38_000) {
                                out.add("$lp1${applyCase(c1, fix.word)}$tp2")
                                mergedAny = true
                                i += 2
                                continue
                            }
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
     * - Accidental-space merge (exact & typo'd splits)
     * - Real-word context typos using Bidirectional Lookahead (left + right bigrams + trigram + Neural LM!)
     * - Missing-space splits (exact & typo'd right half)
     * - Preserves punctuation, capitalization, numbers, @mentions, and URLs.
     */
    fun repairHighlightedText(
        selectedText: String,
        prevWord: String?,
        prev2Word: String?,
        useNeural: Boolean = true,
        limit: Int = 4
    ): List<SuggestionItem> {
        val trimmed = selectedText.trim()
        if (trimmed.isEmpty() || trimmed.length > 220) return emptyList()

        val leadWs = selectedText.takeWhile { it.isWhitespace() }
        val trailWs = selectedText.takeLastWhile { it.isWhitespace() }
        val initialParts = trimmed.split(Regex("\\s+"))
        val (rawParts, mergedSpaces) = mergeAccidentalSpaces(initialParts)

        // Case 1: Single highlighted word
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

        // Case 2: Multi-word highlighted sentence -> Bidirectional Beam Search v3 (width 6)
        if (rawParts.size > 20) return emptyList()

        val initWords = buildList {
            if (!prev2Word.isNullOrBlank()) add(prev2Word.lowercase())
            if (!prevWord.isNullOrBlank()) add(prevWord.lowercase())
        }
        val initLang = detectPreferredLang(prevWord?.lowercase(), prev2Word?.lowercase())
        var beam = listOf(BeamState(initWords, emptyList(), 0L, initLang))
        var anyChanged = mergedSpaces

        for (tokIdx in rawParts.indices) {
            val rawTok = rawParts[tokIdx]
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

            // Right-context lookahead token (if next token is a known word)
            val nextKnownLower = if (tokIdx + 1 < rawParts.size) {
                val (_, nc, _) = splitPunctuation(rawParts[tokIdx + 1])
                val nl = nc.lowercase()
                if (nl.length >= 2 && mmapDict.isKnownWord(nl)) nl else null
            } else null

            val lower = core.lowercase()
            val isKnown = mmapDict.isKnownWord(lower) || (userWords[core] ?: 0) >= 2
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
                tokenCands.add(lower to (100_000 + wordFreq))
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

                val beamNeuralReady = useNeural && neuralLm.isLoaded && st.words.isNotEmpty() &&
                    neuralLm.encodeContext(st.words.asReversed().take(6))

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
                    // Bidirectional Right-Context Lookahead: check cand -> nextKnownLower
                    if (nextKnownLower != null) {
                        val rbf = mmapDict.getBigramFreq(candLastWord, nextKnownLower)
                        if (rbf > 0) transition += 34_000L + rbf / 2
                    }
                    // Neural LM long-range context score
                    if (beamNeuralReady) {
                        val logit = neuralLm.scoreCandidate(candFirstWord)
                        if (logit != 0f) transition += (logit.coerceIn(-4f, 8f) * 5_500f).toLong()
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
        neuralLm.close()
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
            "sy" to "saya", "sya" to "saya", "kmu" to "kamu", "tdk" to "tidak",
            "mkn" to "makan", "krj" to "kerja", "skrg" to "sekarang", "gmn" to "gimana",
            "knp" to "kenapa", "dmn" to "dimana", "blm" to "belum", "udh" to "udah",
            "bngtt" to "banget", "bgt" to "banget", "ktwa" to "ketawa", "tlg" to "tolong",
            "mksih" to "makasih", "bsk" to "besok", "kmrn" to "kemarin", "lgsg" to "langsung",
            "sbntr" to "sebentar", "trnyta" to "ternyata", "mngkin" to "mungkin",
            "teh" to "the", "recieve" to "receive", "definately" to "definitely",
            "tommorow" to "tomorrow", "seperate" to "separate", "occured" to "occurred",
            "becuase" to "because", "wich" to "which", "thier" to "their", "freind" to "friend",
            "lauhf" to "laugh", "wierd" to "weird", "untill" to "until", "beleive" to "believe"
        )
    }
}
