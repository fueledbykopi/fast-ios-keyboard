package com.fastios.keyboard.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.fastios.keyboard.data.FastKeyboardDb
import com.fastios.keyboard.theme.KeyLayoutStyle
import com.fastios.keyboard.theme.SuggestionMode
import com.fastios.keyboard.theme.ThemePrefs
import com.fastios.keyboard.theme.ThemePresets

/**
 * Lightweight native SettingsActivity (v1.3.0):
 * - Activation & live test box
 * - Theme Picker (16 themes incl. 9 new flagship themes, no Minimalist Borderless)
 * - 4 Key Layout Styles + 6 Suggestion Modes (3, 4, 5 Scroll, 6 Compact, 6 Scroll, 6 2x3)
 * - Individual Enable / Disable switches for every smart feature
 * - Keyboard Height & Bottom Clearance sliders
 * - Pinned Clipboard quick add, Text Shortcuts manager, and 1-file JSON Backup/Restore
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: ThemePrefs
    private lateinit var db: FastKeyboardDb
    private lateinit var shortcutListContainer: LinearLayout
    private lateinit var themeStatusText: TextView
    private lateinit var layoutStatusText: TextView
    private lateinit var sugModeStatusText: TextView

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    companion object {
        private const val REQ_EXPORT_BACKUP = 1002
        private const val REQ_IMPORT_BACKUP = 1003
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = ThemePrefs(this)
        db = FastKeyboardDb(this)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(36))
        }
        scroll.addView(root)

        root.addView(makeHeading("FastIOS Keyboard v1.4.0", 22f))
        root.addView(
            makeSubtext("100% Offline • Dark & iOS 26 Themes • Smart FKB3 Engine • True Zero-Overhead Toggles • Tahan ☺ = Clipboard")
        )

        // --- SECTION 1: SETUP & TEST ---
        root.addView(makeSectionTitle("1. Aktivasi & Tes Mengetik"))
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        btnRow.addView(Button(this).apply {
            text = "Aktifkan Keyboard"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        })
        btnRow.addView(Button(this).apply {
            text = "Pilih Default"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        })
        root.addView(btnRow)

        root.addView(EditText(this).apply {
            hint = "Tes di sini (ketik atau highlight kalimat typo mis: sya mau mkn bngtt)..."
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        })

        // --- SECTION 2: SMART FEATURE TOGGLES (TRUE ZERO-OVERHEAD WHEN OFF) ---
        root.addView(makeSectionTitle("2. Enable / Disable Fitur (Matikan = Lebih Enteng)"))
        root.addView(makeSubtext("Setiap fitur yang dimatikan langsung berhenti berjalan (0 CPU/RAM/IPC ekstra)."))
        root.addView(makeSwitchRow("Exact (x, y) Spatial Decoder", "Koreksi typo dari titik sentuh asli jempol (OFF = 0 alokasi koordinat)", prefs.enableSpatialDecoder) {
            prefs.enableSpatialDecoder = it
        })
        root.addView(makeSwitchRow("Dynamic Hit-Box", "Perlebar area sentuh huruf berikutnya + awal kata (OFF = skip kalkulasi mask)", prefs.enableDynamicHitbox) {
            prefs.enableDynamicHitbox = it
        })
        root.addView(makeSwitchRow("Prediksi Konteks (Trigram & Bigram)", "Tebak kata berikutnya dari 2 kata sebelumnya (OFF = hemat IPC & lookup)", prefs.enableContextPrediction) {
            prefs.enableContextPrediction = it
        })
        root.addView(makeSwitchRow("Highlight / Selection Typo Repair", "Perbaiki kata/kalimat typo yang diblok (OFF = 0 Beam Search)", prefs.enableSelectionRepair) {
            prefs.enableSelectionRepair = it
        })
        root.addView(makeSwitchRow("Belajar dari Kata-Kata Saya", "Simpan kata & pola 3-kata pribadi (OFF = bebaskan cache RAM & 0 SQLite)", prefs.enableSelfLearning) {
            prefs.enableSelfLearning = it
        })
        root.addView(makeSwitchRow("Clipboard Auto-Capture", "Tangkap otomatis teks yang di-copy (OFF = matikan listener clipboard)", prefs.enableClipboardCapture) {
            prefs.enableClipboardCapture = it
        })
        root.addView(makeSwitchRow("Google Inline Autofill", "Tampilkan saran password/OTP/alamat dari Google (OFF = 0 request autofill)", prefs.enableInlineAutofill) {
            prefs.enableInlineAutofill = it
        })
        root.addView(makeSwitchRow("Tahan ⇧ → CAPS LOCK", "Tahan Shift 0,4 detik (atau ketuk 2×) untuk kunci kapital", prefs.enableCapsLockHold) {
            prefs.enableCapsLockHold = it
        })
        root.addView(makeSwitchRow("Key Borders (Batas Tombol)", "Tampilkan/sembunyikan kotak tombol", prefs.keyBorders) {
            prefs.keyBorders = it
        })

        // --- SECTION 3: SUGGESTION COUNT (3 - 6 WORDS) ---
        root.addView(makeSectionTitle("3. Jumlah & Gaya Bar Suggestion (3–6 Kata)"))
        sugModeStatusText = makeSubtext("Aktif: ${prefs.suggestionMode.label}")
        root.addView(sugModeStatusText)
        for (mode in SuggestionMode.entries) {
            root.addView(makeOptionCard(mode.label, null) {
                prefs.suggestionMode = mode
                sugModeStatusText.text = "Aktif: ${mode.label}"
                Toast.makeText(this, "Bar saran: ${mode.label}", Toast.LENGTH_SHORT).show()
            })
        }

        // --- SECTION 4: KEY LAYOUT STYLE (4 VARIATIONS) ---
        root.addView(makeSectionTitle("4. Variasi Key Layout"))
        layoutStatusText = makeSubtext("Layout aktif: ${prefs.keyLayoutStyle.label}")
        root.addView(layoutStatusText)
        for (style in KeyLayoutStyle.entries) {
            root.addView(makeOptionCard(style.label, null) {
                prefs.keyLayoutStyle = style
                layoutStatusText.text = "Layout aktif: ${style.label}"
                Toast.makeText(this, "Layout diubah ke ${style.label}", Toast.LENGTH_SHORT).show()
            })
        }

        // --- SECTION 5: THEME PICKER (DARK & iOS 26 INSPIRED ONLY) ---
        root.addView(makeSectionTitle("5. Tema Keyboard (Dark & iOS 26 Inspired)"))
        themeStatusText = makeSubtext("Tema aktif: ${prefs.currentTheme().name}")
        root.addView(themeStatusText)
        for (preset in ThemePresets.presets) {
            root.addView(makeOptionCard(preset.name, preset.bgColor) {
                prefs.themeId = preset.id
                themeStatusText.text = "Tema aktif: ${preset.name}"
                Toast.makeText(this, "Tema diubah ke ${preset.name}", Toast.LENGTH_SHORT).show()
            })
        }

        // --- SECTION 6: HEIGHT & BOTTOM CLEARANCE ---
        root.addView(makeSectionTitle("6. Tinggi & Jarak Bawah Keyboard"))
        val heightNames = arrayOf("Sangat Pendek", "Pendek", "Normal", "Tinggi", "Sangat Tinggi")
        val heightLabel = makeSubtext("Tinggi saat ini: ${heightNames[prefs.heightLevel - 1]}")
        root.addView(heightLabel)
        root.addView(SeekBar(this).apply {
            max = 4
            progress = prefs.heightLevel - 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    prefs.heightLevel = p + 1
                    heightLabel.text = "Tinggi saat ini: ${heightNames[p]}"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        })

        val bottomPadLabel = makeSubtext("Jarak Bawah (aman dari panah minimize & gesture): +${prefs.bottomPaddingDp} dp")
        root.addView(bottomPadLabel)
        root.addView(SeekBar(this).apply {
            max = 40
            progress = prefs.bottomPaddingDp
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    prefs.bottomPaddingDp = p
                    bottomPadLabel.text = "Jarak Bawah (aman dari panah minimize & gesture): +$p dp"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        })

        // --- SECTION 7: ADD PINNED CLIPBOARD ---
        root.addView(makeSectionTitle("7. Tambah Teks Pinned ke Clipboard"))
        val clipLabelInput = EditText(this).apply { hint = "Judul singkat (opsional, mis: Alamat)" }
        val clipTextInput = EditText(this).apply { hint = "Teks panjang yang ingin di-pin..." }
        root.addView(clipLabelInput)
        root.addView(clipTextInput)
        root.addView(Button(this).apply {
            text = "Simpan & Pin ke Clipboard"
            setOnClickListener {
                val txt = clipTextInput.text.toString().trim()
                val lbl = clipLabelInput.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(this@SettingsActivity, "Isi teks terlebih dahulu", Toast.LENGTH_SHORT).show()
                } else {
                    db.addClipboardItem(txt, pinned = true, label = lbl)
                    clipLabelInput.setText("")
                    clipTextInput.setText("")
                    Toast.makeText(this@SettingsActivity, "Teks disimpan & di-pin!", Toast.LENGTH_SHORT).show()
                }
            }
        })

        // --- SECTION 8: TEXT SHORTCUTS ---
        root.addView(makeSectionTitle("8. Text Shortcuts (Singkatan Otomatis)"))
        val trigInput = EditText(this).apply { hint = "Trigger (mis: ;alamat atau @@)" }
        val expInput = EditText(this).apply { hint = "Teks lengkap hasil ekspansi..." }
        root.addView(trigInput)
        root.addView(expInput)
        root.addView(Button(this).apply {
            text = "Tambah Shortcut"
            setOnClickListener {
                val t = trigInput.text.toString().trim()
                val e = expInput.text.toString().trim()
                if (t.isNotEmpty() && e.isNotEmpty()) {
                    db.upsertShortcut(t, e)
                    trigInput.setText("")
                    expInput.setText("")
                    refreshShortcutsList()
                    Toast.makeText(this@SettingsActivity, "Shortcut $t ditambahkan", Toast.LENGTH_SHORT).show()
                }
            }
        })
        shortcutListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(shortcutListContainer)
        refreshShortcutsList()

        // --- SECTION 9: 1-FILE BACKUP & RESTORE ---
        root.addView(makeSectionTitle("9. Backup & Restore Lokal (1 File JSON)"))
        root.addView(makeSubtext("Mencadangkan kata belajar, Pinned Clipboard, Shortcuts, tema, layout & toggle fitur."))
        val backupRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        backupRow.addView(Button(this).apply {
            text = "Export Backup"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "fastios_keyboard_backup.json")
                }
                startActivityForResult(intent, REQ_EXPORT_BACKUP)
            }
        })
        backupRow.addView(Button(this).apply {
            text = "Import Backup"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                }
                startActivityForResult(intent, REQ_IMPORT_BACKUP)
            }
        })
        root.addView(backupRow)

        setContentView(scroll)
    }

    private fun makeSwitchRow(title: String, subtitle: String, checked: Boolean, onChanged: (Boolean) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            val textCol = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                }
            }
            textCol.addView(TextView(this@SettingsActivity).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            })
            textCol.addView(TextView(this@SettingsActivity).apply {
                text = subtitle
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                alpha = 0.7f
            })
            val sw = Switch(this@SettingsActivity).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
            }
            addView(textCol)
            addView(sw)
        }
    }

    private fun makeOptionCard(labelText: String, dotColor: Int?, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#14888888"))
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(5) }
            if (dotColor != null) {
                addView(TextView(this@SettingsActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(dotColor)
                        setStroke(dp(1), Color.parseColor("#55888888"))
                    }
                })
            }
            addView(TextView(this@SettingsActivity).apply {
                text = labelText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            setOnClickListener { onClick() }
        }
    }

    private fun refreshShortcutsList() {
        shortcutListContainer.removeAllViews()
        for (s in db.getAllShortcuts()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(6))
            }
            val tv = TextView(this).apply {
                text = "${s.trigger}  →  ${s.expansion}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val del = Button(this).apply {
                text = "Hapus"
                setOnClickListener {
                    db.deleteShortcut(s.trigger)
                    refreshShortcutsList()
                }
            }
            row.addView(tv)
            row.addView(del)
            shortcutListContainer.addView(row)
        }
    }

    @Deprecated("Using native Activity result for minimal dependency footprint")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri: Uri = data.data ?: return

        when (requestCode) {
            REQ_EXPORT_BACKUP -> exportBackup(uri)
            REQ_IMPORT_BACKUP -> importBackup(uri)
        }
    }

    private fun exportBackup(uri: Uri) {
        try {
            val json = db.exportToJson(prefs.toJson())
            contentResolver.openOutputStream(uri)?.use { os ->
                os.write(json.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "Backup berhasil disimpan!", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Toast.makeText(this, "Gagal export: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun importBackup(uri: Uri) {
        try {
            val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return
            val restoredPrefs = db.importFromJson(json)
            if (restoredPrefs == null) {
                Toast.makeText(this, "Format file backup tidak valid", Toast.LENGTH_SHORT).show()
                return
            }
            prefs.applyJson(restoredPrefs)
            themeStatusText.text = "Tema aktif: ${prefs.currentTheme().name}"
            layoutStatusText.text = "Layout aktif: ${prefs.keyLayoutStyle.label}"
            sugModeStatusText.text = "Aktif: ${prefs.suggestionMode.label}"
            refreshShortcutsList()
            Toast.makeText(this, "Backup berhasil dipulihkan!", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Toast.makeText(this, "Gagal import: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun makeHeading(text: String, sp: Float): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        paint.isFakeBoldText = true
    }

    private fun makeSectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        paint.isFakeBoldText = true
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(18); bottomMargin = dp(4) }
    }

    private fun makeSubtext(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        alpha = 0.75f
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2); bottomMargin = dp(4) }
    }

    override fun onDestroy() {
        super.onDestroy()
        db.close()
    }
}
