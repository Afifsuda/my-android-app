package com.afif.nativeide

import android.Manifest
import android.app.Dialog
import android.location.LocationManager
import android.widget.Button
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MarkerOptions
import java.io.File
import android.app.Activity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.WindowInsetsController
import android.speech.tts.TextToSpeech
import android.provider.Settings
import android.os.BatteryManager
import android.net.NetworkCapabilities
import android.net.ConnectivityManager
import android.media.ToneGenerator
import android.media.AudioManager
import android.hardware.camera2.CameraManager
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.content.IntentFilter
import android.app.NotificationManager
import android.app.NotificationChannel
import android.webkit.WebChromeClient
import android.webkit.JavascriptInterface
import android.os.Vibrator
import android.os.VibrationEffect
import android.os.Build
import android.webkit.WebViewClient
import android.webkit.WebView
import android.provider.DocumentsContract
import android.os.Environment
import android.app.DownloadManager
import android.text.style.ForegroundColorSpan
import android.text.Spannable
import java.net.URLEncoder
import java.net.URL
import java.net.HttpURLConnection
import android.util.Base64
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.EditorInfo
import android.text.TextUtils
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import android.widget.ImageView
import android.graphics.PorterDuff
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale



// --- EditorScreenManager.kt (ekstensi MainActivity) ---


internal fun MainActivity.buildEditorScreen() {
    editorScreen = FrameLayout(this).apply {
        setBackgroundColor(bgBase())
        clipChildren = false
        clipToPadding = false
        visibility = View.GONE
    }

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
        typeface = monoFont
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
        typeface = monoFont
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
                if (dirtyPaths.add(activePath)) renderTabs()
                updateLineNumbers()
                scheduleSyntaxHighlight()
            }
        })
    }

    editorRow.addView(lineNumbersView, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    ))
    editorRow.addView(divider, LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT))
    hScroll.addView(codeEditor, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    ))
    editorRow.addView(hScroll, LinearLayout.LayoutParams(
        0,
        ViewGroup.LayoutParams.MATCH_PARENT,
        1f
    ))
    vScroll.addView(editorRow, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ))
    editorScreen.addView(vScroll, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    ))

    // Floating Header: circular '=' button + Pill Tab Bar
    val topHeader = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        elevation = dp(10).toFloat()
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(dp(12), dp(12), dp(12), dp(8))
    }
    menuButton = TextView(this).apply {
        text = "="
        textSize = 18f
        typeface = monoFont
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
    topHeader.addView(tabPill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
    editorScreen.addView(topHeader, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.TOP
    ))
    cfWorkerBar = buildCfWorkerBar()
    editorScreen.addView(cfWorkerBar, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.TOP or Gravity.CENTER_HORIZONTAL
    ).apply {
        topMargin = dp(56)
    })

    // Floating File Explorer Drawer (exact 1:1 match index.html #file-explorer)
    explorerDrawer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBox(bgCard(), borderColor(), 16, 1)
        elevation = dp(6).toFloat()
        visibility = View.GONE
    }
    val explorerHead = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }
    projectLabel = TextView(this).apply {
        text = activeProjectName.uppercase()
        textSize = 12f
        letterSpacing = 0.025f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textPrimary())
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }
    projectBadgeBtn = TextView(this).apply {
        text = activeBadge
        textSize = 9f
        setTypeface(null, Typeface.BOLD)
        setTextColor(if (isDark) Color.parseColor("#60A5FA") else Color.parseColor("#2563EB"))
        background = roundedBox(
            accentBlueSoft(),
            if (isDark) Color.parseColor("#4D3B82F6") else Color.parseColor("#DBEAFE"),
            999,
            1
        )
        setPadding(dp(6), dp(2), dp(6), dp(2))
        isSingleLine = true
        setOnClickListener { showStartMenuStep("home") }
    }
    val headLeft = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(projectLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        addView(projectBadgeBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    val headActions = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val headerIconTint = if (isDark) Color.parseColor("#768390") else Color.parseColor("#64748B")
    fun makeHeaderIconBtn(resId: Int, desc: String, onClick: () -> Unit): Pair<FrameLayout, ImageView> {
        val wrap = FrameLayout(this).apply {
            contentDescription = desc
            setOnClickListener { onClick() }
        }
        val iv = ImageView(this).apply {
            setImageResource(resId)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setColorFilter(headerIconTint, PorterDuff.Mode.SRC_IN)
        }
        wrap.addView(iv, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
        headActions.addView(wrap, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(2) })
        return Pair(wrap, iv)
    }
    val (_, themeIv) = makeHeaderIconBtn(
        if (isDark) R.drawable.ex_sun else R.drawable.ex_moon,
        "Toggle Dark Mode"
    ) { toggleTheme() }
    expThemeIconView = themeIv
    makeHeaderIconBtn(R.drawable.ex_gear, "Pengaturan GitHub") {
        openGhModal()
    }
    makeHeaderIconBtn(R.drawable.ex_file_plus, "File Baru di Root") {
        startCreateItem("", "file")
    }
    makeHeaderIconBtn(R.drawable.ex_folder_plus, "Folder Baru di Root") {
        startCreateItem("", "folder")
    }
    explorerHead.addView(headLeft, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
    explorerHead.addView(headActions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

    val expDivider = View(this).apply {
        setBackgroundColor(if (isDark) Color.parseColor("#373E47") else Color.parseColor("#F1F5F9"))
    }
    val expScroll = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
    }
    fileTreeContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
    }
    expScroll.addView(fileTreeContainer)

    explorerDrawer.addView(explorerHead)
    explorerDrawer.addView(expDivider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
    explorerDrawer.addView(expScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

    editorScreen.addView(explorerDrawer, FrameLayout.LayoutParams(
        dp(256),
        ViewGroup.LayoutParams.MATCH_PARENT,
        Gravity.START
    ).apply {
        topMargin = dp(64)
        bottomMargin = dp(80)
        leftMargin = dp(12)
    })

    // Floating Search Capsule (exact match index.html: w-[min(22rem,calc(100vw-1.5rem))], pl-3.5 pr-1.5 py-1, h-28dp buttons)
    val searchCapsuleWidth = (resources.configuration.screenWidthDp - 24).coerceAtMost(352).coerceAtLeast(240)
    searchCapsule = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedBox(bgCard(), borderColor(), 999, 1)
        elevation = dp(6).toFloat()
        setPadding(dp(14), dp(4), dp(6), dp(4))
        visibility = View.GONE
    }
    val leadSearchIcon = ImageView(this).apply {
        setImageResource(R.drawable.tb_search)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setColorFilter(Color.parseColor("#94A3B8"), PorterDuff.Mode.SRC_IN)
    }
    searchInput = EditText(this).apply {
        hint = "Cari..."
        textSize = 12f
        setTextColor(textPrimary())
        setHintTextColor(Color.parseColor("#94A3B8"))
        background = null
        isSingleLine = true
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), 0, dp(6), 0)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { runRustSearch() }
        })
    }
    searchCountLabel = TextView(this).apply {
        textSize = 11f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.parseColor("#94A3B8"))
        setPadding(0, 0, dp(4), 0)
    }
    val scIconColor = if (isDark) Color.parseColor("#909DAB") else Color.parseColor("#475569")
    val scCloseColor = if (isDark) Color.parseColor("#768390") else Color.parseColor("#64748B")

    searchCapsule.addView(leadSearchIcon, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(4) })
    searchCapsule.addView(searchInput, LinearLayout.LayoutParams(0, dp(28), 1f))
    searchCapsule.addView(searchCountLabel)
    searchCapsule.addView(searchCapIconBtn(R.drawable.sc_up, scIconColor) { jumpSearch(-1) })
    searchCapsule.addView(searchCapIconBtn(R.drawable.sc_down, scIconColor) { jumpSearch(1) })
    searchCapsule.addView(searchCapIconBtn(R.drawable.tb_close, scCloseColor) { toggleSearch(false) })

    editorScreen.addView(searchCapsule, FrameLayout.LayoutParams(
        dp(searchCapsuleWidth),
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
    ).apply { bottomMargin = dp(72) })

    // Floating Bottom Pill Toolbar (exact 9 icons from index.html, no extra text/buttons)
    val toolbarScroll = HorizontalScrollView(this).apply {
        background = roundedBox(bgCard(), borderColor(), 999, 1)
        elevation = dp(6).toFloat()
        isHorizontalScrollBarEnabled = false
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }
    val toolbar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val iconActive = textBody()
    val iconMuted = if (isDark) Color.parseColor("#636E7B") else Color.parseColor("#94A3B8")

    toolbar.addView(toolbarIconBtn(R.drawable.tb_paste, iconActive) { pasteFromClipboard() })
    val undoBtnPair = toolbarIconBtnRef(R.drawable.tb_undo, iconMuted) { applyUndo() }
    undoIconView = undoBtnPair.second
    toolbar.addView(undoBtnPair.first)
    val redoBtnPair = toolbarIconBtnRef(R.drawable.tb_redo, iconMuted) { applyRedo() }
    redoIconView = redoBtnPair.second
    toolbar.addView(redoBtnPair.first)
    val searchBtnPair = toolbarIconBtnRef(R.drawable.tb_search, iconActive) { toggleSearch(!isSearchOpen) }
    searchBtnWrap = searchBtnPair.first
    searchIconView = searchBtnPair.second
    toolbar.addView(searchBtnWrap)
    toolbar.addView(toolbarIconBtn(R.drawable.tb_left, iconActive) { moveCursor(-1) })
    toolbar.addView(toolbarIconBtn(R.drawable.tb_right, iconActive) { moveCursor(1) })
    toolbar.addView(toolbarIconBtn(R.drawable.tb_save, iconActive) { saveCurrentFile() })
    previewBtnWrap = toolbarIconBtn(R.drawable.tb_preview, Color.parseColor(if (isDark) "#34D399" else "#059669")) {
        if (activeTemplateId == "kotlin") openKotlinNativePreview() else openWebLivePreview()
    }.apply {
        visibility = if (activeTemplateId == "web" || activeTemplateId == "kotlin") View.VISIBLE else View.GONE
    }
    toolbar.addView(previewBtnWrap)
    toolbar.addView(toolbarIconBtn(R.drawable.tb_run, iconActive) {
        runGithubBuild()
    })
    val closeBtnView = toolbarIconBtn(R.drawable.tb_close, iconActive) { closeTab(activePath) }
    toolbar.addView(closeBtnView)
    val geminiBtnWrap = FrameLayout(this).apply {
        contentDescription = "Gemini Overlay"
        setOnClickListener { toggleGeminiOverlay() }
        addView(
            VectorIconView(this@buildEditorScreen, "sparkle", accentIndigoText()),
            FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
        )
        layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply {
            marginEnd = 0
        }
    }
    toolbar.addView(geminiBtnWrap)
    toolbarScroll.addView(toolbar)

    editorScreen.addView(toolbarScroll, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
    ).apply {
        bottomMargin = dp(16)
        leftMargin = dp(12)
        rightMargin = dp(12)
    })

    buildBuildPanelAndGhModal()
    buildWebPreviewModal()
    buildGeminiOverlay()

    rootFrame.addView(editorScreen, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    ))
}

internal fun MainActivity.searchCapIconBtn(resId: Int, tintColor: Int, onClick: () -> Unit): FrameLayout {
    val iv = ImageView(this).apply {
        setImageResource(resId)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
    }
    return FrameLayout(this).apply {
        setOnClickListener { onClick() }
        addView(iv, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
            marginEnd = dp(2)
        }
    }
}

internal fun MainActivity.toolbarIconBtn(resId: Int, tintColor: Int, onClick: () -> Unit): FrameLayout {
    return toolbarIconBtnRef(resId, tintColor, onClick).first
}

internal fun MainActivity.toolbarIconBtnRef(resId: Int, tintColor: Int, onClick: () -> Unit): Pair<FrameLayout, ImageView> {
    val iv = ImageView(this).apply {
        setImageResource(resId)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
    }
    val wrap = FrameLayout(this).apply {
        setOnClickListener { onClick() }
        addView(iv, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply {
            marginEnd = dp(2)
        }
    }
    return Pair(wrap, iv)
}

internal fun MainActivity.updateHistoryIcons() {
    if (!_isInit_undoIconView() || !_isInit_redoIconView()) return
    val activeColor = textBody()
    val mutedColor = if (isDark) Color.parseColor("#636E7B") else Color.parseColor("#94A3B8")
    val canUndo = NativeCore.nativeCanUndo(activePath)
    val canRedo = NativeCore.nativeCanRedo(activePath)
    undoIconView.setColorFilter(if (canUndo) activeColor else mutedColor, PorterDuff.Mode.SRC_IN)
    redoIconView.setColorFilter(if (canRedo) activeColor else mutedColor, PorterDuff.Mode.SRC_IN)
}

internal fun MainActivity.toolbarChip(label: String, onClick: () -> Unit): TextView {
    return TextView(this).apply {
        text = label
        textSize = 12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textBody())
        setPadding(dp(10), dp(7), dp(10), dp(7))
        setOnClickListener { onClick() }
    }
}

internal fun MainActivity.lpMatchWrap(l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams {
    return LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) }
}

internal fun MainActivity.toggleExplorer() {
    isExplorerOpen = !isExplorerOpen
    explorerDrawer.visibility = if (isExplorerOpen) View.VISIBLE else View.GONE
    if (isExplorerOpen) {
        menuButton.text = "×"
        menuButton.background = roundedBox(bgSoftHover(), borderColor(), 999, 1)
        menuButton.setTextColor(accentBlueText())
        renderFileTree()
    } else {
        menuButton.text = "="
        menuButton.background = roundedBox(bgCard(), borderColor(), 999, 1)
        menuButton.setTextColor(textBody())
    }
}

internal fun MainActivity.toggleSearch(show: Boolean) {
    isSearchOpen = show
    searchCapsule.visibility = if (show) View.VISIBLE else View.GONE
    if (_isInit_searchBtnWrap() && _isInit_searchIconView()) {
        if (show) {
            searchBtnWrap.background = roundedBox(accentBlueSoft(), Color.TRANSPARENT, 999, 0)
            searchIconView.setColorFilter(
                if (isDark) Color.parseColor("#60A5FA") else Color.parseColor("#2563EB"),
                PorterDuff.Mode.SRC_IN
            )
        } else {
            searchBtnWrap.background = null
            searchIconView.setColorFilter(textBody(), PorterDuff.Mode.SRC_IN)
        }
    }
    if (show) {
        searchInput.requestFocus()
        runRustSearch()
    }
}

internal fun MainActivity.closeTab(path: String) {
    if (openTabs.size <= 1) return
    val idx = openTabs.indexOf(path)
    if (idx == -1) return
    openTabs.removeAt(idx)
    dirtyPaths.remove(path)
    if (activePath == path) {
        val next = openTabs[(idx - 1).coerceAtLeast(0)]
        openFile(next)
    } else {
        renderTabs()
    }
}

internal fun MainActivity.renderTabs() {
    tabBarContainer.removeAllViews()
    for (path in openTabs) {
        val active = path == activePath
        val isDirty = dirtyPaths.contains(path)
        val shortName = (if (path == CF_WORKER_VIRTUAL_PATH) "worker.js [CF]" else path.substringAfterLast('/')) + if (isDirty) " *" else ""

        val tabPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBox(
                if (active) accentBlueSoft() else Color.TRANSPARENT,
                if (active) accentBlueBorder() else Color.TRANSPARENT,
                999,
                if (active) 1 else 0
            )
            setPadding(dp(11), dp(4), if (openTabs.size > 1) dp(6) else dp(11), dp(4))
        }

        val label = TextView(this).apply {
            text = shortName
            textSize = 12f
            setTextColor(if (active) accentBlueText() else textSub())
            setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            setOnClickListener {
                if (path != activePath) {
                    saveCurrentFile(silent = true)
                    openFile(path)
                }
            }
        }
        tabPill.addView(label)

        if (openTabs.size > 1) {
            val closeBtn = TextView(this).apply {
                text = "×"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(if (active) accentBlueText() else textMuted())
                setPadding(dp(6), 0, dp(2), 0)
                setOnClickListener { closeTab(path) }
            }
            tabPill.addView(closeBtn)
        }

        tabBarContainer.addView(tabPill, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(4) })
    }
}

internal fun MainActivity.openFile(path: String) {
    activePath = path
    if (!openTabs.contains(path)) openTabs.add(path)
    suppressWatcher = true
    codeEditor.setText(if (path == CF_WORKER_VIRTUAL_PATH) loadCfWorkerDraft() else NativeCore.nativeReadFile(path))
    suppressWatcher = false
    updateLineNumbers()
    renderTabs()
    renderFileTree()
    updateHistoryIcons()
    updateCfWorkerBarVisibility()
    scheduleSyntaxHighlight()
}

internal fun MainActivity.saveCurrentFile(silent: Boolean = false) {
    val text = codeEditor.text.toString()
    if (activePath == CF_WORKER_VIRTUAL_PATH) {
        saveCfWorkerDraft(text)
        dirtyPaths.remove(activePath)
        renderTabs()
        if (!silent) Toast.makeText(this, "Draft worker.js disimpan lokal", Toast.LENGTH_SHORT).show()
        return
    }
    NativeCore.nativeWriteFile(activePath, text)
    persistActiveFileToSavedProject(activePath, text)
    if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(activePath, text)
    dirtyPaths.remove(activePath)
    renderTabs()
    updateHistoryIcons()
    if (activeTemplateId == "web") {
        try { NativeCore.nativeTriggerReload() } catch (_: Throwable) {}
    }
    if (!silent) Toast.makeText(this, "Tersimpan di Rust Core", Toast.LENGTH_SHORT).show()
}

internal fun MainActivity.createNewRustFile() {
    val count = NativeCore.nativeGetFileList().lines().count { it.isNotBlank() } + 1
    val name = "file_$count.kt"
    if (NativeCore.nativeCreateFile(name)) {
        NativeCore.nativeWriteFile(name, "// File baru: $name\n")
        openFile(name)
    }
}

internal fun MainActivity.updateLineNumbers() {
    val count = NativeCore.nativeCountLines(codeEditor.text.toString())
    val sb = StringBuilder()
    for (i in 1..count) {
        if (i > 1) sb.append('\n')
        sb.append(i)
    }
    lineNumbersView.text = sb.toString()
}

internal fun MainActivity.runRustSearch() {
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

internal fun MainActivity.jumpSearch(delta: Int) {
    if (searchMatches.isEmpty()) return
    searchIndex = (searchIndex + delta + searchMatches.size) % searchMatches.size
    val start = searchMatches[searchIndex]
    val end = (start + searchInput.text.length).coerceAtMost(codeEditor.text.length)
    searchCountLabel.text = "${searchIndex + 1}/${searchMatches.size}"
    codeEditor.requestFocus()
    codeEditor.setSelection(start.coerceAtMost(codeEditor.text.length), end)
}

internal fun MainActivity.applyUndo() {
    if (!NativeCore.nativeCanUndo(activePath)) return
    suppressWatcher = true
    codeEditor.setText(NativeCore.nativeUndo(activePath))
    suppressWatcher = false
    updateLineNumbers()
    updateHistoryIcons()
}

internal fun MainActivity.applyRedo() {
    if (!NativeCore.nativeCanRedo(activePath)) return
    suppressWatcher = true
    codeEditor.setText(NativeCore.nativeRedo(activePath))
    suppressWatcher = false
    updateLineNumbers()
    updateHistoryIcons()
}

internal fun MainActivity.moveCursor(delta: Int) {
    val len = codeEditor.text.length
    val next = (codeEditor.selectionStart + delta).coerceIn(0, len)
    codeEditor.requestFocus()
    codeEditor.setSelection(next, next)
}

internal fun MainActivity.pasteFromClipboard() {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: return
    codeEditor.setText(text)
    codeEditor.setSelection(text.length)
    saveCurrentFile(silent = true)
}

// ==================== PENGATURAN GITHUB ACTIONS (1:1 index.html + github.js) ====================

internal fun MainActivity.scheduleSyntaxHighlight() {
    highlightRunnable?.let { uiHandler.removeCallbacks(it) }
    val r = Runnable { applySyntaxHighlight() }
    highlightRunnable = r
    uiHandler.postDelayed(r, 180L)
}

internal fun MainActivity.applySyntaxHighlight() {
    if (!_isInit_codeEditor()) return
    val editable = codeEditor.text ?: return

    val oldSpans = editable.getSpans(0, editable.length, ForegroundColorSpan::class.java)
    for (s in oldSpans) editable.removeSpan(s)

    val src = editable.toString()
    if (src.isEmpty()) return
    val ext = activePath.substringAfterLast('.', "").lowercase()
    val raw = try { NativeCore.nativeHighlight(src, ext) } catch (_: Throwable) { "" }
    if (raw.isEmpty()) return

    val kwColor = if (isDark) Color.parseColor("#F47067") else Color.parseColor("#CF222E")
    val strColor = if (isDark) Color.parseColor("#96D0FF") else Color.parseColor("#0A3069")
    val cmtColor = if (isDark) Color.parseColor("#768390") else Color.parseColor("#6E7781")
    val numColor = if (isDark) Color.parseColor("#6CB6FF") else Color.parseColor("#0550AE")
    val typeColor = if (isDark) Color.parseColor("#DCBDFB") else Color.parseColor("#8250DF")
    val maxLen = editable.length

    for (line in raw.lineSequence()) {
        if (line.isEmpty()) continue
        val c1 = line.indexOf(',')
        val c2 = if (c1 >= 0) line.indexOf(',', c1 + 1) else -1
        if (c1 <= 0 || c2 <= c1 + 1 || c2 + 1 >= line.length) continue
        val start = line.substring(0, c1).toIntOrNull() ?: continue
        val end = line.substring(c1 + 1, c2).toIntOrNull() ?: continue
        if (start < 0 || end <= start || end > maxLen) continue
        val color = when (line[c2 + 1]) {
            'k' -> kwColor
            's' -> strColor
            'c' -> cmtColor
            'n' -> numColor
            't' -> typeColor
            else -> continue
        }
        editable.setSpan(ForegroundColorSpan(color), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

internal fun MainActivity.resetProjectToTemplateDefault() {
    val defaults = starterFilesForTemplate(activeTemplateId, activeProjectName, activePackageName)
    NativeCore.nativeClearFiles()
    projectFolders.clear()
    expandedFolders.clear()
    var first = ""
    for ((path, content) in defaults) {
        if (first.isEmpty()) first = path
        NativeCore.nativeCreateFile(path)
        NativeCore.nativeWriteFile(path, content)
        persistActiveFileToSavedProject(path, content)
        val parts = path.split('/')
        if (parts.size > 1) {
            var acc = ""
            for (i in 0 until parts.size - 1) {
                acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                projectFolders.add(acc)
                expandedFolders.add(acc)
            }
        }
    }
    dirtyPaths.clear()
    openTabs.clear()
    if (first.isNotEmpty()) {
        openTabs.add(first)
        openFile(first)
    }
    if (activeTreeUriStr.isNotEmpty()) {
        syncAllFilesToSaf(activeTreeUriStr)
    }
    renderFileTree()
    renderTabs()
    Toast.makeText(this, "Projek direset ke template bawaan", Toast.LENGTH_SHORT).show()
}

// ==================== DOWNLOAD MANAGER, SAF SYNC & WEB LIVE PREVIEW ====================
