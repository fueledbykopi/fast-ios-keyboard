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
 * - Combines Text Shortcuts + Self-Learned User Words/Bigrams + mmap ID/EN Dictionary
 * - Typo-tolerant fuzzy suggestions (suggests corrections without ever auto-replacing)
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

        // 1. Exact or prefix match on Text Shortcuts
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

        // 2. Prefix completion + Typo-tolerant fuzzy suggestions when typing a word
        if (lower.isNotEmpty()) {
            val merged = LinkedHashMap<String, Int>()

            // 2a. Learned user words (exact prefix)
            for ((w, freq) in userWords) {
                if (w.lowercase().startsWith(lower) && !w.equals(currentWord, ignoreCase = true)) {
                    merged[w] = 120_000 + freq * 500
                }
            }

            // 2b. mmap ID + EN exact prefix matches
            for (m in mmapDict.suggestPrefix(lower, limit + 2)) {
                if (!merged.containsKey(m.word)) {
                    merged[m.word] = 60_000 + m.score
                }
            }

            // 2c. Typo-tolerant fuzzy suggestions (e.g. "selmat" -> "selamat", "bida" -> "bisa", "kyeboard" -> "keyboard")
            if (lower.length >= 2 && merged.size < limit) {
                val maxCost = if (lower.length <= 4) 2 else 4
                // Check learned user words for typos too
                for ((w, freq) in userWords) {
                    val wl = w.lowercase()
                    if (wl == lower || merged.containsKey(w)) continue
                    if (kotlin.math.abs(wl.length - lower.length) > 2) continue
                    val dist = mmapDict.weightedDamerauDistance(lower, wl, maxCost)
                    if (dist in 1..maxCost) {
                        merged[w] = (50_000 + freq * 200) / (dist + 1)
                    }
                }
                // Check mmap ID + EN dictionary for typos
                for (f in mmapDict.suggestFuzzy(lower, limit + 2)) {
                    if (!merged.containsKey(f.word)) {
                        merged[f.word] = f.score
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

        // 3. Next-word prediction after space (learned bigrams + dictionary bigrams)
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
