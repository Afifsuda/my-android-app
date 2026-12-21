package com.afif.nativeide

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private var isDark = false
    private var activePath = "src/lib.rs"
    private var openTabs = mutableListOf("src/lib.rs")
    private var isExplorerOpen = false
    private var isSearchOpen = false
    private var searchMatches = mutableListOf<Int>()
    private var searchIndex = -1
    private var suppressWatcher = false

    private lateinit var rootFrame: FrameLayout
    private lateinit var startScreen: FrameLayout
    private lateinit var editorScreen: FrameLayout
    private lateinit var explorerDrawer: LinearLayout
    private lateinit var fileTreeContainer: LinearLayout
    private lateinit var tabBarContainer: LinearLayout
    private lateinit var searchCapsule: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var searchCountLabel: TextView
    private lateinit var lineNumbersView: TextView
    private lateinit var codeEditor: EditText
    private lateinit var menuButton: TextView
    private lateinit var projectLabel: TextView

    // Palette matching styles.css (Light & Dark)
    private fun bgBase() = if (isDark) Color.parseColor("#22272E") else Color.WHITE
    private fun bgCard() = if (isDark) Color.parseColor("#2D333B") else Color.WHITE
    private fun bgSubtle() = if (isDark) Color.parseColor("#22272E") else Color.parseColor("#F8FAFC")
    private fun borderColor() = if (isDark) Color.parseColor("#444C56") else Color.parseColor("#E2E8F0")
    private fun textPrimary() = if (isDark) Color.parseColor("#CDd9E5") else Color.parseColor("#1E293B")
    private fun textBody() = if (isDark) Color.parseColor("#ADBAC7") else Color.parseColor("#334155")
    private fun textMuted() = if (isDark) Color.parseColor("#768390") else Color.parseColor("#64748B")
    private fun accentBlue() = Color.parseColor("#2563EB")
    private fun accentBlueSoft() = if (isDark) Color.parseColor("#253652") else Color.parseColor("#EFF6FF")
    private fun accentBlueText() = if (isDark) Color.parseColor("#93C5FD") else Color.parseColor("#1D4ED8")

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v.toFloat(),
        resources.displayMetrics
    ).toInt()

    private fun roundedBox(fill: Int, stroke: Int, radiusDp: Int, strokeDp: Int = 1): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), stroke)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("ide_native_prefs", Context.MODE_PRIVATE)
        isDark = prefs.getBoolean("dark", false)

        // Init Rust Core Engine
        val rustBanner = NativeCore.nativeInit()

        rootFrame = FrameLayout(this)
        setContentView(rootFrame)

        buildStartScreen(rustBanner)
        buildEditorScreen()

        // Start Menu selalu tampil duluan (zero FOUC, zero WebView!)
        showStartScreen()
    }

    private fun buildStartScreen(rustBanner: String) {
        startScreen = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (isDark) intArrayOf(
                    Color.parseColor("#1C2128"),
                    Color.parseColor("#22272E"),
                    Color.parseColor("#182232")
                ) else intArrayOf(
                    Color.parseColor("#F8FAFC"),
                    Color.parseColor("#EFF6FF"),
                    Color.parseColor("#E0E7FF")
                )
            )
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(bgCard(), borderColor(), 16, 1)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            elevation = dp(4).toFloat()
        }

        val title = TextView(this).apply {
            text = "CloudIDE Native"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "UI Kotlin Native · Engine $rustBanner"
            textSize = 11.5f
            setTextColor(textMuted())
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(14))
        }

        val appNameInput = EditText(this).apply {
            hint = "Nama Aplikasi"
            setText("MyNativeProject")
            textSize = 13f
            setTextColor(textPrimary())
            setHintTextColor(textMuted())
            background = roundedBox(bgSubtle(), borderColor(), 10, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isSingleLine = true
        }

        val pkgInput = EditText(this).apply {
            hint = "com.example.myapp"
            setText("com.afif.mynative")
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(textPrimary())
            setHintTextColor(textMuted())
            background = roundedBox(bgSubtle(), borderColor(), 10, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isSingleLine = true
        }

        val errLabel = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#E11D48"))
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }

        val openBtn = TextView(this).apply {
            text = "Masuk ke Editor"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBox(accentBlue(), accentBlue(), 999, 0)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            setOnClickListener {
                val appName = appNameInput.text.toString().trim().ifEmpty { "MyNativeProject" }
                val pkg = pkgInput.text.toString().trim()
                // Validasi nama paket langsung di Rust!
                if (!NativeCore.nativeValidatePackage(pkg)) {
                    errLabel.text = "Nama paket tidak valid (contoh: com.example.myapp)"
                    errLabel.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                errLabel.visibility = View.GONE
                projectLabel.text = appName.uppercase()
                showEditorScreen()
            }
        }

        val filesCount = NativeCore.nativeGetFileList().lines().count { it.isNotBlank() }
        val infoPill = TextView(this).apply {
            text = "$filesCount file siap di Rust Virtual FS"
            textSize = 11f
            setTextColor(accentBlueText())
            gravity = Gravity.CENTER
            background = roundedBox(accentBlueSoft(), accentBlueSoft(), 999, 0)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }

        card.addView(title)
        card.addView(subtitle)
        card.addView(appNameInput, lpMatchWrap(0, 0, 0, 8))
        card.addView(pkgInput, lpMatchWrap(0, 0, 0, 4))
        card.addView(errLabel)
        card.addView(openBtn, lpMatchWrap(0, 12, 0, 10))
        card.addView(infoPill, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.CENTER_HORIZONTAL })

        startScreen.addView(card, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))

        rootFrame.addView(startScreen, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
    }

    private fun buildEditorScreen() {
        editorScreen = FrameLayout(this).apply {
            setBackgroundColor(bgBase())
        }

        // Scrollable code editor (Line Numbers Gutter + Monospace EditText)
        val vScroll = ScrollView(this).apply {
            isFillViewport = true
            setPadding(0, dp(64), 0, dp(76))
            clipToPadding = false
        }
        val hScroll = HorizontalScrollView(this).apply {
            isFillViewport = true
        }
        val editorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(bgBase())
        }

        lineNumbersView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 14f
            gravity = Gravity.END
            setTextColor(textMuted())
            setBackgroundColor(bgBase())
            setPadding(dp(12), dp(6), dp(10), dp(48))
            setLineSpacing(dp(4).toFloat(), 1f)
            text = "1"
        }

        val divider = View(this).apply {
            setBackgroundColor(borderColor())
        }

        codeEditor = EditText(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 14f
            setTextColor(textPrimary())
            setHintTextColor(textMuted())
            hint = "// Mulai menulis kode di sini..."
            background = null
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setHorizontallyScrolling(true)
            setPadding(dp(12), dp(6), dp(36), dp(48))
            setLineSpacing(dp(4).toFloat(), 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (suppressWatcher) return
                    updateLineNumbers()
                }
            })
        }

        editorRow.addView(lineNumbersView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        editorRow.addView(divider, LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT))
        editorRow.addView(codeEditor, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ).apply { weight = 1f })

        hScroll.addView(editorRow)
        vScroll.addView(hScroll)
        editorScreen.addView(vScroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        // Floating Header: circular '=' button + Pill Tab Bar
        val topHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), 0)
        }

        menuButton = TextView(this).apply {
            text = "="
            textSize = 18f
            typeface = Typeface.MONOSPACE
            setTextColor(textBody())
            gravity = Gravity.CENTER
            background = roundedBox(bgCard(), borderColor(), 999, 1)
            elevation = dp(4).toFloat()
            setOnClickListener { toggleExplorer() }
        }

        val tabPill = HorizontalScrollView(this).apply {
            background = roundedBox(bgCard(), borderColor(), 999, 1)
            elevation = dp(4).toFloat()
            isHorizontalScrollBarEnabled = false
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        tabBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabPill.addView(tabBarContainer)

        topHeader.addView(menuButton, LinearLayout.LayoutParams(dp(40), dp(40)))
        topHeader.addView(tabPill, LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f
        ).apply { marginStart = dp(8) })
        editorScreen.addView(topHeader, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        ))

        // Floating File Explorer Drawer
        explorerDrawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(bgCard(), borderColor(), 16, 1)
            elevation = dp(6).toFloat()
            visibility = View.GONE
        }
        val explorerHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(10), dp(10))
        }
        projectLabel = TextView(this).apply {
            text = "MYNATIVEPROJECT"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
        }
        val addFileBtn = TextView(this).apply {
            text = "+ File"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accentBlueText())
            background = roundedBox(accentBlueSoft(), accentBlueSoft(), 999, 0)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { createNewRustFile() }
        }
        explorerHead.addView(projectLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        explorerHead.addView(addFileBtn)

        val expDivider = View(this).apply { setBackgroundColor(borderColor()) }
        val expScroll = ScrollView(this)
        fileTreeContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        expScroll.addView(fileTreeContainer)

        explorerDrawer.addView(explorerHead)
        explorerDrawer.addView(expDivider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        explorerDrawer.addView(expScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        editorScreen.addView(explorerDrawer, FrameLayout.LayoutParams(
            dp(248),
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.START
        ).apply {
            topMargin = dp(62)
            bottomMargin = dp(74)
            leftMargin = dp(12)
        })

        // Floating Search Capsule
        searchCapsule = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBox(bgCard(), borderColor(), 999, 1)
            elevation = dp(6).toFloat()
            setPadding(dp(14), dp(6), dp(8), dp(6))
            visibility = View.GONE
        }
        searchInput = EditText(this).apply {
            hint = "Cari (Rust)..."
            textSize = 12.5f
            setTextColor(textPrimary())
            setHintTextColor(textMuted())
            background = null
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    runRustSearch()
                }
            })
        }
        searchCountLabel = TextView(this).apply {
            textSize = 11f
            setTextColor(textMuted())
            setPadding(dp(4), 0, dp(6), 0)
        }
        val prevBtn = toolbarChip("↑") { jumpSearch(-1) }
        val nextBtn = toolbarChip("↓") { jumpSearch(1) }
        val closeSearchBtn = toolbarChip("×") { toggleSearch(false) }

        searchCapsule.addView(searchInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchCapsule.addView(searchCountLabel)
        searchCapsule.addView(prevBtn)
        searchCapsule.addView(nextBtn)
        searchCapsule.addView(closeSearchBtn)

        editorScreen.addView(searchCapsule, FrameLayout.LayoutParams(
            dp(320),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(70) })

        // Floating Bottom Pill Toolbar
        val toolbarScroll = HorizontalScrollView(this).apply {
            background = roundedBox(bgCard(), borderColor(), 999, 1)
            elevation = dp(6).toFloat()
            isHorizontalScrollBarEnabled = false
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toolbar.addView(toolbarChip("Paste") { pasteFromClipboard() })
        toolbar.addView(toolbarChip("Undo") { applyUndo() })
        toolbar.addView(toolbarChip("Redo") { applyRedo() })
        toolbar.addView(toolbarChip("Find") { toggleSearch(!isSearchOpen) })
        toolbar.addView(toolbarChip("←") { moveCursor(-1) })
        toolbar.addView(toolbarChip("→") { moveCursor(1) })
        toolbar.addView(toolbarChip("Save") { saveCurrentFile() })
        toolbar.addView(toolbarChip(if (isDark) "☀" else "☾") { toggleTheme() })
        toolbar.addView(toolbarChip("Home") { showStartScreen() })
        toolbarScroll.addView(toolbar)

        editorScreen.addView(toolbarScroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(16) })

        rootFrame.addView(editorScreen, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
    }

    private fun toolbarChip(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textBody())
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnClickListener { onClick() }
        }
    }

    private fun lpMatchWrap(l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) }
    }

    private fun showStartScreen() {
        startScreen.visibility = View.VISIBLE
        editorScreen.visibility = View.GONE
    }

    private fun showEditorScreen() {
        startScreen.visibility = View.GONE
        editorScreen.visibility = View.VISIBLE
        openFile(activePath)
        renderFileTree()
        renderTabs()
    }

    private fun toggleExplorer() {
        isExplorerOpen = !isExplorerOpen
        explorerDrawer.visibility = if (isExplorerOpen) View.VISIBLE else View.GONE
        menuButton.text = if (isExplorerOpen) "×" else "="
        if (isExplorerOpen) renderFileTree()
    }

    private fun toggleSearch(show: Boolean) {
        isSearchOpen = show
        searchCapsule.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            searchInput.requestFocus()
            runRustSearch()
        }
    }

    private fun renderFileTree() {
        fileTreeContainer.removeAllViews()
        val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
        for (path in files) {
            val active = path == activePath
            val row = TextView(this).apply {
                text = path
                textSize = 12.5f
                setTextColor(if (active) accentBlueText() else textBody())
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                background = roundedBox(
                    if (active) accentBlueSoft() else Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    8,
                    0
                )
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener {
                    saveCurrentFile(silent = true)
                    openFile(path)
                }
            }
            fileTreeContainer.addView(row, lpMatchWrap(0, 0, 0, 2))
        }
    }

    private fun renderTabs() {
        tabBarContainer.removeAllViews()
        for (path in openTabs) {
            val active = path == activePath
            val shortName = path.substringAfterLast('/')
            val chip = TextView(this).apply {
                text = shortName
                textSize = 12f
                setTextColor(if (active) accentBlueText() else textMuted())
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                background = roundedBox(
                    if (active) accentBlueSoft() else Color.TRANSPARENT,
                    if (active) borderColor() else Color.TRANSPARENT,
                    999,
                    if (active) 1 else 0
                )
                setPadding(dp(12), dp(5), dp(12), dp(5))
                setOnClickListener {
                    saveCurrentFile(silent = true)
                    openFile(path)
                }
            }
            tabBarContainer.addView(chip)
        }
    }

    private fun openFile(path: String) {
        activePath = path
        if (!openTabs.contains(path)) openTabs.add(path)
        suppressWatcher = true
        codeEditor.setText(NativeCore.nativeReadFile(path))
        suppressWatcher = false
        updateLineNumbers()
        renderTabs()
        renderFileTree()
    }

    private fun saveCurrentFile(silent: Boolean = false) {
        NativeCore.nativeWriteFile(activePath, codeEditor.text.toString())
        if (!silent) Toast.makeText(this, "Tersimpan di Rust Core", Toast.LENGTH_SHORT).show()
    }

    private fun createNewRustFile() {
        val count = NativeCore.nativeGetFileList().lines().count { it.isNotBlank() } + 1
        val name = "file_$count.kt"
        if (NativeCore.nativeCreateFile(name)) {
            NativeCore.nativeWriteFile(name, "// File baru: $name\n")
            openFile(name)
        }
    }

    private fun updateLineNumbers() {
        val count = NativeCore.nativeCountLines(codeEditor.text.toString())
        val sb = StringBuilder()
        for (i in 1..count) {
            if (i > 1) sb.append('\n')
            sb.append(i)
        }
        lineNumbersView.text = sb.toString()
    }

    private fun runRustSearch() {
        val q = searchInput.text.toString()
        searchMatches.clear()
        searchIndex = -1
        if (q.isEmpty()) {
            searchCountLabel.text = ""
            return
        }
        val raw = NativeCore.nativeSearchAll(codeEditor.text.toString(), q)
        if (raw.isNotEmpty()) {
            raw.split(',').forEach { it.toIntOrNull()?.let { idx -> searchMatches.add(idx) } }
        }
        if (searchMatches.isEmpty()) {
            searchCountLabel.text = "0/0"
            return
        }
        searchIndex = 0
        searchCountLabel.text = "1/${searchMatches.size}"
    }

    private fun jumpSearch(delta: Int) {
        if (searchMatches.isEmpty()) return
        searchIndex = (searchIndex + delta + searchMatches.size) % searchMatches.size
        val start = searchMatches[searchIndex]
        val end = (start + searchInput.text.length).coerceAtMost(codeEditor.text.length)
        searchCountLabel.text = "${searchIndex + 1}/${searchMatches.size}"
        codeEditor.requestFocus()
        codeEditor.setSelection(start.coerceAtMost(codeEditor.text.length), end)
    }

    private fun applyUndo() {
        if (!NativeCore.nativeCanUndo(activePath)) return
        suppressWatcher = true
        codeEditor.setText(NativeCore.nativeUndo(activePath))
        suppressWatcher = false
        updateLineNumbers()
    }

    private fun applyRedo() {
        if (!NativeCore.nativeCanRedo(activePath)) return
        suppressWatcher = true
        codeEditor.setText(NativeCore.nativeRedo(activePath))
        suppressWatcher = false
        updateLineNumbers()
    }

    private fun moveCursor(delta: Int) {
        val len = codeEditor.text.length
        val next = (codeEditor.selectionStart + delta).coerceIn(0, len)
        codeEditor.requestFocus()
        codeEditor.setSelection(next, next)
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: return
        codeEditor.setText(text)
        codeEditor.setSelection(text.length)
        saveCurrentFile(silent = true)
    }

    private fun toggleTheme() {
        saveCurrentFile(silent = true)
        isDark = !isDark
        getSharedPreferences("ide_native_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("dark", isDark).apply()
        recreate()
    }
}
