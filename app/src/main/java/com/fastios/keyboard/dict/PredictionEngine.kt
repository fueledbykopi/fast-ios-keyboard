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
    val isUndo: Boolean = false
)

/**
 * Best-in-class offline bilingual (ID + EN) prediction engine (v1.2.0):
 * - Strictly NO autocorrect and NO auto-capital
 * - Context-aware prefix completion ("terima k" -> "kasih", "thank y" -> "you")
 * - Missing-space word splitting ("mautanya" -> "mau tanya", "thankyou" -> "thank you")
 * - English contractions ("dont" -> "don't", "im" -> "I'm", "youre" -> "you're")
 * - Case-preserving suggestions ("Sel" -> "Selamat", "SEL" -> "SELAMAT")
 * - SymSpell Delete-1 + Consonant Skeleton + Stretch Normalizer + 2D QWERTY + Language-Lock
 * - Long-press forget learned word support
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

    fun learnWordAsync(word: String, prevWord: String?) {
        val clean = word.trim()
        if (clean.length < 2 || clean.length > 48) return
        val current = userWords[clean] ?: 0
        if (userWords.size < 2500 || current > 0) {
            userWords[clean] = current + 1
        }
        ioExecutor.execute {
            try {
                db.recordWord(clean, prevWord)
            } catch (_: Throwable) {
            }
        }
    }

    fun forgetWordAsync(word: String) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val iter = userWords.keys.iterator()
        while (iter.hasNext()) {
            if (iter.next().equals(clean, ignoreCase = true)) {
                iter.remove()
            }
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
        // Special English contractions like I'm / I've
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
        undoText: String? = null,
        limit: Int = 3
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

        val preferredLang = if (prevLower != null) {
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

        // 2. Active Word: Contractions + Context Prefix Completion + Word Split + Smart Typos
        if (lower.isNotEmpty()) {
            val merged = LinkedHashMap<String, Int>()

            // 2a. English contraction suggestion ("dont" -> "don't", "im" -> "I'm")
            CONTRACTIONS[lower]?.let { contracted ->
                merged[contracted] = 220_000
            }

            // 2b. Learned user words (exact prefix)
            for ((w, freq) in userWords) {
                if (w.lowercase().startsWith(lower) && !w.equals(currentWord, ignoreCase = true)) {
                    merged[w] = 160_000 + freq * 500
                }
            }

            // 2c. Context-aware mmap ID + EN exact prefix completions
            for (m in mmapDict.suggestPrefix(lower, prevLower, preferredLang, limit + 3)) {
                val displayWord = CONTRACTIONS[m.word] ?: m.word
                val score = 85_000 + m.score
                val prev = merged[displayWord]
                if (prev == null || score > prev) {
                    merged[displayWord] = score
                }
            }

            val knownExact = mmapDict.isKnownWord(lower) || userWords.containsKey(currentWord) || CONTRACTIONS.containsKey(lower)

            // 2d. Missing-space word split ("mautanya" -> "mau tanya", "thankyou" -> "thank you")
            if (!knownExact && lower.length >= 5) {
                mmapDict.suggestWordSplit(lower)?.let { split ->
                    val splitScore = 95_000 + split.score
                    val prev = merged[split.word]
                    if (prev == null || splitScore > prev) {
                        merged[split.word] = splitScore
                    }
                }
            }

            // 2e. Smart Typo + Skeleton + SymSpell + Context Bigram Reranking
            if (lower.length >= 2 && (merged.size < limit || !knownExact)) {
                val maxCost = if (lower.length <= 4) 5 else 7

                for ((w, freq) in userWords) {
                    val wl = w.lowercase()
                    if (wl == lower || merged.containsKey(w)) continue
                    if (wl.length < lower.length - 2 || wl.length > lower.length + 4) continue
                    val subCost = if (wl.length > lower.length) mmapDict.subsequenceCost(lower, wl, maxCost) else maxCost + 1
                    val editCost = mmapDict.weightedDamerauDistance(lower, wl, minOf(maxCost, subCost - 1))
                    val best = minOf(subCost, editCost)
                    if (best in 1..maxCost) {
                        merged[w] = (100_000 + freq * 400) / (best + 1)
                    }
                }

                for (f in mmapDict.suggestSmartTypos(lower, prevLower, preferredLang, limit + 3)) {
                    val displayWord = CONTRACTIONS[f.word] ?: f.word
                    val typoScore = if (!knownExact) 95_000 + f.score else f.score
                    val existing = merged[displayWord]
                    if (existing == null || typoScore > existing) {
                        merged[displayWord] = typoScore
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

        // 3. Next-word prediction after space (user learned bigrams + 28.9k real ID/EN bigrams)
        if (prevLower != null) {
            val seen = HashSet<String>()

            for ((nextW, _) in db.getUserBigrams(prevLower, limit)) {
                if (out.size >= limit) break
                if (seen.add(nextW.lowercase())) {
                    out.add(
                        SuggestionItem(
                            display = nextW,
                            insertText = "$nextW ",
                            replaceCurrentWord = false
                        )
                    )
                }
            }

            for (b in mmapDict.suggestNextWords(prevLower, limit)) {
                if (out.size >= limit) break
                val displayWord = CONTRACTIONS[b.word] ?: b.word
                if (seen.add(displayWord.lowercase())) {
                    out.add(
                        SuggestionItem(
                            display = displayWord,
                            insertText = "$displayWord ",
                            replaceCurrentWord = false
                        )
                    )
                }
            }

            val fallbacks = if (preferredLang == MmapDictionary.LANG_EN) {
                listOf("the", "to", "and")
            } else {
                listOf("yang", "di", "dan")
            }
            for (fb in fallbacks) {
                if (out.size >= limit) break
                if (fb != prevLower && seen.add(fb)) {
                    out.add(
                        SuggestionItem(
                            display = fb,
                            insertText = "$fb ",
                            replaceCurrentWord = false
                        )
                    )
                }
            }
        }

        return out
    }

    override fun close() {
        ioExecutor.shutdown()
        mmapDict.close()
    }

    companion object {
        private val CONTRACTIONS = mapOf(
            "dont" to "don't",
            "cant" to "can't",
            "wont" to "won't",
            "im" to "I'm",
            "ive" to "I've",
            "id" to "I'd",
            "youre" to "you're",
            "youve" to "you've",
            "theyre" to "they're",
            "thats" to "that's",
            "whats" to "what's",
            "whos" to "who's",
            "heres" to "here's",
            "theres" to "there's",
            "didnt" to "didn't",
            "doesnt" to "doesn't",
            "isnt" to "isn't",
            "arent" to "aren't",
            "wasnt" to "wasn't",
            "werent" to "weren't",
            "wouldnt" to "wouldn't",
            "couldnt" to "couldn't",
            "shouldnt" to "shouldn't",
            "havent" to "haven't",
            "hasnt" to "hasn't"
        )
    }
}
