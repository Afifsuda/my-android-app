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
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dalvik.system.InMemoryDexClassLoader
import java.io.File
import java.nio.ByteBuffer

private data class ComposePreviewNode(
    val kind: String,
    val label: String = "",
    val hint: String = "",
    val textColor: Int? = null,
    val bgColor: Int? = null,
    val cornerRadiusDp: Float = 0f,
    val elevationDp: Float = 0f,
    val textSizeSp: Float? = null,
    val isBold: Boolean = false,
    val shadowRadius: Float = 0f,
    val shadowDx: Float = 0f,
    val shadowDy: Float = 0f,
    val shadowColor: Int = Color.TRANSPARENT,
    val spacerHeightDp: Int = 0,
    val centerAlign: Boolean = false,
    val lineNum: Int = 0
)

private fun parseComposeColorToken(token: String): Int? {
    val clean = token.trim()
    return when {
        clean.equals("Color.White", ignoreCase = true) -> Color.WHITE
        clean.equals("Color.Black", ignoreCase = true) -> Color.BLACK
        clean.equals("Color.Transparent", ignoreCase = true) -> Color.TRANSPARENT
        clean.equals("Color.Gray", ignoreCase = true) -> Color.GRAY
        clean.equals("Color.Red", ignoreCase = true) -> Color.parseColor("#EF4444")
        clean.equals("Color.Green", ignoreCase = true) -> Color.parseColor("#10B981")
        clean.equals("Color.Blue", ignoreCase = true) -> Color.parseColor("#2563EB")
        clean.startsWith("0x") || clean.startsWith("0X") -> {
            val hex = clean.substring(2)
            try { Color.parseColor("#$hex") } catch (_: Exception) { null }
        }
        clean.startsWith("#") -> try { Color.parseColor(clean) } catch (_: Exception) { null }
        else -> null
    }
}

private fun substituteComposeVars(text: String, vars: Map<String, String>): String {
    var out = text
    for ((k, v) in vars) {
        out = out.replace("\${$k}", v).replace("$$k", v)
    }
    return out
}

private fun parseComposeNodes(source: String): Triple<List<ComposePreviewNode>, Int?, Triple<Int?, Float, Float>> {
    val lines = source.lines()
    val nodes = mutableListOf<ComposePreviewNode>()
    val vars = mutableMapOf<String, String>()

    // 1. Collect remember { mutableStateOf("...") } defaults
    val stateRe = Regex("(?:var|val)\\s+([A-Za-z0-9_]+)\\s+by\\s+remember\\s*\\{\\s*mutableStateOf\\s*\\(\\s*\"([^\"]*)\"")
    for (m in stateRe.findAll(source)) {
        vars[m.groupValues[1]] = m.groupValues[2]
    }
    // 2. Collect simple call-site string args like Greeting("Android")
    val paramDefRe = Regex("fun\\s+([A-Za-z0-9_]+)\\s*\\(\\s*([A-Za-z0-9_]+)\\s*:\\s*String")
    for (defM in paramDefRe.findAll(source)) {
        val fn = defM.groupValues[1]
        val pName = defM.groupValues[2]
        val callRe = Regex("\\b$fn\\s*\\(\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
        val cm = callRe.find(source)
        if (cm != null && !vars.containsKey(pName)) vars[pName] = cm.groupValues[1]
    }

    // Extract optional Surface background color & Card style
    val surfaceColorRe = Regex("Surface\\s*\\([^)]*color\\s*=\\s*Color\\((0x[0-9A-Fa-f]{6,8})\\)", RegexOption.DOT_MATCHES_ALL)
    val surfaceBg = surfaceColorRe.find(source)?.groupValues?.get(1)?.let { parseComposeColorToken(it) }

    val cardBlockRe = Regex("Card\\s*\\((.*?)\\)\\s*\\{", RegexOption.DOT_MATCHES_ALL)
    val cardMatch = cardBlockRe.find(source)?.groupValues?.get(1).orEmpty()
    val cardBg = Regex("containerColor\\s*=\\s*(Color\\.[A-Za-z]+|Color\\((0x[0-9A-Fa-f]{6,8})\\))").find(cardMatch)?.let {
        val raw = if (it.groupValues[2].isNotEmpty()) it.groupValues[2] else it.groupValues[1]
        parseComposeColorToken(raw)
    }
    val cardRadius = Regex("RoundedCornerShape\\s*\\(\\s*(\\d+(?:\\.\\d+)?)\\.dp").find(cardMatch)?.groupValues?.get(1)?.toFloatOrNull() ?: 16f
    val cardElev = Regex("defaultElevation\\s*=\\s*(\\d+(?:\\.\\d+)?)\\.dp").find(cardMatch)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f

    val globalCenter = source.contains("Alignment.CenterHorizontally")

    val widgetRe = Regex("\\b(Text|Button|OutlinedButton|TextButton|ElevatedButton|OutlinedTextField|TextField|Checkbox|Switch|Spacer)\\s*\\(")
    val textArgRe = Regex("\\btext\\s*=\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    val directTextRe = Regex("\\bText\\s*\\(\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    val placeholderRe = Regex("\\b(?:placeholder|label)\\s*=\\s*\\{\\s*Text\\s*\\(\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    val fontSizeRe = Regex("\\bfontSize\\s*=\\s*(\\d+(?:\\.\\d+)?)\\.sp")
    val textColorRe = Regex("\\bcolor\\s*=\\s*(Color\\.[A-Za-z]+|Color\\((0x[0-9A-Fa-f]{6,8})\\))")
    val containerColorRe = Regex("\\bcontainerColor\\s*=\\s*(Color\\.[A-Za-z]+|Color\\((0x[0-9A-Fa-f]{6,8})\\))")
    val shapeRe = Regex("RoundedCornerShape\\s*\\(\\s*(\\d+(?:\\.\\d+)?)\\.dp")
    val elevRe = Regex("defaultElevation\\s*=\\s*(\\d+(?:\\.\\d+)?)\\.dp")
    val spacerRe = Regex("height\\s*\\(\\s*(\\d+)\\.dp\\s*\\)")
    val shadowRe = Regex("Shadow\\s*\\((.*?)\\)", RegexOption.DOT_MATCHES_ALL)

    var i = 0
    while (i < lines.size && nodes.size < 100) {
        val line = lines[i]
        val trim = line.trimStart()
        if (trim.startsWith("import ") || trim.startsWith("//") || trim.startsWith("*")) {
            i++
            continue
        }
        val wm = widgetRe.find(line)
        if (wm != null) {
            val kind = wm.groupValues[1]
            // Avoid matching placeholder = { Text("...") } as a standalone Text below
            if (kind == "Text" && (trim.startsWith("placeholder") || trim.startsWith("label"))) {
                i++
                continue
            }
            val sb = StringBuilder()
            var paren = 0
            var brace = 0
            var startedParen = false
            var startedBrace = false
            var endIdx = i
            val maxLook = (i + 26).coerceAtMost(lines.size - 1)
            for (j in i..maxLook) {
                val lj = lines[j]
                sb.append(lj).append('\n')
                for (ch in lj) {
                    when (ch) {
                        '(' -> { paren++; startedParen = true }
                        ')' -> paren--
                        '{' -> { brace++; startedBrace = true }
                        '}' -> brace--
                    }
                }
                endIdx = j
                val isBtn = kind.endsWith("Button")
                if (!isBtn && startedParen && paren <= 0) break
                if (isBtn && startedBrace && brace <= 0) break
                if (!startedParen && j > i + 1) break
            }
            val block = sb.toString()

            if (kind == "Spacer") {
                val h = spacerRe.find(block)?.groupValues?.get(1)?.toIntOrNull() ?: 8
                nodes.add(ComposePreviewNode(kind = "Spacer", spacerHeightDp = h, lineNum = i + 1))
                i = endIdx + 1
                continue
            }

            val rawLabel = if (kind.endsWith("Button")) {
                textArgRe.find(block)?.groupValues?.get(1)
                    ?: directTextRe.find(block)?.groupValues?.get(1)
                    ?: "Button"
            } else {
                textArgRe.find(block)?.groupValues?.get(1)
                    ?: directTextRe.find(block)?.groupValues?.get(1)
                    ?: ""
            }
            val label = substituteComposeVars(rawLabel.replace("\\n", "\n"), vars)
            val hint = substituteComposeVars(placeholderRe.find(block)?.groupValues?.get(1) ?: "", vars)
            val fSize = fontSizeRe.find(block)?.groupValues?.get(1)?.toFloatOrNull()
            val tColor = textColorRe.find(block)?.let {
                val tok = if (it.groupValues[2].isNotEmpty()) it.groupValues[2] else it.groupValues[1]
                parseComposeColorToken(tok)
            }
            val bgColor = containerColorRe.find(block)?.let {
                val tok = if (it.groupValues[2].isNotEmpty()) it.groupValues[2] else it.groupValues[1]
                parseComposeColorToken(tok)
            }
            val radius = shapeRe.find(block)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
            val elev = elevRe.find(block)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
            val bold = block.contains("FontWeight.Bold") || block.contains("FontWeight.SemiBold")

            var shR = 0f
            var shDx = 0f
            var shDy = 0f
            var shCol = Color.TRANSPARENT
            val shBlock = shadowRe.find(block)?.groupValues?.get(1)
            if (shBlock != null) {
                shR = Regex("blurRadius\\s*=\\s*(\\d+(?:\\.\\d+)?)f?").find(shBlock)?.groupValues?.get(1)?.toFloatOrNull() ?: 4f
                val off = Regex("Offset\\s*\\(\\s*(-?\\d+(?:\\.\\d+)?)f?\\s*,\\s*(-?\\d+(?:\\.\\d+)?)f?\\s*\\)").find(shBlock)
                shDx = off?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
                shDy = off?.groupValues?.get(2)?.toFloatOrNull() ?: 2f
                val colTok = Regex("color\\s*=\\s*(Color\\.[A-Za-z]+|Color\\((0x[0-9A-Fa-f]{6,8})\\))").find(shBlock)
                if (colTok != null) {
                    val tok = if (colTok.groupValues[2].isNotEmpty()) colTok.groupValues[2] else colTok.groupValues[1]
                    shCol = parseComposeColorToken(tok) ?: Color.parseColor("#33000000")
                } else {
                    shCol = Color.parseColor("#33000000")
                }
            }

            if (kind == "Text" && label.isBlank()) {
                i = endIdx + 1
                continue
            }

            nodes.add(
                ComposePreviewNode(
                    kind = kind,
                    label = label,
                    hint = hint,
                    textColor = tColor,
                    bgColor = bgColor,
                    cornerRadiusDp = radius,
                    elevationDp = elev,
                    textSizeSp = fSize,
                    isBold = bold,
                    shadowRadius = shR,
                    shadowDx = shDx,
                    shadowDy = shDy,
                    shadowColor = shCol,
                    centerAlign = globalCenter,
                    lineNum = i + 1
                )
            )
            i = endIdx + 1
            continue
        }
        i++
    }
    return Triple(nodes, surfaceBg, Triple(cardBg, cardRadius, cardElev))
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
        text = "Compose Preview"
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
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(18), dp(20), dp(18), dp(24))
        clipToPadding = false
        clipChildren = false
    }

    fun renderComposePreview() {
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
        titleView.text = "Compose Preview · $shortName"

        val (nodes, surfaceBg, cardStyle) = parseComposeNodes(sourceText)
        val (cardBg, cardRadius, cardElev) = cardStyle
        val realCount = nodes.count { it.kind != "Spacer" }
        statusBanner.text = "Jetpack Compose Preview · $realCount komponen di $shortName"

        if (surfaceBg != null) {
            previewContainer.setBackgroundColor(surfaceBg)
        } else {
            previewContainer.setBackgroundColor(bgBase())
        }

        if (realCount == 0) {
            previewContainer.addView(TextView(this).apply {
                text = "Belum ada komponen Jetpack Compose yang terdeteksi di $shortName.\n\n" +
                    "Mendukung: Surface, Card, Text, Shadow, OutlinedTextField, TextField, Button, Checkbox, Switch, Spacer & remember mutableStateOf."
                textSize = 12.5f
                setTextColor(textMuted())
                setPadding(dp(6), dp(12), dp(6), dp(12))
            })
            return
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (nodes.any { it.centerAlign }) Gravity.CENTER_HORIZONTAL else Gravity.START
            val cBg = cardBg ?: bgCard()
            background = roundedBox(cBg, if (cardElev > 0f) Color.TRANSPARENT else borderColor(), cardRadius.toInt().coerceAtLeast(12), if (cardElev > 0f) 0 else 1)
            if (cardElev > 0f) elevation = dp(cardElev.toInt()).toFloat()
            setPadding(dp(20), dp(22), dp(20), dp(22))
            clipToPadding = false
            clipChildren = false
        }

        for (n in nodes) {
            val view: View = when (n.kind) {
                "Spacer" -> Space(this).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(n.spacerHeightDp.coerceIn(2, 64)))
                }
                "OutlinedTextField", "TextField" -> EditText(this).apply {
                    hint = n.hint.ifBlank { "Ketik di sini..." }
                    textSize = (n.textSizeSp ?: 14f).coerceIn(10f, 22f)
                    setTextColor(n.textColor ?: Color.parseColor("#0F172A"))
                    setHintTextColor(Color.parseColor("#94A3B8"))
                    background = roundedBox(Color.parseColor("#F8FAFC"), Color.parseColor("#CBD5E1"), n.cornerRadiusDp.toInt().coerceAtLeast(10), 1)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                }
                "Button", "OutlinedButton", "TextButton", "ElevatedButton" -> Button(this).apply {
                    text = n.label.ifBlank { "Button" }
                    isAllCaps = false
                    val btnBg = n.bgColor ?: if (n.kind == "OutlinedButton" || n.kind == "TextButton") Color.TRANSPARENT else Color.parseColor("#059669")
                    val stroke = if (n.kind == "OutlinedButton") Color.parseColor("#059669") else Color.TRANSPARENT
                    background = roundedBox(btnBg, stroke, n.cornerRadiusDp.toInt().coerceAtLeast(10), if (n.kind == "OutlinedButton") 1 else 0)
                    setTextColor(n.textColor ?: if (n.kind == "OutlinedButton" || n.kind == "TextButton") Color.parseColor("#059669") else Color.WHITE)
                    if (n.textSizeSp != null) textSize = n.textSizeSp.coerceIn(11f, 24f)
                    if (n.isBold) setTypeface(null, Typeface.BOLD)
                    if (n.elevationDp > 0f) elevation = dp(n.elevationDp.toInt()).toFloat()
                    setOnClickListener {
                        Toast.makeText(this@openKotlinNativePreview, "Preview tap: ${n.label} (L${n.lineNum})", Toast.LENGTH_SHORT).show()
                    }
                }
                "Checkbox" -> CheckBox(this).apply {
                    text = n.label.ifBlank { "Checkbox" }
                    setTextColor(n.textColor ?: Color.parseColor("#0F172A"))
                }
                "Switch" -> Switch(this).apply {
                    text = n.label.ifBlank { "Switch" }
                    setTextColor(n.textColor ?: Color.parseColor("#0F172A"))
                }
                else -> TextView(this).apply {
                    text = n.label
                    textSize = (n.textSizeSp ?: 14f).coerceIn(10f, 32f)
                    setTextColor(n.textColor ?: Color.parseColor("#0F172A"))
                    if (n.isBold) setTypeface(null, Typeface.BOLD)
                    if (n.centerAlign) gravity = Gravity.CENTER
                    if (n.shadowRadius > 0f) setShadowLayer(n.shadowRadius, n.shadowDx, n.shadowDy, n.shadowColor)
                }
            }
            if (n.kind == "Spacer") {
                card.addView(view)
            } else if (n.kind == "Text") {
                card.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            } else {
                card.addView(view, lpMatchWrap(0, 2, 0, 2))
            }
        }
        previewContainer.addView(card, lpMatchWrap(0, 4, 0, 8))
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

    val reloadChip = makeActionChip("Reload") { renderComposePreview() }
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

    renderComposePreview()
}
