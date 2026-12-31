package com.afif.nativeide

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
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
import org.json.JSONObject
import java.net.URLEncoder
import java.net.URL
import java.net.HttpURLConnection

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
    val inRow: Boolean = false,
    val rowGroupId: Int = -1,
    val cardGroupId: Int = -1,
    val cardBgColor: Int? = null,
    val cardRadiusDp: Float = 16f,
    val cardElevationDp: Float = 0f,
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

private fun parseComposeNodes(source: String): Pair<List<ComposePreviewNode>, Int?> {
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

    val surfaceColorRe = Regex("Surface\\s*\\([^)]*color\\s*=\\s*Color\\((0x[0-9A-Fa-f]{6,8})\\)", RegexOption.DOT_MATCHES_ALL)
    val surfaceBg = surfaceColorRe.find(source)?.groupValues?.get(1)?.let { parseComposeColorToken(it) }
    val globalCenter = source.contains("Alignment.CenterHorizontally")

    val widgetRe = Regex("\\b(TopAppBar|CenterAlignedTopAppBar|FloatingActionButton|HorizontalDivider|Divider|Card|Row|Text|Button|OutlinedButton|TextButton|ElevatedButton|OutlinedTextField|TextField|Checkbox|Switch|Spacer)\\s*\\(")
    val textArgRe = Regex("\\btext\\s*=\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    val directTextRe = Regex("\\bText\\s*\\(\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    val titleTextRe = Regex("\\btitle\\s*=\\s*\\{\\s*Text\\s*\\(\\s*(?:text\\s*=\\s*)?\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    val placeholderRe = Regex("\\b(?:placeholder|label)\\s*=\\s*\\{\\s*Text\\s*\\(\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
    val fontSizeRe = Regex("\\bfontSize\\s*=\\s*(\\d+(?:\\.\\d+)?)\\.sp")
    val textColorRe = Regex("\\bcolor\\s*=\\s*(Color\\.[A-Za-z]+|Color\\((0x[0-9A-Fa-f]{6,8})\\))")
    val containerColorRe = Regex("\\bcontainerColor\\s*=\\s*(Color\\.[A-Za-z]+|Color\\((0x[0-9A-Fa-f]{6,8})\\))")
    val shapeRe = Regex("RoundedCornerShape\\s*\\(\\s*(\\d+(?:\\.\\d+)?)\\.dp")
    val elevRe = Regex("defaultElevation\\s*=\\s*(\\d+(?:\\.\\d+)?)\\.dp")
    val spacerRe = Regex("height\\s*\\(\\s*(\\d+)\\.dp\\s*\\)")
    val shadowRe = Regex("Shadow\\s*\\((.*?)\\)", RegexOption.DOT_MATCHES_ALL)

    // Track brace depth for nested Row and Card scopes
    var braceDepth = 0
    var activeRowId = -1
    var activeRowDepth = -1
    var nextRowId = 0

    var activeCardId = -1
    var activeCardDepth = -1
    var activeCardBg: Int? = null
    var activeCardRadius = 16f
    var activeCardElev = 0f
    var nextCardId = 0

    var i = 0
    while (i < lines.size && nodes.size < 120) {
        val line = lines[i]
        val trim = line.trimStart()
        if (trim.startsWith("import ") || trim.startsWith("//") || trim.startsWith("*")) {
            i++
            continue
        }

        val wm = widgetRe.find(line)
        if (wm != null) {
            val kind = wm.groupValues[1]
            if (kind == "Text" && (trim.startsWith("placeholder") || trim.startsWith("label") || trim.startsWith("title"))) {
                // Skip nested slot labels; handled by parent widget
                for (ch in line) {
                    if (ch == '{') braceDepth++
                    else if (ch == '}') {
                        braceDepth--
                        if (activeRowId >= 0 && braceDepth < activeRowDepth) { activeRowId = -1; activeRowDepth = -1 }
                        if (activeCardId >= 0 && braceDepth < activeCardDepth) { activeCardId = -1; activeCardDepth = -1 }
                    }
                }
                i++
                continue
            }

            // Handle Row / Card scope opening
            if (kind == "Row" || kind == "Card") {
                val sb = StringBuilder()
                var p = 0
                var startedP = false
                var endIdx = i
                val maxLook = (i + 14).coerceAtMost(lines.size - 1)
                for (j in i..maxLook) {
                    val lj = lines[j]
                    sb.append(lj).append('\n')
                    for (ch in lj) {
                        if (ch == '(') { p++; startedP = true }
                        else if (ch == ')') p--
                    }
                    endIdx = j
                    if (lj.contains("{") && (!startedP || p <= 0)) break
                }
                // Update brace depth for lines i..endIdx
                for (j in i..endIdx) {
                    for (ch in lines[j]) {
                        if (ch == '{') braceDepth++
                        else if (ch == '}') {
                            braceDepth--
                            if (activeRowId >= 0 && braceDepth < activeRowDepth) { activeRowId = -1; activeRowDepth = -1 }
                            if (activeCardId >= 0 && braceDepth < activeCardDepth) { activeCardId = -1; activeCardDepth = -1 }
                        }
                    }
                }
                val headBlock = sb.toString()
                if (kind == "Row") {
                    activeRowId = nextRowId++
                    activeRowDepth = braceDepth
                } else {
                    activeCardId = nextCardId++
                    activeCardDepth = braceDepth
                    activeCardBg = containerColorRe.find(headBlock)?.let {
                        val tok = if (it.groupValues[2].isNotEmpty()) it.groupValues[2] else it.groupValues[1]
                        parseComposeColorToken(tok)
                    }
                    activeCardRadius = shapeRe.find(headBlock)?.groupValues?.get(1)?.toFloatOrNull() ?: 16f
                    activeCardElev = elevRe.find(headBlock)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
                }
                i = endIdx + 1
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
                val isBlockWidget = kind.endsWith("Button") || kind == "TopAppBar" || kind == "CenterAlignedTopAppBar" || kind == "FloatingActionButton"
                if (!isBlockWidget && startedParen && paren <= 0) break
                if (isBlockWidget && startedBrace && brace <= 0) break
                if (!startedParen && j > i + 1) break
            }
            val block = sb.toString()

            // Advance brace depth safely across consumed lines
            for (j in i..endIdx) {
                for (ch in lines[j]) {
                    if (ch == '{') braceDepth++
                    else if (ch == '}') {
                        braceDepth--
                        if (activeRowId >= 0 && braceDepth < activeRowDepth) { activeRowId = -1; activeRowDepth = -1 }
                        if (activeCardId >= 0 && braceDepth < activeCardDepth) { activeCardId = -1; activeCardDepth = -1 }
                    }
                }
            }

            when (kind) {
                "Spacer" -> {
                    val h = spacerRe.find(block)?.groupValues?.get(1)?.toIntOrNull() ?: 8
                    nodes.add(
                        ComposePreviewNode(
                            kind = "Spacer",
                            spacerHeightDp = h,
                            inRow = activeRowId >= 0,
                            rowGroupId = activeRowId,
                            cardGroupId = activeCardId,
                            cardBgColor = activeCardBg,
                            cardRadiusDp = activeCardRadius,
                            cardElevationDp = activeCardElev,
                            lineNum = i + 1
                        )
                    )
                    i = endIdx + 1
                    continue
                }
                "HorizontalDivider", "Divider" -> {
                    val dCol = textColorRe.find(block)?.let {
                        val tok = if (it.groupValues[2].isNotEmpty()) it.groupValues[2] else it.groupValues[1]
                        parseComposeColorToken(tok)
                    }
                    nodes.add(
                        ComposePreviewNode(
                            kind = "Divider",
                            bgColor = dCol,
                            inRow = activeRowId >= 0,
                            rowGroupId = activeRowId,
                            cardGroupId = activeCardId,
                            cardBgColor = activeCardBg,
                            cardRadiusDp = activeCardRadius,
                            cardElevationDp = activeCardElev,
                            lineNum = i + 1
                        )
                    )
                    i = endIdx + 1
                    continue
                }
            }

            val rawLabel = when {
                kind == "TopAppBar" || kind == "CenterAlignedTopAppBar" ->
                    titleTextRe.find(block)?.groupValues?.get(1)
                        ?: textArgRe.find(block)?.groupValues?.get(1)
                        ?: directTextRe.find(block)?.groupValues?.get(1)
                        ?: "App Bar"
                kind == "FloatingActionButton" ->
                    textArgRe.find(block)?.groupValues?.get(1)
                        ?: directTextRe.find(block)?.groupValues?.get(1)
                        ?: "+"
                kind.endsWith("Button") ->
                    textArgRe.find(block)?.groupValues?.get(1)
                        ?: directTextRe.find(block)?.groupValues?.get(1)
                        ?: "Button"
                else ->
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
                    centerAlign = globalCenter || kind == "CenterAlignedTopAppBar",
                    inRow = activeRowId >= 0,
                    rowGroupId = activeRowId,
                    cardGroupId = activeCardId,
                    cardBgColor = activeCardBg,
                    cardRadiusDp = activeCardRadius,
                    cardElevationDp = activeCardElev,
                    lineNum = i + 1
                )
            )
            i = endIdx + 1
            continue
        }

        for (ch in line) {
            if (ch == '{') braceDepth++
            else if (ch == '}') {
                braceDepth--
                if (activeRowId >= 0 && braceDepth < activeRowDepth) { activeRowId = -1; activeRowDepth = -1 }
                if (activeCardId >= 0 && braceDepth < activeCardDepth) { activeCardId = -1; activeCardDepth = -1 }
            }
        }
        i++
    }
    return Pair(nodes, surfaceBg)
}

private fun MainActivity.tryBuildDexPreviewView(dexBytes: ByteArray, className: String): Pair<View?, String> {
    return try {
        val loader = InMemoryDexClassLoader(ByteBuffer.wrap(dexBytes), classLoader)
        val cls = loader.loadClass(className)
        val methodNames = listOf("build", "create", "render", "preview")
        val method = cls.methods.firstOrNull { m ->
            m.name in methodNames && m.parameterTypes.size == 1 && Context::class.java.isAssignableFrom(m.parameterTypes[0])
        } ?: return Pair(null, "Class $className ditemukan, tapi belum ada method build/create/render(context: Context): View")
        val isStatic = java.lang.reflect.Modifier.isStatic(method.modifiers)
        val instance = if (isStatic) {
            null
        } else {
            try {
                cls.getDeclaredField("INSTANCE").get(null)
            } catch (_: Exception) {
                try {
                    cls.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                } catch (_: Exception) {
                    null
                }
            }
        }
        val produced = method.invoke(instance, this)
        if (produced is View) {
            Pair(produced, "DEX aktif: $className.${method.name}() · ${dexBytes.size / 1024} KB")
        } else {
            Pair(null, "Method ${method.name}() tidak mengembalikan android.view.View")
        }
    } catch (t: Throwable) {
        val cause = t.cause ?: t
        val detail = "${cause.javaClass.simpleName}: ${cause.message ?: "unknown error"}\n\n${t.stackTraceToString()}"
        Pair(null, "Gagal load DEX: $detail")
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
            val ripple = if (isPrimary) Color.parseColor("#44FFFFFF") else if (isDark) Color.parseColor("#3334D399") else Color.parseColor("#2A047857")
            background = roundedRipple(
                if (isPrimary) Color.parseColor("#059669") else if (isDark) Color.parseColor("#1D332B") else Color.parseColor("#D1FAE5"),
                Color.TRANSPARENT,
                999,
                0,
                ripple
            )
            setPadding(dp(10), dp(5), dp(10), dp(5))
            attachPressFeedback(this, 0.94f, 0.85f)
            setOnClickListener { onClick() }
        }
    }

    var lastDexErrorLog = ""

    fun copyDexLog(textToCopy: String = lastDexErrorLog) {
        val payload = textToCopy.trim()
        if (payload.isEmpty()) {
            Toast.makeText(this@openKotlinNativePreview, "Belum ada log error untuk disalin", Toast.LENGTH_SHORT).show()
            return
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("DEX Preview Error", payload))
        Toast.makeText(this@openKotlinNativePreview, "Log error disalin ke clipboard!", Toast.LENGTH_SHORT).show()
    }

    val statusBanner = TextView(this).apply {
        textSize = 11f
        typeface = monoFont
        setTextColor(textSub())
        setBackgroundColor(bgSubtle())
        setPadding(dp(14), dp(6), dp(14), dp(6))
        isLongClickable = true
        setOnLongClickListener {
            copyDexLog(if (lastDexErrorLog.isNotBlank()) lastDexErrorLog else text.toString())
            true
        }
    }

    val copyErrorBtn = makeActionChip("Salin Error") {
        copyDexLog(if (lastDexErrorLog.isNotBlank()) lastDexErrorLog else statusBanner.text.toString())
    }.apply {
        setTextColor(Color.WHITE)
        background = roundedRipple(Color.parseColor("#DC2626"), Color.TRANSPARENT, 999, 0, Color.parseColor("#44FFFFFF"))
        visibility = View.GONE
    }

    val previewFrame = FrameLayout(this)
    val previewContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(16), dp(14), dp(16), dp(28))
        clipToPadding = false
        clipChildren = false
    }

    fun showDexErrorLog(summary: String, fullLog: String = summary) {
        lastDexErrorLog = fullLog
        val shortMsg = summary.lineSequence().firstOrNull()?.take(110).orEmpty()
        statusBanner.text = "✗ $shortMsg (tahan untuk salin)"
        copyErrorBtn.visibility = View.VISIBLE
        previewContainer.removeAllViews()
        previewContainer.setPadding(dp(14), dp(14), dp(14), dp(20))
        val errCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(
                if (isDark) Color.parseColor("#2B1418") else Color.parseColor("#FEF2F2"),
                Color.parseColor("#EF4444"),
                14,
                1
            )
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val errHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        errHead.addView(TextView(this).apply {
            text = "Log Error DEX Preview"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (isDark) Color.parseColor("#FCA5A5") else Color.parseColor("#B91C1C"))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val cardCopyBtn = Button(this).apply {
            text = "Salin Error"
            textSize = 11.5f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedRipple(Color.parseColor("#DC2626"), Color.TRANSPARENT, 999, 0, Color.parseColor("#44FFFFFF"))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            attachPressFeedback(this, 0.94f, 0.85f)
            setOnClickListener { copyDexLog(fullLog) }
        }
        errHead.addView(cardCopyBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        errCard.addView(errHead, lpMatchWrap(0, 0, 0, 8))
        errCard.addView(TextView(this).apply {
            text = fullLog
            textSize = 11f
            typeface = monoFont
            setTextIsSelectable(true)
            setTextColor(if (isDark) Color.parseColor("#FECACA") else Color.parseColor("#7F1D1D"))
            setLineSpacing(dp(2).toFloat(), 1f)
        }, lpMatchWrap(0, 0, 0, 0))
        previewContainer.addView(errCard, lpMatchWrap(0, 4, 0, 8))
    }

    fun buildLeafView(n: ComposePreviewNode): View {
        return when (n.kind) {
            "Spacer" -> Space(this).apply {
                layoutParams = if (n.inRow) {
                    LinearLayout.LayoutParams(dp(n.spacerHeightDp.coerceIn(4, 32)), ViewGroup.LayoutParams.WRAP_CONTENT)
                } else {
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(n.spacerHeightDp.coerceIn(2, 64)))
                }
            }
            "Divider" -> View(this).apply {
                setBackgroundColor(n.bgColor ?: Color.parseColor("#CBD5E1"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                    topMargin = dp(8)
                    bottomMargin = dp(8)
                }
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
                val isGhost = n.kind == "OutlinedButton" || n.kind == "TextButton"
                val btnBg = n.bgColor ?: if (isGhost) Color.TRANSPARENT else Color.parseColor("#059669")
                val stroke = if (n.kind == "OutlinedButton") Color.parseColor("#059669") else Color.TRANSPARENT
                val ripple = if (isGhost) Color.parseColor("#2A059669") else Color.parseColor("#44FFFFFF")
                background = roundedRipple(btnBg, stroke, n.cornerRadiusDp.toInt().coerceAtLeast(10), if (n.kind == "OutlinedButton") 1 else 0, ripple)
                setTextColor(n.textColor ?: if (isGhost) Color.parseColor("#059669") else Color.WHITE)
                if (n.textSizeSp != null) textSize = n.textSizeSp.coerceIn(11f, 24f)
                if (n.isBold) setTypeface(null, Typeface.BOLD)
                if (n.elevationDp > 0f) elevation = dp(n.elevationDp.toInt()).toFloat()
                attachPressFeedback(this, 0.96f, 0.88f)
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
    }

    fun appendNodeToContainer(target: LinearLayout, n: ComposePreviewNode, inRow: Boolean) {
        val v = buildLeafView(n)
        when {
            n.kind == "Spacer" || n.kind == "Divider" -> target.addView(v)
            inRow -> {
                val lp = if (n.kind == "Text" || n.kind == "Checkbox" || n.kind == "Switch") {
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = dp(8)
                    }
                } else {
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(6)
                    }
                }
                target.addView(v, lp)
            }
            n.kind == "Text" -> target.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            })
            else -> target.addView(v, lpMatchWrap(0, 2, 0, 2))
        }
    }

    fun renderComposePreview() {
        previewContainer.removeAllViews()
        // Remove any previously added floating FAB overlays
        for (idx in previewFrame.childCount - 1 downTo 1) {
            previewFrame.removeViewAt(idx)
        }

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

        val (nodes, surfaceBg) = parseComposeNodes(sourceText)
        val realCount = nodes.count { it.kind != "Spacer" }
        statusBanner.text = "Compose Preview (v14) · $realCount komponen di $shortName"
        previewFrame.setBackgroundColor(surfaceBg ?: bgBase())

        if (realCount == 0) {
            previewContainer.addView(TextView(this).apply {
                text = "Belum ada komponen Jetpack Compose yang terdeteksi di $shortName.\n\n" +
                    "Mendukung: TopAppBar, Row, Card, Surface, Text, Shadow, Divider, FAB, OutlinedTextField, Button, Checkbox, Switch & Spacer."
                textSize = 12.5f
                setTextColor(textMuted())
                setPadding(dp(6), dp(12), dp(6), dp(12))
            })
            return
        }

        val topBars = nodes.filter { it.kind == "TopAppBar" || it.kind == "CenterAlignedTopAppBar" }
        val fabs = nodes.filter { it.kind == "FloatingActionButton" }
        val bodyNodes = nodes.filter {
            it.kind != "TopAppBar" && it.kind != "CenterAlignedTopAppBar" && it.kind != "FloatingActionButton"
        }

        // Render TopAppBar at top of preview
        for (tb in topBars) {
            val bar = TextView(this).apply {
                text = tb.label.ifBlank { "App Bar" }
                textSize = (tb.textSizeSp ?: 16f).coerceIn(13f, 22f)
                setTypeface(null, Typeface.BOLD)
                gravity = if (tb.kind == "CenterAlignedTopAppBar") Gravity.CENTER else Gravity.CENTER_VERTICAL
                setTextColor(tb.textColor ?: Color.parseColor("#0F172A"))
                background = roundedBox(tb.bgColor ?: Color.WHITE, Color.parseColor("#E2E8F0"), 10, 1)
                elevation = dp(3).toFloat()
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            previewContainer.addView(bar, lpMatchWrap(0, 0, 0, 12))
        }

        // Render body nodes respecting Card & Row groups in original order
        val cardViews = mutableMapOf<Int, LinearLayout>()
        val rowViews = mutableMapOf<Int, LinearLayout>()

        for (n in bodyNodes) {
            val parentTarget: LinearLayout = if (n.cardGroupId >= 0) {
                cardViews.getOrPut(n.cardGroupId) {
                    val c = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = if (n.centerAlign) Gravity.CENTER_HORIZONTAL else Gravity.START
                        val cBg = n.cardBgColor ?: bgCard()
                        val elev = n.cardElevationDp
                        background = roundedBox(
                            cBg,
                            if (elev > 0f) Color.TRANSPARENT else borderColor(),
                            n.cardRadiusDp.toInt().coerceAtLeast(10),
                            if (elev > 0f) 0 else 1
                        )
                        if (elev > 0f) elevation = dp(elev.toInt()).toFloat()
                        setPadding(dp(20), dp(20), dp(20), dp(20))
                        clipToPadding = false
                        clipChildren = false
                    }
                    previewContainer.addView(c, lpMatchWrap(0, 4, 0, 10))
                    c
                }
            } else {
                previewContainer
            }

            if (n.inRow && n.rowGroupId >= 0) {
                val r = rowViews.getOrPut(n.rowGroupId) {
                    val rowLayout = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    parentTarget.addView(rowLayout, lpMatchWrap(0, 4, 0, 4))
                    rowLayout
                }
                appendNodeToContainer(r, n, inRow = true)
            } else {
                appendNodeToContainer(parentTarget, n, inRow = false)
            }
        }

        // Anchor FloatingActionButton at bottom-end of previewFrame
        fabs.firstOrNull()?.let { fab ->
            val fabBtn = TextView(this).apply {
                text = fab.label.ifBlank { "+" }
                textSize = 20f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(fab.textColor ?: Color.WHITE)
                background = roundedRipple(fab.bgColor ?: Color.parseColor("#059669"), Color.TRANSPARENT, 16, 0, Color.parseColor("#44FFFFFF"))
                elevation = dp(8).toFloat()
                attachPressFeedback(this, 0.92f, 0.88f)
                setOnClickListener {
                    Toast.makeText(this@openKotlinNativePreview, "FAB tap: ${fab.label} (L${fab.lineNum})", Toast.LENGTH_SHORT).show()
                }
            }
            previewFrame.addView(
                fabBtn,
                FrameLayout.LayoutParams(dp(52), dp(52), Gravity.BOTTOM or Gravity.END).apply {
                    rightMargin = dp(18)
                    bottomMargin = dp(18)
                }
            )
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
                if (view != null) {
                    lastDexErrorLog = ""
                    copyErrorBtn.visibility = View.GONE
                    statusBanner.text = info
                    previewContainer.removeAllViews()
                    previewContainer.setPadding(0, 0, 0, 0)
                    previewContainer.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    titleView.text = "DEX Preview · ${f.name}"
                } else {
                    showDexErrorLog(info, info)
                    Toast.makeText(this@openKotlinNativePreview, "Error dimuat — ketuk Salin Error", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    fun triggerAndLoadPreviewDex() {
        val cfg = loadGhConfig()
        if (cfg.token.isBlank()) {
            Toast.makeText(this@openKotlinNativePreview, "Isi PAT GitHub di pengaturan dulu", Toast.LENGTH_LONG).show()
            openGhModal()
            return
        }
        statusBanner.text = "⏳ Memicu build-preview-dex.yml di ${cfg.owner}/${cfg.repo}..."
        Thread {
            try {
                val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
                val prevRunId = try {
                    val prevRaw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/runs?branch=$brEnc&per_page=1&_t=${System.currentTimeMillis()}")
                    JSONObject(prevRaw).optJSONArray("workflow_runs")?.optJSONObject(0)?.optLong("id", -1L) ?: -1L
                } catch (_: Exception) { -1L }

                // GitHub Actions mewajibkan build-preview-dex.yml ada di branch default (main) agar bisa dipicu via workflow_dispatch
                val wfFile = "build-preview-dex.yml"
                val wfPath = ".github/workflows/$wfFile"
                if (cfg.branch != "main") {
                    var existsOnMain = false
                    try {
                        ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/contents/$wfPath?ref=main")
                        existsOnMain = true
                    } catch (chkErr: Exception) {
                        if (!chkErr.message.orEmpty().contains("404")) throw chkErr
                    }
                    if (!existsOnMain) {
                        val wfContent = try { NativeCore.nativeReadFile(wfPath) } catch (_: Exception) { "" }
                        if (wfContent.isNotBlank()) {
                            uiHandler.post { statusBanner.text = "⚙ Mendaftarkan $wfPath ke branch main..." }
                            val b64 = android.util.Base64.encodeToString(wfContent.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
                            val putBody = JSONObject()
                                .put("message", "chore: register $wfFile on main for workflow_dispatch")
                                .put("content", b64)
                                .put("branch", "main")
                                .toString()
                            ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/contents/$wfPath", "PUT", putBody)
                            Thread.sleep(2000L)
                        }
                    }
                }

                val dispatchBody = JSONObject().put("ref", cfg.branch).toString()
                ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/workflows/build-preview-dex.yml/dispatches", "POST", dispatchBody)
                uiHandler.post { statusBanner.text = "⏳ Workflow build-preview-dex.yml berjalan..." }

                var attempts = 0
                var success = false
                var failMsg = ""
                while (attempts < 60) {
                    attempts++
                    Thread.sleep(4000L)
                    val runsRaw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/runs?branch=$brEnc&per_page=3&_t=${System.currentTimeMillis()}")
                    val runs = JSONObject(runsRaw).optJSONArray("workflow_runs") ?: continue
                    val targetRun = (0 until runs.length()).asSequence()
                        .mapNotNull { runs.optJSONObject(it) }
                        .firstOrNull { it.optLong("id", -1L) != prevRunId && it.optString("path").contains("build-preview-dex") }
                        ?: continue
                    val status = targetRun.optString("status")
                    val conclusion = targetRun.optString("conclusion")
                    val runNum = targetRun.optInt("run_number", 0)
                    uiHandler.post { statusBanner.text = "⏳ Run #$runNum: $status ${if (conclusion.isNotEmpty()) "($conclusion)" else ""}" }
                    if (status == "completed") {
                        if (conclusion == "success") {
                            success = true
                        } else {
                            failMsg = "build-preview-dex gagal ($conclusion)"
                        }
                        break
                    }
                }
                if (!success) {
                    val msg = failMsg.ifBlank { "Timeout menunggu preview.dex" }
                    uiHandler.post {
                        showDexErrorLog(msg, msg)
                        Toast.makeText(this@openKotlinNativePreview, msg, Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }

                uiHandler.post { statusBanner.text = "⏳ Mengunduh preview.dex..." }
                val rel = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/releases/tags/preview-dex-latest?_t=${System.currentTimeMillis()}"))
                val assets = rel.optJSONArray("assets")
                var dexUrl = ""
                if (assets != null) {
                    for (k in 0 until assets.length()) {
                        val a = assets.optJSONObject(k) ?: continue
                        if (a.optString("name") == "preview.dex") {
                            dexUrl = a.optString("browser_download_url")
                            break
                        }
                    }
                }
                if (dexUrl.isBlank()) {
                    uiHandler.post { showDexErrorLog("Asset preview.dex tidak ditemukan di release preview-dex-latest") }
                    return@Thread
                }
                val conn = (URL(dexUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 25000
                    if (cfg.token.isNotBlank()) setRequestProperty("Authorization", "Bearer ${cfg.token}")
                }
                val dexBytes = conn.inputStream.use { it.readBytes() }
                conn.disconnect()
                val localDex = File(filesDir, "preview.dex")
                localDex.writeBytes(dexBytes)

                uiHandler.post {
                    val (view, info) = tryBuildDexPreviewView(dexBytes, "com.afif.nativeide.DynamicPreview")
                    statusBanner.text = info
                    if (view != null) {
                        lastDexErrorLog = ""
                        copyErrorBtn.visibility = View.GONE
                        previewContainer.removeAllViews()
                        previewContainer.setPadding(0, 0, 0, 0)
                        previewContainer.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                        titleView.text = "DEX Preview · live"
                        Toast.makeText(this@openKotlinNativePreview, "preview.dex dimuat (${dexBytes.size} bytes)!", Toast.LENGTH_SHORT).show()
                    } else {
                        showDexErrorLog(info, info)
                        Toast.makeText(this@openKotlinNativePreview, "preview.dex tersimpan (${dexBytes.size} bytes), ketuk Salin Error untuk detail.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Error Build DEX"
                val full = "${e.javaClass.simpleName}: $msg\n\n${e.stackTraceToString()}"
                uiHandler.post {
                    showDexErrorLog(msg, full)
                    Toast.makeText(this@openKotlinNativePreview, "Error Build DEX — ketuk Salin Error", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    var isFullscreen = false
    val dm = resources.displayMetrics

    fun loadCachedDexIfAvailable(silentWhenMissing: Boolean = false): Boolean {
        val localDex = File(filesDir, "preview.dex")
        if (!localDex.exists() || !localDex.canRead()) {
            if (!silentWhenMissing) {
                statusBanner.text = "Belum ada preview.dex lokal. Tekan Build DEX untuk compile dari GitHub Actions."
            }
            return false
        }
        val dexBytes = localDex.readBytes()
        val (view, info) = tryBuildDexPreviewView(dexBytes, "com.afif.nativeide.DynamicPreview")
        if (view != null) {
            lastDexErrorLog = ""
            copyErrorBtn.visibility = View.GONE
            statusBanner.text = info
            previewContainer.removeAllViews()
            previewContainer.setPadding(0, 0, 0, 0)
            for (idx in previewFrame.childCount - 1 downTo 1) {
                previewFrame.removeViewAt(idx)
            }
            previewContainer.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            titleView.text = "DEX Preview · live"
            return true
        } else {
            showDexErrorLog(info, info)
            if (!silentWhenMissing) {
                Toast.makeText(this@openKotlinNativePreview, "Error load DEX — ketuk Salin Error", Toast.LENGTH_LONG).show()
            }
        }
        return false
    }

    val buildDexChip = makeActionChip("Build DEX", isPrimary = true) { triggerAndLoadPreviewDex() }
    val dexChip = makeActionChip("Load .dex") { showLoadDexDialog() }
    val expandBtn = TextView(this).apply {
        text = "⤢"
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(textMuted())
        background = roundedRipple(Color.TRANSPARENT, Color.TRANSPARENT, 999, 0)
        attachPressFeedback(this, 0.9f, 0.75f)
        setOnClickListener {
            isFullscreen = !isFullscreen
            text = if (isFullscreen) "⤡" else "⤢"
            if (isFullscreen) {
                dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                root.background = roundedBox(bgBase(), Color.TRANSPARENT, 0, 0)
            } else {
                dialog.window?.setLayout((dm.widthPixels * 0.95f).toInt(), (dm.heightPixels * 0.88f).toInt())
                root.background = roundedBox(bgBase(), borderColor(), 16, 1)
            }
        }
    }
    val closeBtn = TextView(this).apply {
        text = "×"
        textSize = 20f
        gravity = Gravity.CENTER
        setTextColor(textMuted())
        background = roundedRipple(Color.TRANSPARENT, Color.TRANSPARENT, 999, 0)
        attachPressFeedback(this, 0.9f, 0.75f)
        setOnClickListener { dialog.dismiss() }
    }

    header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
    header.addView(copyErrorBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    header.addView(buildDexChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    header.addView(dexChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    header.addView(expandBtn, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(2) })
    header.addView(closeBtn, LinearLayout.LayoutParams(dp(28), dp(28)))

    val scroll = ScrollView(this).apply {
        isFillViewport = true
        addView(previewContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    previewFrame.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

    root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    root.addView(statusBanner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    root.addView(previewFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

    dialog.setContentView(root)
    dialog.window?.setLayout((dm.widthPixels * 0.95f).toInt(), (dm.heightPixels * 0.88f).toInt())
    dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    dialog.show()

    // Prioritaskan DEX Preview asli jika preview.dex sudah ada di cache lokal
    if (!loadCachedDexIfAvailable(silentWhenMissing = true)) {
        titleView.text = "DEX Preview"
        statusBanner.text = "Belum ada preview.dex lokal. Tekan Build DEX untuk compile DynamicPreview.kt."
        previewContainer.removeAllViews()
        previewContainer.setPadding(dp(20), dp(24), dp(20), dp(24))
        previewContainer.addView(TextView(this).apply {
            text = "Mode DEX Preview"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            gravity = Gravity.CENTER
        }, lpMatchWrap(0, 8, 0, 6))
        previewContainer.addView(TextView(this).apply {
            text = "Preview lokal regex dilewati agar UI yang tampil 100% bytecode Android asli dari DynamicPreview.kt.\n\nTekan 'Build DEX' untuk compile & unduh preview.dex otomatis dari GitHub Actions, atau 'Load .dex' untuk memuat file lokal."
            textSize = 12.5f
            setTextColor(textMuted())
            gravity = Gravity.CENTER
        }, lpMatchWrap(0, 0, 0, 14))
    }
}
