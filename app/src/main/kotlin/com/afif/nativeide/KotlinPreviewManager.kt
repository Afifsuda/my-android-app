package com.afif.nativeide

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dalvik.system.InMemoryDexClassLoader
import java.io.File
import java.nio.ByteBuffer

private data class KtPreviewWidget(
    val kind: String,
    val label: String,
    val hint: String = "",
    val textColor: Int? = null,
    val bgColor: Int? = null,
    val textSizeSp: Float? = null,
    val isBold: Boolean = false,
    val lineNum: Int = 0
)

private fun parseSafeColor(hex: String): Int? {
    return try {
        Color.parseColor(hex.trim())
    } catch (_: Exception) {
        null
    }
}

private fun parseKotlinUiWidgets(source: String): List<KtPreviewWidget> {
    val lines = source.lines()
    val results = mutableListOf<KtPreviewWidget>()
    val widgetRe = Regex("\\b(TextView|EditText|Button|CheckBox|Switch)\\s*\\(")
    val textRe = Regex("\\btext\\s*=\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    val hintRe = Regex("\\bhint\\s*=\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    val sizeRe = Regex("\\btextSize\\s*=\\s*(\\d+(?:\\.\\d+)?)f")
    val textColorRe = Regex("setTextColor\\s*\\(\\s*Color\\.parseColor\\(\"([^\"]+)\"\\)")
    val bgColorRe = Regex("setBackgroundColor\\s*\\(\\s*Color\\.parseColor\\(\"([^\"]+)\"\\)")
    val roundedColorRe = Regex("roundedBox\\s*\\(\\s*Color\\.parseColor\\(\"([^\"]+)\"\\)")
    val funRe = Regex("\\bfun\\s+(?:[A-Za-z0-9_]+\\.)?([A-Za-z0-9_]+)\\s*\\(")

    var i = 0
    while (i < lines.size && results.size < 80) {
        val line = lines[i]
        val wm = widgetRe.find(line)
        if (wm != null) {
            val kind = wm.groupValues[1]
            val sb = StringBuilder()
            var depth = 0
            var startedBlock = false
            var endIdx = i
            val maxLook = (i + 24).coerceAtMost(lines.size - 1)
            for (j in i..maxLook) {
                val lj = lines[j]
                sb.append(lj).append('\n')
                for (ch in lj) {
                    if (ch == '{') {
                        depth++
                        startedBlock = true
                    } else if (ch == '}') {
                        depth--
                    }
                }
                endIdx = j
                if (startedBlock && depth <= 0) break
                if (!startedBlock && j > i + 1) break
            }
            val block = sb.toString()
            val lbl = textRe.find(block)?.groupValues?.get(1)?.replace("\\n", "\n") ?: ""
            val hnt = hintRe.find(block)?.groupValues?.get(1) ?: ""
            val sz = sizeRe.find(block)?.groupValues?.get(1)?.toFloatOrNull()
            val tc = textColorRe.find(block)?.groupValues?.get(1)?.let { parseSafeColor(it) }
            val bc = bgColorRe.find(block)?.groupValues?.get(1)?.let { parseSafeColor(it) }
                ?: roundedColorRe.find(block)?.groupValues?.get(1)?.let { parseSafeColor(it) }
            val bold = block.contains("Typeface.BOLD")
            if (lbl.isNotBlank() || hnt.isNotBlank() || kind == "EditText" || kind == "Button") {
                results.add(
                    KtPreviewWidget(
                        kind = kind,
                        label = lbl,
                        hint = hnt,
                        textColor = tc,
                        bgColor = bc,
                        textSizeSp = sz,
                        isBold = bold,
                        lineNum = i + 1
                    )
                )
            }
            i = endIdx + 1
            continue
        }
        val fm = funRe.find(line)
        if (fm != null && (line.trimStart().startsWith("fun ") || line.trimStart().startsWith("internal fun ") || line.trimStart().startsWith("private fun "))) {
            val fnName = fm.groupValues[1]
            if (results.lastOrNull()?.kind != "SECTION") {
                results.add(KtPreviewWidget(kind = "SECTION", label = "fun $fnName()", lineNum = i + 1))
            }
        }
        i++
    }
    return results
}

private fun MainActivity.tryBuildDexPreviewView(dexBytes: ByteArray, className: String): Pair<View?, String> {
    return try {
        val loader = InMemoryDexClassLoader(ByteBuffer.wrap(dexBytes), classLoader)
        val cls = loader.loadClass(className)
        val instance = try { cls.getDeclaredConstructor().newInstance() } catch (_: Exception) { null }
        val method = cls.methods.firstOrNull { m ->
            m.name == "build" && m.parameterTypes.size == 1 && Context::class.java.isAssignableFrom(m.parameterTypes[0])
        } ?: return Pair(null, "Class $className ditemukan, tapi belum ada method build(context: Context): View")
        val produced = method.invoke(instance, this)
        if (produced is View) {
            Pair(produced, "DEX aktif: $className (${dexBytes.size} bytes)")
        } else {
            Pair(null, "Method build() tidak mengembalikan android.view.View")
        }
    } catch (t: Throwable) {
        Pair(null, "Gagal load DEX: ${t.javaClass.simpleName}: ${t.message}")
    }
}

internal fun MainActivity.openKotlinNativePreview() {
    saveCurrentFile(silent = true)

    val dialog = Dialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBox(bgBase(), borderColor(), 16, 1)
    }

    val header = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(10), dp(10), dp(10))
        setBackgroundColor(if (isDark) Color.parseColor("#22272E") else Color.parseColor("#ECFDF5"))
    }
    val titleView = TextView(this).apply {
        text = "Kotlin Preview"
        textSize = 13f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    fun makeActionChip(label: String, isPrimary: Boolean = false, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (isPrimary) Color.WHITE else if (isDark) Color.parseColor("#34D399") else Color.parseColor("#047857"))
            background = roundedBox(
                if (isPrimary) Color.parseColor("#059669") else if (isDark) Color.parseColor("#1D332B") else Color.parseColor("#D1FAE5"),
                Color.TRANSPARENT,
                999,
                0
            )
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener { onClick() }
        }
    }

    val statusBanner = TextView(this).apply {
        textSize = 11f
        typeface = monoFont
        setTextColor(textSub())
        setBackgroundColor(bgSubtle())
        setPadding(dp(14), dp(6), dp(14), dp(6))
    }

    val previewContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(18))
    }

    fun renderStaticKotlinPreview() {
        previewContainer.removeAllViews()
        val sourceFile = when {
            activePath.endsWith(".kt") && _isInit_codeEditor() -> activePath
            else -> NativeCore.nativeGetFileList().lines().firstOrNull { it.endsWith(".kt") } ?: activePath
        }
        val sourceText = if (sourceFile == activePath && _isInit_codeEditor()) {
            codeEditor.text.toString()
        } else {
            try { NativeCore.nativeReadFile(sourceFile) } catch (_: Exception) { "" }
        }
        val shortName = sourceFile.substringAfterLast('/').ifBlank { "MainActivity.kt" }
        titleView.text = "Kotlin Preview · $shortName"

        val widgets = parseKotlinUiWidgets(sourceText)
        val realCount = widgets.count { it.kind != "SECTION" }
        statusBanner.text = "Native UI Preview (tanpa build) · $realCount widget di $shortName"

        if (realCount == 0) {
            previewContainer.addView(TextView(this).apply {
                text = "Belum ada widget TextView / Button / EditText yang terdeteksi di $shortName.\n\n" +
                    "Buka file Kotlin yang membangun UI (mis. MainActivity.kt), atau ketuk \"Load .dex\" untuk menjalankan bytecode native hasil compile."
                textSize = 12.5f
                setTextColor(textMuted())
                setPadding(dp(6), dp(12), dp(6), dp(12))
            })
            return
        }

        for (w in widgets) {
            when (w.kind) {
                "SECTION" -> {
                    previewContainer.addView(TextView(this).apply {
                        text = "${w.label}  (L${w.lineNum})"
                        textSize = 10.5f
                        typeface = monoFont
                        setTextColor(if (isDark) Color.parseColor("#34D399") else Color.parseColor("#047857"))
                        setPadding(dp(4), dp(12), dp(4), dp(4))
                    })
                }
                "Button" -> {
                    val b = Button(this).apply {
                        text = w.label.ifBlank { "Button" }
                        isAllCaps = false
                        if (w.textColor != null) setTextColor(w.textColor)
                        if (w.bgColor != null) background = roundedBox(w.bgColor, Color.TRANSPARENT, 10, 0)
                        if (w.textSizeSp != null) textSize = w.textSizeSp.coerceIn(10f, 26f)
                        setOnClickListener {
                            Toast.makeText(this@openKotlinNativePreview, "Preview tap: ${w.label.ifBlank { "Button" }} (L${w.lineNum})", Toast.LENGTH_SHORT).show()
                        }
                    }
                    previewContainer.addView(b, lpMatchWrap(0, 4, 0, 6))
                }
                "EditText" -> {
                    val et = EditText(this).apply {
                        hint = w.hint.ifBlank { w.label.ifBlank { "Input teks (L${w.lineNum})" } }
                        textSize = (w.textSizeSp ?: 13f).coerceIn(10f, 24f)
                        setTextColor(w.textColor ?: textPrimary())
                        setHintTextColor(textMuted())
                        background = roundedBox(w.bgColor ?: bgCard(), borderColor(), 8, 1)
                        setPadding(dp(10), dp(8), dp(10), dp(8))
                    }
                    previewContainer.addView(et, lpMatchWrap(0, 4, 0, 6))
                }
                else -> {
                    val tv = TextView(this).apply {
                        text = w.label.ifBlank { w.hint.ifBlank { "${w.kind} (L${w.lineNum})" } }
                        textSize = (w.textSizeSp ?: 13f).coerceIn(10f, 28f)
                        setTextColor(w.textColor ?: textPrimary())
                        if (w.isBold) setTypeface(null, Typeface.BOLD)
                        if (w.bgColor != null) {
                            background = roundedBox(w.bgColor, Color.TRANSPARENT, 8, 0)
                            setPadding(dp(10), dp(6), dp(10), dp(6))
                        } else {
                            setPadding(dp(4), dp(3), dp(4), dp(3))
                        }
                    }
                    previewContainer.addView(tv, lpMatchWrap(0, 2, 0, 4))
                }
            }
        }
    }

    fun showLoadDexDialog() {
        val defaultDex = File(filesDir, "preview.dex").absolutePath
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(4))
        }
        val pathEt = EditText(this).apply {
            hint = "Path file preview.dex"
            setText(defaultDex)
            textSize = 12f
            typeface = monoFont
            isSingleLine = true
        }
        val clsEt = EditText(this).apply {
            hint = "Nama class lengkap"
            setText("com.afif.nativeide.DynamicPreview")
            textSize = 12f
            typeface = monoFont
            isSingleLine = true
        }
        wrap.addView(TextView(this).apply {
            text = "Muat bytecode native .dex langsung di memori (InMemoryDexClassLoader). Class harus punya method build(context: Context): View."
            textSize = 11f
            setTextColor(textMuted())
        }, lpMatchWrap(0, 0, 0, 8))
        wrap.addView(pathEt, lpMatchWrap(0, 0, 0, 6))
        wrap.addView(clsEt, lpMatchWrap(0, 0, 0, 4))

        AlertDialog.Builder(this)
            .setTitle("Load Preview .dex")
            .setView(wrap)
            .setPositiveButton("Muat") { _, _ ->
                val f = File(pathEt.text.toString().trim())
                if (!f.exists() || !f.canRead()) {
                    Toast.makeText(this@openKotlinNativePreview, "File tidak ditemukan: ${f.absolutePath}", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val (view, info) = tryBuildDexPreviewView(f.readBytes(), clsEt.text.toString().trim())
                statusBanner.text = info
                if (view != null) {
                    previewContainer.removeAllViews()
                    previewContainer.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    titleView.text = "DEX Preview · ${f.name}"
                } else {
                    Toast.makeText(this@openKotlinNativePreview, info, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    val reloadChip = makeActionChip("Reload") { renderStaticKotlinPreview() }
    val dexChip = makeActionChip("Load .dex", isPrimary = true) { showLoadDexDialog() }
    val closeBtn = TextView(this).apply {
        text = "×"
        textSize = 20f
        gravity = Gravity.CENTER
        setTextColor(textMuted())
        setOnClickListener { dialog.dismiss() }
    }

    header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
    header.addView(reloadChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(5) })
    header.addView(dexChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    header.addView(closeBtn, LinearLayout.LayoutParams(dp(28), dp(28)))

    val scroll = ScrollView(this).apply {
        isFillViewport = true
        addView(previewContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    root.addView(statusBanner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

    dialog.setContentView(root)
    val dm = resources.displayMetrics
    dialog.window?.setLayout((dm.widthPixels * 0.94f).toInt(), (dm.heightPixels * 0.86f).toInt())
    dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    dialog.show()

    renderStaticKotlinPreview()
}
