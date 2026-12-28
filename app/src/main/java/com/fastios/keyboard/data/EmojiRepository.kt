package com.fastios.keyboard.data

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

data class EmojiItem(val category: Int, val emoji: String, val keywords: String)

data class EmojiCategory(val id: Int, val icon: String, val label: String)

/**
 * Lazy-loaded 1,850+ Unicode CLDR Indonesian & English emoji bank.
 * Loaded only when the Emoji drawer or search opens, and released when closed (~0 MB RAM while typing).
 */
class EmojiRepository(private val context: Context) {

    private var cachedAll: List<EmojiItem>? = null

    val categories: List<EmojiCategory> = listOf(
        EmojiCategory(0, "🕒", "Recent"),
        EmojiCategory(1, "😀", "Smileys"),
        EmojiCategory(2, "👋", "People"),
        EmojiCategory(3, "🐾", "Animals"),
        EmojiCategory(4, "🍔", "Food"),
        EmojiCategory(5, "✈️", "Travel"),
        EmojiCategory(6, "⚽", "Activity"),
        EmojiCategory(7, "💡", "Objects"),
        EmojiCategory(8, "❤️", "Symbols"),
        EmojiCategory(9, "🏳️", "Flags")
    )

    private fun ensureLoaded(): List<EmojiItem> {
        cachedAll?.let { return it }
        val list = ArrayList<EmojiItem>(1900)
        try {
            context.assets.open("emoji_id_en.tsv").use { stream ->
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        val tab1 = line.indexOf('\t')
                        if (tab1 > 0) {
                            val tab2 = line.indexOf('\t', tab1 + 1)
                            if (tab2 > tab1) {
                                val cat = line.substring(0, tab1).toIntOrNull() ?: 1
                                val emoji = line.substring(tab1 + 1, tab2)
                                val kw = line.substring(tab2 + 1)
                                list.add(EmojiItem(cat, emoji, kw))
                            }
                        }
                        line = reader.readLine()
                    }
                }
            }
        } catch (_: Throwable) {
        }
        cachedAll = list
        return list
    }

    fun byCategory(catId: Int, recentEmojis: List<String>): List<EmojiItem> {
        if (catId == 0) {
            if (recentEmojis.isNotEmpty()) {
                return recentEmojis.map { EmojiItem(0, it, "") }
            }
            // Fallback starter recents on first install
            return listOf("😂", "🤣", "❤️", "🔥", "🙏", "👍", "😊", "😍", "✨", "☕", "😭", "😎", "🎉", "🚀")
                .map { EmojiItem(0, it, "") }
        }
        return ensureLoaded().filter { it.category == catId }
    }

    fun search(query: String, limit: Int = 70): List<EmojiItem> {
        val q = query.trim().lowercase()
        val all = ensureLoaded()
        if (q.isEmpty()) return all.take(limit)
        val out = ArrayList<EmojiItem>(limit)
        for (item in all) {
            if (item.keywords.contains(q) || item.emoji == q) {
                out.add(item)
                if (out.size >= limit) break
            }
        }
        return out
    }

    fun release() {
        cachedAll = null
    }
}
