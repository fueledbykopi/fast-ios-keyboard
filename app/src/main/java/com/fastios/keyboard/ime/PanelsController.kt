package com.fastios.keyboard.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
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
 * Lazy-built Clipboard (Pinned + Large History + Search) and Emoji Search (ID+EN) panels.
 * Created only when opened and cleared when closed to keep RAM usage ultra-low.
 */
class PanelsController(
    private val context: Context,
    private val db: FastKeyboardDb,
    private val onCommitText: (String) -> Unit,
    private val onClosePanel: () -> Unit
) {

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    // ---------- CLIPBOARD PANEL ----------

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

        // Header bar
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val backBtn = makePillButton("← Keys", theme.chipBg, theme.chipFg) { onClosePanel() }
        val title = TextView(context).apply {
            text = "Clipboard (Pinned & History)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(theme.keyFg)
            setPadding(dp(8), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val clearBtn = makePillButton("Clear", theme.chipBg, theme.chipFg) {
            db.clearUnpinnedClipboard()
            onClosePanel()
        }

        header.addView(backBtn)
        header.addView(title)
        header.addView(clearBtn)
        root.addView(header)

        // Search input (filters pinned & recent clipboard items)
        val searchBox = EditText(context).apply {
            hint = "Cari teks tersimpan..."
            setHintTextColor(Color.argb(140, Color.red(theme.keyFg), Color.green(theme.keyFg), Color.blue(theme.keyFg)))
            setTextColor(theme.keyFg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            isSingleLine = true
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(theme.chipBg)
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
        }
        root.addView(searchBox)

        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val adapter = ClipboardAdapter(theme,
            onPaste = { entry ->
                onCommitText(entry.text)
                onClosePanel()
            },
            onTogglePin = { entry ->
                db.togglePin(entry.id, !entry.pinned)
                (recycler.adapter as? ClipboardAdapter)?.submit(db.getClipboardItems(searchBox.text.toString(), 80))
            },
            onDelete = { entry ->
                db.deleteClipboardItem(entry.id)
                (recycler.adapter as? ClipboardAdapter)?.submit(db.getClipboardItems(searchBox.text.toString(), 80))
            }
        )
        recycler.adapter = adapter
        adapter.submit(db.getClipboardItems("", 80))

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                adapter.submit(db.getClipboardItems(s?.toString().orEmpty(), 80))
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        root.addView(recycler)
        return root
    }

    // ---------- EMOJI SEARCH PANEL (ID + EN) ----------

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

        val backBtn = makePillButton("← Keys", theme.chipBg, theme.chipFg) { onClosePanel() }
        val searchBox = EditText(context).apply {
            hint = "Cari emoji (ketawa, api, love, kopi...)"
            setHintTextColor(Color.argb(140, Color.red(theme.keyFg), Color.green(theme.keyFg), Color.blue(theme.keyFg)))
            setTextColor(theme.keyFg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            isSingleLine = true
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(theme.chipBg)
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
            }
        }

        topRow.addView(backBtn)
        topRow.addView(searchBox)
        root.addView(topRow)

        val recycler = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 7)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val adapter = EmojiAdapter(theme) { emoji -> onCommitText(emoji) }
        recycler.adapter = adapter
        adapter.submit(EmojiRepository.all)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                adapter.submit(EmojiRepository.search(s?.toString().orEmpty()))
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        root.addView(recycler)
        return root
    }

    private fun makePillButton(text: String, bg: Int, fg: Int, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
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
            val row = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(6), dp(8))
                background = GradientDrawable().apply {
                    setColor(theme.chipBg)
                    cornerRadius = dp(8).toFloat()
                }
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(5) }
            }

            val tv = TextView(parent.context).apply {
                setTextColor(theme.chipFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val pin = TextView(parent.context).apply {
                setTextColor(theme.chipFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }

            val del = TextView(parent.context).apply {
                text = "✕"
                setTextColor(theme.chipFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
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
        private val theme: KeyboardTheme,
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setPadding(0, dp(6), 0, dp(6))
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
}
