package com.fastios.keyboard.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

data class ClipboardEntry(
    val id: Long,
    val text: String,
    val label: String,
    val pinned: Boolean,
    val createdAt: Long
)

data class ShortcutEntry(
    val trigger: String,
    val expansion: String
)

/**
 * Lightweight pure-SQLite storage (WAL mode, zero ORM overhead) for:
 * - Self-learning user words & bigrams
 * - Clipboard history (supports hundreds of entries + unlimited pinned items)
 * - Text shortcuts / quick snippets
 * - Full 1-file JSON backup & restore
 */
class FastKeyboardDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "fast_ios_kb.db", null, 2) {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE user_words (
                word TEXT PRIMARY KEY,
                freq INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE user_bigrams (
                prev_word TEXT NOT NULL,
                next_word TEXT NOT NULL,
                freq INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (prev_word, next_word)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_user_bigrams_prev ON user_bigrams(prev_word, freq DESC)")

        createV2Tables(db)

        db.execSQL(
            """
            CREATE TABLE clipboard_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                text TEXT NOT NULL,
                label TEXT NOT NULL DEFAULT '',
                is_pinned INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_clip_sort ON clipboard_items(is_pinned DESC, created_at DESC)")

        db.execSQL(
            """
            CREATE TABLE text_shortcuts (
                trigger TEXT PRIMARY KEY,
                expansion TEXT NOT NULL
            )
            """.trimIndent()
        )

        val starter = listOf(
            ";salam" to "Halo, terima kasih sudah menghubungi!",
            ";ok" to "Oke siap, terima kasih ya!"
        )
        for ((k, v) in starter) {
            val cv = ContentValues().apply {
                put("trigger", k)
                put("expansion", v)
            }
            db.insertWithOnConflict("text_shortcuts", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    private fun createV2Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS user_trigrams (
                w1 TEXT NOT NULL,
                w2 TEXT NOT NULL,
                w3 TEXT NOT NULL,
                freq INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (w1, w2, w3)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_user_trigrams_pair ON user_trigrams(w1, w2, freq DESC)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS recent_emojis (
                emoji TEXT PRIMARY KEY,
                freq INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createV2Tables(db)
        }
    }

    // ---------- SELF LEARNING (WORDS + BIGRAMS + TRIGRAMS) ----------

    fun recordWord(word: String, prevWord: String?, prev2Word: String? = null) {
        val clean = word.trim()
        if (clean.length < 2 || clean.length > 48) return
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.execSQL(
            """
            INSERT INTO user_words(word, freq, updated_at) VALUES(?, 1, ?)
            ON CONFLICT(word) DO UPDATE SET freq = freq + 1, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf(clean, now)
        )
        if (!prevWord.isNullOrBlank() && prevWord.length <= 48) {
            val p1 = prevWord.lowercase()
            db.execSQL(
                """
                INSERT INTO user_bigrams(prev_word, next_word, freq, updated_at) VALUES(?, ?, 1, ?)
                ON CONFLICT(prev_word, next_word) DO UPDATE SET freq = freq + 1, updated_at = excluded.updated_at
                """.trimIndent(),
                arrayOf(p1, clean, now)
            )
            if (!prev2Word.isNullOrBlank() && prev2Word.length <= 48) {
                db.execSQL(
                    """
                    INSERT INTO user_trigrams(w1, w2, w3, freq, updated_at) VALUES(?, ?, ?, 1, ?)
                    ON CONFLICT(w1, w2, w3) DO UPDATE SET freq = freq + 1, updated_at = excluded.updated_at
                    """.trimIndent(),
                    arrayOf(prev2Word.lowercase(), p1, clean, now)
                )
            }
        }
    }

    fun loadTopUserWords(limit: Int = 2000): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        readableDatabase.rawQuery(
            "SELECT word, freq FROM user_words ORDER BY freq DESC, updated_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out[c.getString(0)] = c.getInt(1)
            }
        }
        return out
    }

    fun getUserBigrams(prevLower: String, limit: Int = 6): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>(limit)
        readableDatabase.rawQuery(
            "SELECT next_word, freq FROM user_bigrams WHERE prev_word = ? ORDER BY freq DESC, updated_at DESC LIMIT ?",
            arrayOf(prevLower, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(c.getString(0) to c.getInt(1))
            }
        }
        return out
    }

    fun getUserTrigrams(w1Lower: String, w2Lower: String, limit: Int = 6): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>(limit)
        readableDatabase.rawQuery(
            "SELECT w3, freq FROM user_trigrams WHERE w1 = ? AND w2 = ? ORDER BY freq DESC, updated_at DESC LIMIT ?",
            arrayOf(w1Lower, w2Lower, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(c.getString(0) to c.getInt(1))
            }
        }
        return out
    }

    fun loadTopUserBigrams(limit: Int = 1500): Map<String, List<Pair<String, Int>>> {
        val out = HashMap<String, ArrayList<Pair<String, Int>>>()
        readableDatabase.rawQuery(
            "SELECT prev_word, next_word, freq FROM user_bigrams ORDER BY freq DESC, updated_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val p = c.getString(0)
                val list = out.getOrPut(p) { ArrayList(4) }
                if (list.size < 6) list.add(c.getString(1) to c.getInt(2))
            }
        }
        return out
    }

    fun loadTopUserTrigrams(limit: Int = 1500): Map<String, List<Pair<String, Int>>> {
        val out = HashMap<String, ArrayList<Pair<String, Int>>>()
        readableDatabase.rawQuery(
            "SELECT w1, w2, w3, freq FROM user_trigrams ORDER BY freq DESC, updated_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val key = "${c.getString(0)} ${c.getString(1)}"
                val list = out.getOrPut(key) { ArrayList(4) }
                if (list.size < 6) list.add(c.getString(2) to c.getInt(3))
            }
        }
        return out
    }

    fun forgetUserWord(word: String) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val low = clean.lowercase()
        val db = writableDatabase
        db.delete("user_words", "LOWER(word) = ?", arrayOf(low))
        db.delete("user_bigrams", "LOWER(next_word) = ? OR LOWER(prev_word) = ?", arrayOf(low, low))
        db.delete("user_trigrams", "LOWER(w1) = ? OR LOWER(w2) = ? OR LOWER(w3) = ?", arrayOf(low, low, low))
    }

    // ---------- RECENT EMOJIS ----------

    fun recordEmojiUsage(emoji: String) {
        if (emoji.isEmpty()) return
        writableDatabase.execSQL(
            """
            INSERT INTO recent_emojis(emoji, freq, updated_at) VALUES(?, 1, ?)
            ON CONFLICT(emoji) DO UPDATE SET freq = freq + 1, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf(emoji, System.currentTimeMillis())
        )
    }

    fun getRecentEmojis(limit: Int = 35): List<String> {
        val out = ArrayList<String>(limit)
        readableDatabase.rawQuery(
            "SELECT emoji FROM recent_emojis ORDER BY updated_at DESC, freq DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    // ---------- CLIPBOARD (PIN + LARGE TEXT BANK) ----------

    fun addClipboardItem(text: String, pinned: Boolean = false, label: String = "") {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = writableDatabase

        // Deduplicate: if exact text exists, bump timestamp (preserve pin status if already pinned)
        var existingId = -1L
        var existingPinned = false
        var existingLabel = label
        db.rawQuery(
            "SELECT id, is_pinned, label FROM clipboard_items WHERE text = ? LIMIT 1",
            arrayOf(trimmed)
        ).use { c ->
            if (c.moveToFirst()) {
                existingId = c.getLong(0)
                existingPinned = c.getInt(1) == 1
                if (existingLabel.isEmpty()) existingLabel = c.getString(2)
            }
        }

        if (existingId != -1L) {
            val cv = ContentValues().apply {
                put("created_at", now)
                put("is_pinned", if (existingPinned || pinned) 1 else 0)
                put("label", existingLabel)
            }
            db.update("clipboard_items", cv, "id = ?", arrayOf(existingId.toString()))
        } else {
            val cv = ContentValues().apply {
                put("text", trimmed)
                put("label", label)
                put("is_pinned", if (pinned) 1 else 0)
                put("created_at", now)
            }
            db.insert("clipboard_items", null, cv)

            // Keep up to 500 unpinned history entries; pinned entries are NEVER auto-deleted
            db.execSQL(
                """
                DELETE FROM clipboard_items
                WHERE is_pinned = 0 AND id NOT IN (
                    SELECT id FROM clipboard_items WHERE is_pinned = 0 ORDER BY created_at DESC LIMIT 500
                )
                """.trimIndent()
            )
        }
    }

    fun getClipboardItems(query: String = "", limit: Int = 60, offset: Int = 0): List<ClipboardEntry> {
        val out = ArrayList<ClipboardEntry>()
        val trimmed = query.trim()
        val cursor = if (trimmed.isEmpty()) {
            readableDatabase.rawQuery(
                "SELECT id, text, label, is_pinned, created_at FROM clipboard_items ORDER BY is_pinned DESC, created_at DESC LIMIT ? OFFSET ?",
                arrayOf(limit.toString(), offset.toString())
            )
        } else {
            val like = "%$trimmed%"
            readableDatabase.rawQuery(
                "SELECT id, text, label, is_pinned, created_at FROM clipboard_items WHERE text LIKE ? OR label LIKE ? ORDER BY is_pinned DESC, created_at DESC LIMIT ? OFFSET ?",
                arrayOf(like, like, limit.toString(), offset.toString())
            )
        }
        cursor.use { c ->
            while (c.moveToNext()) {
                out.add(
                    ClipboardEntry(
                        id = c.getLong(0),
                        text = c.getString(1),
                        label = c.getString(2),
                        pinned = c.getInt(3) == 1,
                        createdAt = c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun togglePin(id: Long, pinned: Boolean) {
        val cv = ContentValues().apply { put("is_pinned", if (pinned) 1 else 0) }
        writableDatabase.update("clipboard_items", cv, "id = ?", arrayOf(id.toString()))
    }

    fun deleteClipboardItem(id: Long) {
        writableDatabase.delete("clipboard_items", "id = ?", arrayOf(id.toString()))
    }

    fun clearUnpinnedClipboard() {
        writableDatabase.delete("clipboard_items", "is_pinned = 0", null)
    }

    // ---------- TEXT SHORTCUTS ----------

    fun getAllShortcuts(): List<ShortcutEntry> {
        val out = ArrayList<ShortcutEntry>()
        readableDatabase.rawQuery(
            "SELECT trigger, expansion FROM text_shortcuts ORDER BY trigger ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(ShortcutEntry(c.getString(0), c.getString(1)))
            }
        }
        return out
    }

    fun upsertShortcut(trigger: String, expansion: String) {
        val t = trigger.trim().lowercase()
        val e = expansion.trim()
        if (t.isEmpty() || e.isEmpty()) return
        val cv = ContentValues().apply {
            put("trigger", t)
            put("expansion", e)
        }
        writableDatabase.insertWithOnConflict("text_shortcuts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteShortcut(trigger: String) {
        writableDatabase.delete("text_shortcuts", "trigger = ?", arrayOf(trigger.trim().lowercase()))
    }

    // ---------- 1-FILE JSON BACKUP & RESTORE ----------

    fun exportToJson(prefsJson: JSONObject): String {
        val root = JSONObject()
        root.put("format", "FastIOSKeyboardBackup")
        root.put("version", 1)
        root.put("prefs", prefsJson)

        val wordsArr = JSONArray()
        readableDatabase.rawQuery("SELECT word, freq FROM user_words", null).use { c ->
            while (c.moveToNext()) {
                wordsArr.put(JSONObject().put("w", c.getString(0)).put("f", c.getInt(1)))
            }
        }
        root.put("user_words", wordsArr)

        val bigramsArr = JSONArray()
        readableDatabase.rawQuery("SELECT prev_word, next_word, freq FROM user_bigrams", null).use { c ->
            while (c.moveToNext()) {
                bigramsArr.put(
                    JSONObject()
                        .put("p", c.getString(0))
                        .put("n", c.getString(1))
                        .put("f", c.getInt(2))
                )
            }
        }
        root.put("user_bigrams", bigramsArr)

        val clipsArr = JSONArray()
        readableDatabase.rawQuery(
            "SELECT text, label, is_pinned, created_at FROM clipboard_items WHERE is_pinned = 1",
            null
        ).use { c ->
            while (c.moveToNext()) {
                clipsArr.put(
                    JSONObject()
                        .put("t", c.getString(0))
                        .put("l", c.getString(1))
                        .put("p", c.getInt(2) == 1)
                        .put("c", c.getLong(3))
                )
            }
        }
        root.put("pinned_clipboard", clipsArr)

        val shortcutsArr = JSONArray()
        for (s in getAllShortcuts()) {
            shortcutsArr.put(JSONObject().put("k", s.trigger).put("v", s.expansion))
        }
        root.put("shortcuts", shortcutsArr)
        return root.toString(2)
    }

    fun importFromJson(jsonStr: String): JSONObject? {
        val root = JSONObject(jsonStr)
        if (root.optString("format") != "FastIOSKeyboardBackup") return null

        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            root.optJSONArray("user_words")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.execSQL(
                        "INSERT INTO user_words(word, freq, updated_at) VALUES(?, ?, ?) ON CONFLICT(word) DO UPDATE SET freq = MAX(freq, excluded.freq)",
                        arrayOf(o.getString("w"), o.getInt("f"), now)
                    )
                }
            }
            root.optJSONArray("user_bigrams")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.execSQL(
                        "INSERT INTO user_bigrams(prev_word, next_word, freq, updated_at) VALUES(?, ?, ?, ?) ON CONFLICT(prev_word, next_word) DO UPDATE SET freq = MAX(freq, excluded.freq)",
                        arrayOf(o.getString("p"), o.getString("n"), o.getInt("f"), now)
                    )
                }
            }
            root.optJSONArray("pinned_clipboard")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    addClipboardItem(
                        text = o.getString("t"),
                        pinned = true,
                        label = o.optString("l", "")
                    )
                }
            }
            root.optJSONArray("shortcuts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    upsertShortcut(o.getString("k"), o.getString("v"))
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return root.optJSONObject("prefs")
    }
}
