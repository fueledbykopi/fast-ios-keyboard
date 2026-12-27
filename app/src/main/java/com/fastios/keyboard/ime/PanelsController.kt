package com.fastios.keyboard.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fastios.keyboard.data.ClipboardEntry
import com.fastios.keyboard.data.EmojiItem
import com.fastios.keyboard.data.EmojiRepository
import com.fastios.keyboard.data.FastKeyboardDb
import com.fastios.keyboard.theme.KeyboardTheme

/**
 * Lazy-built Clipboard & Emoji panels with REAL inline keyboard search.
 * Because an Android IME cannot type into an EditText inside its own window,
 * tapping the search bar switches into Inline Search Mode where KeyboardCanvasView
 * stays visible below and routes keystrokes directly to the search bar above it.
 */
class PanelsController(
    private val context: Context,
    private val db: FastKeyboardDb,
    private val onCommitText: (String) -> Unit,
    private val onClosePanel: () -> Unit,
    private val onStartInlineSearch: (isEmoji: Boolean) -> Unit
) {

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    // ---------- FULL CLIPBOARD PANEL ----------

    fun buildClipboardPanel(theme: KeyboardTheme, heightPx: Int): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                heightPx
            )
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setBackgroundColor(theme.bgColor)
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val backBtn = makePillButton("← Keys", theme.actionKeyBg, theme.actionKeyFg) { onClosePanel() }
        val searchTrigger = TextView(context).apply {
            text = "🔍 Cari teks clipboard..."
            setTextColor(theme.keyFg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply {
                setColor(theme.keyBg)
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
            setOnClickListener { onStartInlineSearch(false) }
        }
        val clearBtn = makePillButton("Clear", theme.actionKeyBg, theme.actionKeyFg) {
            db.clearUnpinnedClipboard()
            onClosePanel()
        }

        header.addView(backBtn)
        header.addView(searchTrigger)
        header.addView(clearBtn)
        root.addView(header)

        val emptyHint = TextView(context).apply {
            text = "Belum ada teks di clipboard. Copy teks apa saja atau tambah di Settings."
            gravity = Gravity.CENTER
            setTextColor(theme.keyFg)
            alpha = 0.7f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(16), dp(24), dp(16), dp(24))
            visibility = View.GONE
        }
        root.addView(emptyHint)

        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { topMargin = dp(6) }
        }

        lateinit var adapter: ClipboardAdapter
        fun reload() {
            val list = db.getClipboardItems("", 100)
            adapter.submit(list)
            emptyHint.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }

        adapter = ClipboardAdapter(
            theme = theme,
            onPaste = { entry ->
                onCommitText(entry.text)
                onClosePanel()
            },
            onTogglePin = { entry ->
                db.togglePin(entry.id, !entry.pinned)
                reload()
            },
            onDelete = { entry ->
                db.deleteClipboardItem(entry.id)
                reload()
            }
        )
        recycler.adapter = adapter
        reload()

        root.addView(recycler)
        return root
    }

    // ---------- FULL EMOJI PANEL ----------

    fun buildEmojiPanel(theme: KeyboardTheme, heightPx: Int): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                heightPx
            )
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setBackgroundColor(theme.bgColor)
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }

        val backBtn = makePillButton("← Keys", theme.actionKeyBg, theme.actionKeyFg) { onClosePanel() }
        val searchTrigger = TextView(context).apply {
            text = "🔍 Ketuk untuk cari emoji (ketawa, api, love...)"
            setTextColor(theme.keyFg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                setColor(theme.keyBg)
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
            }
            setOnClickListener { onStartInlineSearch(true) }
        }

        topRow.addView(backBtn)
        topRow.addView(searchTrigger)
        root.addView(topRow)

        val recycler = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 7)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val adapter = EmojiAdapter { emoji -> onCommitText(emoji) }
        recycler.adapter = adapter
        adapter.submit(EmojiRepository.all)

        root.addView(recycler)
        return root
    }

    // ---------- INLINE SEARCH STRIP (SITS ABOVE LIVE KEYBOARD) ----------

    inner class InlineSearchHolder(
        val container: LinearLayout,
        val queryLabel: TextView,
        val resultsRecycler: RecyclerView,
        private val isEmoji: Boolean,
        private val theme: KeyboardTheme
    ) {
        private val emojiAdapter = if (isEmoji) EmojiHorizontalAdapter { emoji -> onCommitText(emoji) } else null
        private val clipAdapter = if (!isEmoji) {
            ClipboardAdapter(
                theme = theme,
                onPaste = { entry ->
                    onCommitText(entry.text)
                    onClosePanel()
                },
                onTogglePin = { entry ->
                    db.togglePin(entry.id, !entry.pinned)
                    updateQuery(lastQuery)
                },
                onDelete = { entry ->
                    db.deleteClipboardItem(entry.id)
                    updateQuery(lastQuery)
                }
            )
        } else null

        private var lastQuery = ""

        init {
            if (isEmoji) {
                resultsRecycler.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
                resultsRecycler.adapter = emojiAdapter
            } else {
                resultsRecycler.layoutManager = LinearLayoutManager(context)
                resultsRecycler.adapter = clipAdapter
            }
            updateQuery("")
        }

        fun updateQuery(query: String) {
            lastQuery = query
            queryLabel.text = if (query.isEmpty()) {
                if (isEmoji) "🔍 Ketik kata kunci emoji (ketawa, api, love...)"
                else "🔍 Ketik kata kunci clipboard..."
            } else {
                "🔍 $query|"
            }

            if (isEmoji) {
                emojiAdapter?.submit(EmojiRepository.search(query))
            } else {
                clipAdapter?.submit(db.getClipboardItems(query, 30))
            }
        }
    }

    fun buildInlineSearchStrip(
        theme: KeyboardTheme,
        isEmoji: Boolean,
        onClearQuery: () -> Unit,
        onExitSearch: () -> Unit
    ): InlineSearchHolder {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(theme.topBarBg)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // Top search bar row
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val closeBtn = makePillButton("←", theme.actionKeyBg, theme.actionKeyFg) { onExitSearch() }
        val queryLabel = TextView(context).apply {
            setTextColor(theme.keyFg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            background = GradientDrawable().apply {
                setColor(theme.keyBg)
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
        }
        val clearBtn = makePillButton("✕", theme.actionKeyBg, theme.actionKeyFg) { onClearQuery() }

        bar.addView(closeBtn)
        bar.addView(queryLabel)
        bar.addView(clearBtn)
        container.addView(bar)

        val resultsH = if (isEmoji) dp(48) else dp(112)
        val resultsRecycler = RecyclerView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                resultsH
            ).apply { topMargin = dp(6) }
        }
        container.addView(resultsRecycler)

        return InlineSearchHolder(container, queryLabel, resultsRecycler, isEmoji, theme)
    }

    private fun makePillButton(text: String, bg: Int, fg: Int, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(bg)
                cornerRadius = dp(7).toFloat()
            }
            setOnClickListener { onClick() }
        }
    }

    // ---------- RECYCLER ADAPTERS ----------

    private inner class ClipboardAdapter(
        private val theme: KeyboardTheme,
        private val onPaste: (ClipboardEntry) -> Unit,
        private val onTogglePin: (ClipboardEntry) -> Unit,
        private val onDelete: (ClipboardEntry) -> Unit
    ) : RecyclerView.Adapter<ClipboardAdapter.VH>() {

        private var items: List<ClipboardEntry> = emptyList()

        fun submit(newItems: List<ClipboardEntry>) {
            items = newItems
            notifyDataSetChanged()
        }

        inner class VH(
            val row: LinearLayout,
            val textView: TextView,
            val pinBtn: TextView,
            val delBtn: TextView
        ) : RecyclerView.ViewHolder(row)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val cardBg = if (theme.keyBg == Color.TRANSPARENT) theme.chipBg else theme.keyBg
            val row = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(6), dp(9))
                background = GradientDrawable().apply {
                    setColor(cardBg)
                    cornerRadius = dp(8).toFloat()
                }
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(5) }
            }

            val tv = TextView(parent.context).apply {
                setTextColor(theme.keyFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val pin = TextView(parent.context).apply {
                setTextColor(theme.enterKeyBg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                paint.isFakeBoldText = true
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }

            val del = TextView(parent.context).apply {
                text = "✕"
                setTextColor(theme.keyFg)
                alpha = 0.75f
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(6), dp(4), dp(6), dp(4))
            }

            row.addView(tv)
            row.addView(pin)
            row.addView(del)
            return VH(row, tv, pin, del)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val prefix = if (item.pinned) "📌 " else ""
            val titlePart = if (item.label.isNotBlank()) "[${item.label}] " else ""
            holder.textView.text = "$prefix$titlePart${item.text}"
            holder.pinBtn.text = if (item.pinned) "Unpin" else "Pin"

            holder.textView.setOnClickListener { onPaste(item) }
            holder.pinBtn.setOnClickListener { onTogglePin(item) }
            holder.delBtn.setOnClickListener { onDelete(item) }
        }
    }

    private inner class EmojiAdapter(
        private val onPick: (String) -> Unit
    ) : RecyclerView.Adapter<EmojiAdapter.VH>() {

        private var items: List<EmojiItem> = emptyList()

        fun submit(newItems: List<EmojiItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        inner class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setPadding(0, dp(7), 0, dp(7))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            return VH(tv)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val emoji = items[position].emoji
            holder.tv.text = emoji
            holder.tv.setOnClickListener { onPick(emoji) }
        }
    }

    private inner class EmojiHorizontalAdapter(
        private val onPick: (String) -> Unit
    ) : RecyclerView.Adapter<EmojiHorizontalAdapter.VH>() {

        private var items: List<EmojiItem> = emptyList()

        fun submit(newItems: List<EmojiItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        inner class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            return VH(tv)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val emoji = items[position].emoji
            holder.tv.text = emoji
            holder.tv.setOnClickListener { onPick(emoji) }
        }
    }
}
