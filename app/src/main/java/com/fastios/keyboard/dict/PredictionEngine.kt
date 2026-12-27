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
 * Ultra-fast bilingual (ID + EN) prediction engine:
 * - Strictly NO autocorrect and NO auto-capital
 * - Combines Text Shortcuts + Self-Learned User Words/Bigrams + 43k+ mmap ID/EN Dictionary
 * - Always runs fuzzy typo + vowel-drop matching when typed word isn't an exact known word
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

        // 2. Prefix completion + Vowel-drop + Typo suggestions
        if (lower.isNotEmpty()) {
            val merged = LinkedHashMap<String, Int>()

            // 2a. Learned user words (exact prefix)
            for ((w, freq) in userWords) {
                if (w.lowercase().startsWith(lower) && !w.equals(currentWord, ignoreCase = true)) {
                    merged[w] = 140_000 + freq * 500
                }
            }

            // 2b. mmap ID + EN exact prefix completions
            for (m in mmapDict.suggestPrefix(lower, limit + 2)) {
                if (!merged.containsKey(m.word)) {
                    merged[m.word] = 75_000 + m.score
                }
            }

            // 2c. Typo + Vowel-drop fuzzy suggestions whenever:
            //     - fewer than `limit` prefix hits, OR
            //     - the typed string isn't a known word (e.g. "ktwa", "lauhf", "slmt")
            val knownExact = mmapDict.isKnownWord(lower) || userWords.containsKey(currentWord)
            if (lower.length >= 2 && (merged.size < limit || !knownExact)) {
                val maxCost = if (lower.length <= 4) 5 else 7

                // Check learned user words for typos / vowel-drop too
                for ((w, freq) in userWords) {
                    val wl = w.lowercase()
                    if (wl == lower || merged.containsKey(w)) continue
                    if (wl.length < lower.length - 2 || wl.length > lower.length + 4) continue
                    val subCost = if (wl.length > lower.length) mmapDict.subsequenceCost(lower, wl, maxCost) else maxCost + 1
                    val editCost = mmapDict.weightedDamerauDistance(lower, wl, minOf(maxCost, subCost - 1))
                    val best = minOf(subCost, editCost)
                    if (best in 1..maxCost) {
                        merged[w] = (90_000 + freq * 400) / (best + 1)
                    }
                }

                // Check 43k+ mmap ID + EN dictionary for typos & vowel-drops
                for (f in mmapDict.suggestFuzzy(lower, limit + 2)) {
                    val existing = merged[f.word]
                    // Boost fuzzy typo match above obscure prefix completions if current word is unknown
                    val fuzzyScore = if (!knownExact) 80_000 + f.score else f.score
                    if (existing == null || fuzzyScore > existing) {
                        merged[f.word] = fuzzyScore
                    }
                }
            }

            val sorted = merged.entries.sortedByDescending { it.value }
            for ((word, _) in sorted) {
                if (out.size >= limit) break
                out.add(
                    SuggestionItem(
                        display = word,
                        insertText = "$word ",
                        replaceCurrentWord = true
                    )
                )
            }
            return out
        }

        // 3. Next-word prediction after space
        if (!prevWord.isNullOrBlank()) {
            val prevLower = prevWord.lowercase()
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
                if (seen.add(b.word)) {
                    out.add(
                        SuggestionItem(
                            display = b.word,
                            insertText = "${b.word} ",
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
}
