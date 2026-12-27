package com.fastios.keyboard.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import com.fastios.keyboard.theme.ThemePrefs
import com.fastios.keyboard.theme.ThemePresets
import java.io.File
import java.io.FileOutputStream

/**
 * Ultra-lightweight Settings Activity (native Android widgets, zero AppCompat/Compose bloat):
 * - Enable & select FastIOS Keyboard + test input box
 * - Gboard-style Theme Picker (iOS Light/Dark, Fast Dark/Light, Colors, Gradients, Custom Photo + Brightness, Key Borders)
 * - Custom Keyboard Height (5 levels, no one-handed mode)
 * - Manual Pinned Clipboard entry
 * - Text Shortcuts manager
 * - 1-File JSON Export / Import backup (Storage Access Framework, zero permissions)
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: ThemePrefs
    private lateinit var db: FastKeyboardDb
    private lateinit var shortcutListContainer: LinearLayout
    private lateinit var themeStatusText: TextView

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    companion object {
        private const val REQ_PICK_WALLPAPER = 1001
        private const val REQ_EXPORT_BACKUP = 1002
        private const val REQ_IMPORT_BACKUP = 1003
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = ThemePrefs(this)
        db = FastKeyboardDb(this)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        scroll.addView(root)

        // Title
        root.addView(makeHeading("FastIOS Keyboard", 22f))
        root.addView(
            makeSubtext("100% Offline • Layout US Gboard • Tampilan iOS & Fast Theme • No Autocorrect / No Auto-Cap")
        )

        // --- SECTION 1: SETUP & TEST ---
        root.addView(makeSectionTitle("1. Aktivasi & Tes Mengetik"))
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        btnRow.addView(Button(this).apply {
            text = "Aktifkan Keyboard"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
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
            hint = "Ketuk di sini untuk tes keyboard (coba ;salam atau geser spasi)..."
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        })

        // --- SECTION 2: GBOARD-STYLE THEME PICKER ---
        root.addView(makeSectionTitle("2. Tema (iOS, Fast Mode & Gaya Gboard)"))
        themeStatusText = makeSubtext("Tema aktif: ${prefs.currentTheme().name}")
        root.addView(themeStatusText)

        for (preset in ThemePresets.presets) {
            if (preset.id == ThemePresets.ID_CUSTOM_IMAGE) continue
            val item = LinearLayout(this).apply {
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
                ).apply { topMargin = dp(6) }
                setOnClickListener {
                    prefs.themeId = preset.id
                    themeStatusText.text = "Tema aktif: ${preset.name}"
                    Toast.makeText(this@SettingsActivity, "Tema diubah ke ${preset.name}", Toast.LENGTH_SHORT).show()
                }
            }
            val dot = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(preset.bgColor)
                    setStroke(dp(1), Color.parseColor("#55888888"))
                }
            }
            val label = TextView(this).apply {
                text = preset.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            item.addView(dot)
            item.addView(label)
            root.addView(item)
        }

        // Custom Photo from Gallery
        root.addView(Button(this).apply {
            text = "Pilih Foto Wallpaper dari Galeri (Gaya Gboard)"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                startActivityForResult(intent, REQ_PICK_WALLPAPER)
            }
        })

        // Brightness slider for custom wallpaper
        val brightLabel = makeSubtext("Kecerahan Foto Wallpaper: ${prefs.wallpaperBrightness}%")
        root.addView(brightLabel)
        root.addView(SeekBar(this).apply {
            max = 75 // 15..90
            progress = (prefs.wallpaperBrightness - 15).coerceIn(0, 75)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + 15
                    prefs.wallpaperBrightness = v
                    brightLabel.text = "Kecerahan Foto Wallpaper: $v%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        })

        // Key Borders Switch
        val borderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        borderRow.addView(TextView(this).apply {
            text = "Key Borders (Batas Tombol)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        borderRow.addView(Switch(this).apply {
            isChecked = prefs.keyBorders
            setOnCheckedChangeListener { _, isChecked ->
                prefs.keyBorders = isChecked
            }
        })
        root.addView(borderRow)

        // --- SECTION 3: CUSTOM HEIGHT (NO ONE-HANDED MODE) ---
        root.addView(makeSectionTitle("3. Tinggi Keyboard"))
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

        // --- SECTION 4: ADD PINNED CLIPBOARD ---
        root.addView(makeSectionTitle("4. Tambah Teks Pinned ke Clipboard"))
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

        // --- SECTION 5: TEXT SHORTCUTS ---
        root.addView(makeSectionTitle("5. Text Shortcuts (Singkatan Otomatis)"))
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

        // --- SECTION 6: 1-FILE BACKUP & RESTORE ---
        root.addView(makeSectionTitle("6. Backup & Restore Lokal (1 File JSON)"))
        root.addView(makeSubtext("Mencadangkan kata yang dipelajari, Pinned Clipboard, Text Shortcuts, dan pengaturan tema."))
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
            REQ_PICK_WALLPAPER -> saveResizedWallpaper(uri)
            REQ_EXPORT_BACKUP -> exportBackup(uri)
            REQ_IMPORT_BACKUP -> importBackup(uri)
        }
    }

    private fun saveResizedWallpaper(uri: Uri) {
        try {
            // Decode downscaled so wallpaper never consumes large RAM
            val input = contentResolver.openInputStream(uri) ?: return
            val raw = BitmapFactory.decodeStream(input)
            input.close()
            if (raw == null) return

            val maxDim = 1080
            val scale = minOf(1f, maxDim.toFloat() / maxOf(raw.width, raw.height))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true)
            } else raw

            val outFile = File(filesDir, "custom_wallpaper.jpg")
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, fos)
            }
            if (scaled !== raw) scaled.recycle()
            raw.recycle()

            prefs.wallpaperPath = outFile.absolutePath
            prefs.themeId = ThemePresets.ID_CUSTOM_IMAGE
            themeStatusText.text = "Tema aktif: Custom Photo (Gallery)"
            Toast.makeText(this, "Foto wallpaper diterapkan!", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Toast.makeText(this, "Gagal memuat foto: ${e.message}", Toast.LENGTH_SHORT).show()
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
