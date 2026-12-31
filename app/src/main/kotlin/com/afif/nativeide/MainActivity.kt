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

data class TemplateDef(
    val id: String,
    val title: String,
    val badge: String,
    val branch: String,
    val defaultAppName: String,
    val defaultPkg: String,
    val defaultLoc: String,
    val accentHex: String
)

class MainActivity : Activity(), LifecycleOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    override fun getLifecycle(): Lifecycle = lifecycleRegistry

    private val PREFS_NAME = "ide_native_prefs"
    private val KEY_DARK = "dark"
    private val KEY_GH_CONFIG = "ide_github_config_v1"
    private val KEY_GH_SYNC_CACHE = "ide_github_sync_cache_v1"
    private val REQ_PICK_FOLDER = 1042
    private val KEY_PROJECTS = "ide_projects_v1"
    private val KEY_MCP_CONFIG = "ide_mcp_config_v1"
    private val KEY_MCP_DEVICE_ID = "ide_mcp_device_id_v1"
    @Volatile private var mcpPollingActive = false
    @Volatile private var mcpAppInForeground = true
    @Volatile private var mcpLastActivityAt = 0L
    @Volatile private var mcpStatusText = "Nonaktif"
    @Volatile private var mcpOnlineText = "-"
    @Volatile private var mcpLastSyncSeq = 0L
    @Volatile private var mcpLastError = ""
    private val mcpWebConsoleLogs = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val mcpShaderLogs = java.util.Collections.synchronizedList(mutableListOf<String>())
    private data class McpSnapshotFile(val path: String, val content: String, val existed: Boolean)
    private data class McpUndoSnapshot(val id: String, val label: String, val timestamp: String, val files: List<McpSnapshotFile>)
    private val mcpUndoSnapshots = mutableListOf<McpUndoSnapshot>()
    private var mcpSnapshotSeq = 0L
    private val mcpMaxSnapshots = 10
    private lateinit var mcpUrlInput: EditText
    private lateinit var mcpTokenInput: EditText
    private lateinit var mcpDeviceNameInput: EditText
    private lateinit var mcpProjectIdInput: EditText
    private lateinit var mcpDeviceIdLabel: TextView
    private lateinit var mcpOnlineLabel: TextView
    private lateinit var mcpToggleBtn: TextView
    private lateinit var mcpStatusLabel: TextView
    private var mcpPollThread: Thread? = null

    private val templates = listOf(
        TemplateDef("kotlin", "Umum", "Kotlin", "main", "MyAndroidApp", "com.example.app", "projects/umum", "#2563EB"),
        TemplateDef("flutter", "Flutter", "Flutter", "flutter", "MyFlutterApp", "com.example.my_flutter_app", "projects/flutter", "#0EA5E9"),
        TemplateDef("rust", "Rust", "Rust", "rust", "MyRustApp", "com.example.rustapp", "projects/rust", "#F97316"),
        TemplateDef("web", "Web", "Web", "web", "MyWebApp", "com.example.webapp", "projects/web", "#10B981")
    )

    private var isDark = false
    private var pendingTemplate: TemplateDef = templates[0]
    private var activeProjectId = ""
    private var activeTemplateId = "kotlinrustide"
    private var activeBadge = "NativeIDE"
    private var activeProjectName = "MyNativeProject"
    private var activePackageName = "com.example.app"
    private var activeBranch = "nativeide"
    private var lastBuildErrorText = ""
    private lateinit var ghModalOverlay: FrameLayout
    private lateinit var ghOwnerInput: EditText
    private lateinit var ghRepoInput: EditText
    private lateinit var ghBranchInput: EditText
    private lateinit var ghTokenInput: EditText
    private lateinit var buildPanel: LinearLayout
    private lateinit var buildStatusDot: View
    private lateinit var buildTitleText: TextView
    private lateinit var buildLogText: TextView
    private lateinit var buildReleasesBtn: TextView
    private lateinit var buildCopyErrorBtn: TextView
    private lateinit var buildDownloadApkBtn: TextView
    private var lastReleaseApkUrl = ""
    private var lastReleaseApkName = "app-release.apk"
    private var activeTreeUriStr = ""
    @Volatile private var isSyncingFromSaf = false
    private var uiFont: Typeface = Typeface.SANS_SERIF
    private var monoFont: Typeface = Typeface.MONOSPACE
    private lateinit var previewBtnWrap: FrameLayout
    private lateinit var webPreviewModal: FrameLayout
    private lateinit var webPreviewView: WebView
    private lateinit var webPreviewBackBtn: FrameLayout
    private lateinit var webPreviewReloadBtn: FrameLayout
    private var pendingWebPermRequest: android.webkit.PermissionRequest? = null
    private var pendingWebFileCallback: android.webkit.ValueCallback<Array<Uri>>? = null
    private val REQ_WEB_FILE_CHOOSER = 4105
    private val REQ_WEB_GEO_PERM = 4106
    private var pendingGeoOrigin: String? = null
    private var pendingGeoCallback: android.webkit.GeolocationPermissions.Callback? = null
    private var logToWebConsole: ((String, String, String) -> Unit)? = null
    private lateinit var webPreviewDragBtn: FrameLayout
    private lateinit var geminiOverlay: FrameLayout
    private lateinit var geminiCard: LinearLayout
    private lateinit var geminiWebView: WebView
    private lateinit var geminiUrlInput: EditText
    private var geminiLoadedOnce = false
    private val geminiDefaultUrl = "https://gemini.google.com"
    private val webPreviewAutoHideRunnable = Runnable {
        if (::webPreviewBackBtn.isInitialized && webPreviewBackBtn.visibility == View.VISIBLE) {
            webPreviewBackBtn.animate().alpha(0f).setDuration(220L).withEndAction {
                webPreviewBackBtn.visibility = View.GONE
            }.start()
        }
    }
    private var pollRunnable: Runnable? = null
    private var highlightRunnable: Runnable? = null
    private val dirtyPaths = mutableSetOf<String>()
    private val projectFolders = mutableSetOf<String>()
    private val expandedFolders = mutableSetOf<String>()
    private var creatingItemParent: String? = null
    private var creatingItemType: String = "file"
    private var renamingPath: String? = null
    private var renamingType: String = "file"
    private var activeInlineInput: EditText? = null
    private var isRenderingTree = false
    private lateinit var expThemeIconView: ImageView
    private lateinit var projectBadgeBtn: TextView
    private var activePath = "src/lib.rs"
    private var openTabs = mutableListOf("src/lib.rs")
    private var currentStartStep = "home"
    private var isExplorerOpen = false
    private var isSearchOpen = false
    private var searchMatches = mutableListOf<Int>()
    private var searchIndex = -1
    private var suppressWatcher = false

    private val uiHandler = Handler(Looper.getMainLooper())

    private lateinit var rootFrame: FrameLayout
    private lateinit var startScreen: FrameLayout
    private lateinit var stepHomeView: LinearLayout
    private lateinit var stepOpenView: LinearLayout
    private lateinit var stepTemplatesView: LinearLayout
    private lateinit var stepConfigView: LinearLayout

    private lateinit var homeProjectCount: TextView
    private lateinit var openProjectList: LinearLayout
    private lateinit var cfgTitle: TextView
    private lateinit var cfgAppNameInput: EditText
    private lateinit var cfgPkgInput: EditText
    private lateinit var cfgLocInput: EditText
    private lateinit var cfgBranchInput: EditText
    private lateinit var cfgErrorText: TextView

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
    private lateinit var undoIconView: ImageView
    private lateinit var redoIconView: ImageView
    private lateinit var searchBtnWrap: FrameLayout
    private lateinit var searchIconView: ImageView

    // Exact palette matching styles.css (Light & Dark)
    private fun bgBase() = if (isDark) Color.parseColor("#22272E") else Color.WHITE
    private fun bgCard() = if (isDark) Color.parseColor("#2D333B") else Color.WHITE
    private fun bgSubtle() = if (isDark) Color.parseColor("#22272E") else Color.parseColor("#F8FAFC")
    private fun bgSoftHover() = if (isDark) Color.parseColor("#373E47") else Color.parseColor("#E2E8F0")
    private fun borderColor() = if (isDark) Color.parseColor("#444C56") else Color.parseColor("#E2E8F0")
    private fun textPrimary() = if (isDark) Color.parseColor("#CDD9E5") else Color.parseColor("#1E293B")
    private fun textBody() = if (isDark) Color.parseColor("#ADBAC7") else Color.parseColor("#334155")
    private fun textMuted() = if (isDark) Color.parseColor("#768390") else Color.parseColor("#64748B")
    private fun textSub() = if (isDark) Color.parseColor("#909DAB") else Color.parseColor("#64748B")
    private fun accentBlue() = Color.parseColor("#2563EB")
    private fun accentBlueSoft() = if (isDark) Color.parseColor("#253652") else Color.parseColor("#EFF6FF")
    private fun accentBlueBorder() = if (isDark) Color.parseColor("#3B82F6") else Color.parseColor("#BFDBFE")
    private fun accentBlueText() = if (isDark) Color.parseColor("#93C5FD") else Color.parseColor("#1D4ED8")
    private fun accentIndigoSoft() = if (isDark) Color.parseColor("#272B47") else Color.parseColor("#EEF2FF")
    private fun accentIndigoBorder() = if (isDark) Color.parseColor("#6366F1") else Color.parseColor("#A5B4FC")
    private fun accentIndigoText() = if (isDark) Color.parseColor("#A5B4FC") else Color.parseColor("#4338CA")
    private fun dangerText() = if (isDark) Color.parseColor("#FB7185") else Color.parseColor("#E11D48")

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


    override fun onStart() {
        super.onStart()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    }

    override fun onResume() {
        super.onResume()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        mcpAppInForeground = true
        mcpLastActivityAt = System.currentTimeMillis()
        if (this::editorScreen.isInitialized && editorScreen.visibility == View.VISIBLE && activeTreeUriStr.isNotEmpty()) {
            syncFromSafAsync(showToast = false)
        }
    }

    override fun onPause() {
        try {
            if (::editorScreen.isInitialized && editorScreen.visibility == View.VISIBLE && activeProjectId.isNotEmpty()) {
                saveCurrentFile(silent = true)
                persistAllFilesToSavedProject()
            }
        } catch (_: Exception) {}
        try { android.webkit.CookieManager.getInstance().flush() } catch (_: Exception) {}
        mcpAppInForeground = false
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        super.onPause()
    }

    override fun onStop() {
        try { android.webkit.CookieManager.getInstance().flush() } catch (_: Exception) {}
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onStop()
    }

    override fun onDestroy() {
        stopMcpPolling()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        isDark = prefs.getBoolean(KEY_DARK, false)

        try { uiFont = Typeface.createFromAsset(assets, "fonts/Inter.ttf") } catch (_: Exception) { uiFont = Typeface.SANS_SERIF }
        try { monoFont = Typeface.createFromAsset(assets, "fonts/JetBrainsMono.ttf") } catch (_: Exception) { monoFont = Typeface.MONOSPACE }

        // Init Rust Core Engine
        NativeCore.nativeInit()

        rootFrame = FrameLayout(this)
        setContentView(rootFrame)

        buildStartMenu()
        buildEditorScreen()

        // Jika sudah ada projek tersimpan, langsung buka daftar projek terbaru
        val initialStep = if (loadProjects().length() > 0) "open" else "home"
        showStartMenuStep(initialStep)
    }

    @Suppress("DEPRECATION")


    internal fun handleSafFolderResult(resultCode: Int, data: Intent?, targetWebView: WebView?) {
        val wv = targetWebView ?: return
        if (resultCode != Activity.RESULT_OK || data?.data == null) {
            wv.post { wv.evaluateJavascript("if (window.onSafFolderPicked) window.onSafFolderPicked(null);", null) }
            return
        }
        val uri = data.data ?: return
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Exception) {}
        getSharedPreferences("web_bridge_prefs", Context.MODE_PRIVATE)
            .edit().putString("saf_tree_uri", uri.toString()).apply()
        val label = (uri.lastPathSegment ?: uri.toString()).replace("primary:", "/storage/emulated/0/")
        val payload = JSONObject().put("picked", true).put("uri", uri.toString()).put("name", label).toString()
        wv.post { wv.evaluateJavascript("if (window.onSafFolderPicked) window.onSafFolderPicked($payload);", null) }
    }

    internal fun handleFilePickerResult(resultCode: Int, data: Intent?, targetWebView: WebView?) {
        val wv = targetWebView ?: return
        if (resultCode != Activity.RESULT_OK || data?.data == null) {
            wv.post { wv.evaluateJavascript("if (window.onFilePicked) window.onFilePicked(null);", null) }
            return
        }
        val uri = data.data ?: return
        try {
            var displayName = uri.lastPathSegment ?: "file"
            var fileSize = -1L
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val nameIdx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (c.moveToFirst()) {
                    if (nameIdx >= 0) displayName = c.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) fileSize = c.getLong(sizeIdx)
                }
            }
            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
            val payload = JSONObject()
                .put("name", displayName)
                .put("mime", mime)
                .put("size", fileSize)
                .put("uri", uri.toString())
            if (fileSize in 0..524288) {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) {
                    if (mime.startsWith("text/") || mime.contains("json") || mime.contains("xml") || mime.contains("javascript")) {
                        payload.put("text", String(bytes, Charsets.UTF_8))
                    } else {
                        payload.put("base64", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                    }
                }
            }
            val jsArg = payload.toString()
            wv.post { wv.evaluateJavascript("if (window.onFilePicked) window.onFilePicked($jsArg);", null) }
        } catch (e: Exception) {
            val err = JSONObject().put("ok", false).put("error", e.message ?: "ERROR").toString()
            wv.post { wv.evaluateJavascript("if (window.onFilePicked) window.onFilePicked($err);", null) }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 4102) {
            val req = pendingWebPermRequest
            pendingWebPermRequest = null
            if (req != null) {
                val allowed = mutableListOf<String>()
                for (res in req.resources) {
                    if (res == android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE &&
                        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    ) allowed.add(res)
                    else if (res == android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE &&
                        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    ) allowed.add(res)
                }
                if (allowed.isNotEmpty()) req.grant(allowed.toTypedArray()) else req.deny()
            }
        } else if (requestCode == REQ_WEB_GEO_PERM) {
            val cb = pendingGeoCallback
            val orig = pendingGeoOrigin
            pendingGeoCallback = null
            pendingGeoOrigin = null
            if (cb != null && orig != null) {
                val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
                cb.invoke(orig, granted, false)
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 4103) {
            handleFilePickerResult(resultCode, data, if (this::webPreviewView.isInitialized) webPreviewView else null)
            return
        }
        if (requestCode == 4104) {
            handleSafFolderResult(resultCode, data, if (this::webPreviewView.isInitialized) webPreviewView else null)
            return
        }
        if (requestCode == REQ_WEB_FILE_CHOOSER) {
            val cb = pendingWebFileCallback
            pendingWebFileCallback = null
            if (cb != null) {
                val results: Array<Uri>? = if (resultCode == RESULT_OK && data != null) {
                    val clip = data.clipData
                    if (clip != null && clip.itemCount > 0) {
                        Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
                    } else if (data.data != null) {
                        arrayOf(data.data!!)
                    } else {
                        android.webkit.WebChromeClient.FileChooserParams.parseResult(resultCode, data)
                    }
                } else null
                cb.onReceiveValue(results)
            }
            return
        }
        if (requestCode == REQ_PICK_FOLDER && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val docPath = uri.lastPathSegment ?: uri.toString()
            val clean = docPath.replace("primary:", "/storage/emulated/0/")
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {}
            activeTreeUriStr = uri.toString()
            cfgLocInput.setText(clean)
            Toast.makeText(this, "Folder dipilih & disinkronkan: $clean", Toast.LENGTH_SHORT).show()
        }
    }

    // ==================== PERSISTENCE (SharedPreferences JSON) ====================

    private fun loadProjects(): JSONArray {
        return ProjectStorage.load(this, PREFS_NAME, KEY_PROJECTS)
    }

    private fun saveProjects(arr: JSONArray) {
        ProjectStorage.save(this, arr)
    }

    private fun formatShortDate(ts: Long): String {
        return try {
            SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(ts))
        } catch (_: Exception) {
            ""
        }
    }

    // ==================== 4-STEP START MENU (#project-picker) ====================

    private fun buildStartMenu() {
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
        }

        // Scroll container dengan clipChildren/clipToPadding false agar shadow card tidak terpotong
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipChildren = false
            clipToPadding = false
        }
        val centerWrap = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(bgCard(), borderColor(), 16, 1)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            elevation = dp(8).toFloat()
            clipChildren = false
            clipToPadding = false
        }

        // Subtle theme toggle corner button inside Start Menu
        val themeBtn = TextView(this).apply {
            text = if (isDark) "☀" else "☾"
            textSize = 14f
            setTextColor(textSub())
            gravity = Gravity.CENTER
            background = roundedBox(bgCard(), borderColor(), 999, 1)
            elevation = dp(3).toFloat()
            attachFloatPressFeedback(this, 3f)
            setOnClickListener { toggleTheme() }
        }

        buildStepHome()
        buildStepOpen()
        buildStepTemplates()
        buildStepConfig()

        card.addView(stepHomeView)
        card.addView(stepOpenView)
        card.addView(stepTemplatesView)
        card.addView(stepConfigView)

        val cardLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        centerWrap.addView(card, cardLp)
        scroll.addView(centerWrap, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        startScreen.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        startScreen.addView(themeBtn, FrameLayout.LayoutParams(
            dp(36),
            dp(36),
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = dp(16)
            rightMargin = dp(16)
        })

        rootFrame.addView(startScreen, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
    }

    // Step 0: Home (Buat Projek / Buka Projek)
    private fun buildStepHome() {
        stepHomeView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        val headerTitle = TextView(this).apply {
            text = "Mulai"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            gravity = Gravity.CENTER
        }
        val headerSub = TextView(this).apply {
            text = "Pilih buat baru atau lanjutkan projek tersimpan"
            textSize = 11f
            setTextColor(textMuted())
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(12))
        }

        // Persis Tailwind grid-cols-1 sm:grid-cols-2 (vertikal di HP, 2 kolom di layar >= 640dp)
        val isWide = resources.configuration.screenWidthDp >= 640
        val btnGrid = LinearLayout(this).apply {
            orientation = if (isWide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        // Card: Buat Projek
        val newBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBox(accentBlueSoft(), accentBlueBorder(), 12, 1)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            elevation = dp(3).toFloat()
            attachFloatPressFeedback(this, 3f)
            setOnClickListener { showStartMenuStep("templates") }
        }
        val plusIcon = FrameLayout(this).apply {
            background = roundedBox(accentBlue(), accentBlue(), 999, 0)
            addView(VectorIconView(this@MainActivity, "plus", Color.WHITE), FrameLayout.LayoutParams(
                dp(16), dp(16), Gravity.CENTER
            ))
        }
        val newTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), 0, 0, 0)
        }
        newTexts.addView(TextView(this).apply {
            text = "Buat Projek"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
        })
        newTexts.addView(TextView(this).apply {
            text = "Kotlin, Flutter, Rust, atau Web"
            textSize = 10f
            setTextColor(textSub())
        })
        newBtn.addView(plusIcon, LinearLayout.LayoutParams(dp(34), dp(34)))
        newBtn.addView(newTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Card: Buka Projek
        val openBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBox(bgSubtle(), borderColor(), 12, 1)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            elevation = dp(3).toFloat()
            attachFloatPressFeedback(this, 3f)
            setOnClickListener { showStartMenuStep("open") }
        }
        val folderIcon = FrameLayout(this).apply {
            background = roundedBox(bgSoftHover(), bgSoftHover(), 999, 0)
            addView(VectorIconView(this@MainActivity, "folder", textPrimary()), FrameLayout.LayoutParams(
                dp(16), dp(16), Gravity.CENTER
            ))
        }
        val openTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), 0, dp(4), 0)
        }
        openTexts.addView(TextView(this).apply {
            text = "Buka Projek"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
        })
        openTexts.addView(TextView(this).apply {
            text = "Lanjutkan projek tersimpan"
            textSize = 10f
            setTextColor(textSub())
        })
        homeProjectCount = TextView(this).apply {
            text = "0"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textBody())
            background = roundedBox(bgSoftHover(), bgSoftHover(), 999, 0)
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        openBtn.addView(folderIcon, LinearLayout.LayoutParams(dp(34), dp(34)))
        openBtn.addView(openTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        openBtn.addView(homeProjectCount)

        if (isWide) {
            btnGrid.addView(newBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(4)
            })
            btnGrid.addView(openBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
            })
        } else {
            btnGrid.addView(newBtn, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            })
            btnGrid.addView(openBtn, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        stepHomeView.addView(headerTitle)
        stepHomeView.addView(headerSub)
        stepHomeView.addView(btnGrid)
    }

    // Step Open: Daftar Projek Tersimpan
    private fun buildStepOpen() {
        stepOpenView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            clipChildren = true
            clipToPadding = true
        }

        stepOpenView.addView(buildStepHeader("Projek Terbaru", "Belum lama ini disimpan") {
            showStartMenuStep("home")
        })

        val listScroll = MaxHeightScrollView(this, dp(264)).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = true
            clipToPadding = true
        }
        openProjectList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        listScroll.addView(openProjectList, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        stepOpenView.addView(listScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    // Step 1: Pilih Template
    private fun buildStepTemplates() {
        stepTemplatesView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            clipChildren = false
            clipToPadding = false
        }

        stepTemplatesView.addView(
            buildStepHeader("Pilih Template", "Lanjut isi nama aplikasi & paket") {
                showStartMenuStep("home")
            }
        )

        // 2x2 Grid for Umum, Flutter, Rust, Web
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        val mainFour = templates.take(4)
        row1.addView(buildTemplateTile(mainFour[0]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        row1.addView(buildTemplateTile(mainFour[1]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        row2.addView(buildTemplateTile(mainFour[2]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        row2.addView(buildTemplateTile(mainFour[3]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })

        stepTemplatesView.addView(row1, lpMatchWrap(0, 12, 0, 8))
        stepTemplatesView.addView(row2, lpMatchWrap(0, 0, 0, 8))

        // Full-width Indigo cards: Build CloudIDE APK & Build Native IDE APK (Kotlin + Rust)
        // Template wrapper APK disembunyikan saat berjalan di dalam NativeIDE APK
    }

    private fun buildTemplateIconView(templateId: String, sizeDp: Int): ImageView {
        val resId = when (templateId) {
            "flutter" -> R.drawable.ic_flutter
            "rust", "kotlinrustide" -> R.drawable.ic_rust
            "web", "webviewide" -> R.drawable.ic_html5
            else -> R.drawable.ic_kotlin
        }
        return ImageView(this).apply {
            setImageResource(resId)
            scaleType = ImageView.ScaleType.FIT_CENTER
            if ((templateId == "rust" || templateId == "kotlinrustide") && isDark) {
                setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            }
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }
    }

    private fun buildTemplateTile(tpl: TemplateDef): LinearLayout {
        val accent = Color.parseColor(tpl.accentHex)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = roundedBox(bgSubtle(), borderColor(), 12, 1)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            elevation = dp(5).toFloat()
            attachFloatPressFeedback(this, 5f)
            setOnClickListener { openTemplateConfig(tpl) }

            addView(buildTemplateIconView(tpl.id, 36))
            addView(TextView(this@MainActivity).apply {
                text = tpl.title
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textPrimary())
                gravity = Gravity.CENTER
                setPadding(0, dp(5), 0, 0)
            })
            addView(TextView(this@MainActivity).apply {
                text = tpl.branch
                textSize = 10f
                setTextColor(textMuted())
                gravity = Gravity.CENTER
            })
        }
    }

    private fun buildWideTemplateTile(tpl: TemplateDef, subtitle: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBox(accentIndigoSoft(), accentIndigoBorder(), 12, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            elevation = dp(5).toFloat()
            attachFloatPressFeedback(this, 5f)
            setOnClickListener { openTemplateConfig(tpl) }

            val badge = buildTemplateIconView(tpl.id, 28)
            val texts = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, 0, 0)
            }
            texts.addView(TextView(this@MainActivity).apply {
                text = tpl.title
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(accentIndigoText())
            })
            texts.addView(TextView(this@MainActivity).apply {
                text = subtitle
                textSize = 10f
                setTextColor(textSub())
            })

            addView(badge, LinearLayout.LayoutParams(dp(28), dp(28)))
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    // Step 2: Konfigurasi Project
    private fun buildStepConfig() {
        stepConfigView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            clipChildren = false
            clipToPadding = false
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backBtn = FrameLayout(this).apply {
            background = roundedBox(Color.TRANSPARENT, Color.TRANSPARENT, 999, 0)
            addView(VectorIconView(this@MainActivity, "back", textSub()), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            setOnClickListener { showStartMenuStep("templates") }
        }
        cfgTitle = TextView(this).apply {
            text = "Konfigurasi Project"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            setPadding(dp(6), 0, 0, 0)
        }
        headerRow.addView(backBtn, LinearLayout.LayoutParams(dp(28), dp(28)))
        headerRow.addView(cfgTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stepConfigView.addView(headerRow, lpMatchWrap(0, 0, 0, 10))

        // Nama Aplikasi & Nama Paket
        cfgAppNameInput = buildLabeledInput(stepConfigView, "Nama Aplikasi", "MyAndroidApp", mono = false)
        cfgPkgInput = buildLabeledInput(stepConfigView, "Nama Paket", "com.example.myapp", mono = true)

        // Row: Lokasi Project + Pilih | Branch GitHub
        val locBranchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        val locWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        locWrap.addView(TextView(this).apply {
            text = "Lokasi Project"
            textSize = 11f
            setTextColor(textSub())
            setPadding(0, 0, 0, dp(4))
        })
        val locInputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        cfgLocInput = EditText(this).apply {
            hint = "projects/umum"
            textSize = 12f
            typeface = monoFont
            setTextColor(textPrimary())
            setHintTextColor(textMuted())
            background = roundedBox(bgCard(), borderColor(), 10, 1)
            elevation = dp(2).toFloat()
            setPadding(dp(8), dp(7), dp(8), dp(7))
            isSingleLine = true
        }
        val pickLocBtn = TextView(this).apply {
            text = "Pilih"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            background = roundedBox(bgCard(), borderColor(), 10, 1)
            elevation = dp(3).toFloat()
            attachFloatPressFeedback(this, 3f)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnClickListener {
                try {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    startActivityForResult(intent, REQ_PICK_FOLDER)
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Pemilih folder tidak tersedia", Toast.LENGTH_SHORT).show()
                }
            }
        }
        locInputRow.addView(cfgLocInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        locInputRow.addView(pickLocBtn)
        locWrap.addView(locInputRow)

        val branchWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        branchWrap.addView(TextView(this).apply {
            text = "Branch GitHub"
            textSize = 11f
            setTextColor(textSub())
            setPadding(0, 0, 0, dp(4))
        })
        cfgBranchInput = EditText(this).apply {
            hint = "main"
            textSize = 12f
            typeface = monoFont
            setTextColor(textPrimary())
            setHintTextColor(textMuted())
            background = roundedBox(bgCard(), borderColor(), 10, 1)
            elevation = dp(2).toFloat()
            setPadding(dp(10), dp(7), dp(10), dp(7))
            isSingleLine = true
        }
        branchWrap.addView(cfgBranchInput)

        locBranchRow.addView(locWrap, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginEnd = dp(6) })
        locBranchRow.addView(branchWrap, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stepConfigView.addView(locBranchRow, lpMatchWrap(0, 0, 0, 8))

        // Inline Error
        cfgErrorText = TextView(this).apply {
            textSize = 11f
            setTextColor(dangerText())
            visibility = View.GONE
            setPadding(0, 0, 0, dp(6))
        }
        stepConfigView.addView(cfgErrorText)

        // Action row (Buat Project)
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            clipChildren = false
            clipToPadding = false
        }
        val createBtn = TextView(this).apply {
            text = "Buat Project"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBox(accentBlue(), accentBlue(), 999, 0)
            elevation = dp(5).toFloat()
            attachFloatPressFeedback(this, 5f)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            setOnClickListener { applyNewProjectConfig() }
        }
        actionRow.addView(createBtn)
        stepConfigView.addView(actionRow, lpMatchWrap(0, 4, 0, 0))
    }

    private fun buildLabeledInput(parent: LinearLayout, label: String, hintText: String, mono: Boolean): EditText {
        parent.addView(TextView(this).apply {
            text = label
            textSize = 11f
            setTextColor(textSub())
            setPadding(0, 0, 0, dp(4))
        })
        val input = EditText(this).apply {
            hint = hintText
            textSize = 12f
            if (mono) typeface = monoFont
            setTextColor(textPrimary())
            setHintTextColor(textMuted())
            background = roundedBox(bgCard(), borderColor(), 10, 1)
            elevation = dp(2).toFloat()
            setPadding(dp(10), dp(7), dp(10), dp(7))
            isSingleLine = true
        }
        parent.addView(input, lpMatchWrap(0, 0, 0, 8))
        return input
    }

    private fun buildStepHeader(title: String, subtitle: String?, onBack: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backBtn = FrameLayout(this).apply {
            background = roundedBox(Color.TRANSPARENT, Color.TRANSPARENT, 999, 0)
            addView(VectorIconView(this@MainActivity, "back", textSub()), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            setOnClickListener { onBack() }
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), 0, 0, 0)
        }
        texts.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
        })
        if (!subtitle.isNullOrEmpty()) {
            texts.addView(TextView(this).apply {
                text = subtitle
                textSize = 10f
                setTextColor(textMuted())
            })
        }
        row.addView(backBtn, LinearLayout.LayoutParams(dp(28), dp(28)))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun attachFloatPressFeedback(view: View, baseElevationDp: Float) {
        val baseElev = dp(baseElevationDp.toInt()).toFloat()
        val pressedElev = dp((baseElevationDp * 0.4f).toInt().coerceAtLeast(1)).toFloat()
        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(0.96f)
                        .scaleY(0.96f)
                        .translationZ(pressedElev - baseElev)
                        .setDuration(110L)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationZ(0f)
                        .setDuration(160L)
                        .start()
                }
            }
            false
        }
    }

    private fun showStartMenuStep(step: String) {
        currentStartStep = step
        startScreen.visibility = View.VISIBLE
        editorScreen.visibility = View.GONE

        val target = when (step) {
            "open" -> stepOpenView
            "templates" -> stepTemplatesView
            "config" -> stepConfigView
            else -> stepHomeView
        }

        listOf(stepHomeView, stepOpenView, stepTemplatesView, stepConfigView).forEach { v ->
            v.animate().cancel()
            if (v === target) {
                v.alpha = 0f
                v.translationY = 0f
                v.scaleX = 0.97f
                v.scaleY = 0.97f
                v.visibility = View.VISIBLE
                v.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(180L)
                    .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start()
            } else {
                v.visibility = View.GONE
                v.alpha = 1f
                v.translationY = 0f
                v.scaleX = 1f
                v.scaleY = 1f
            }
        }

        if (step == "home") {
            homeProjectCount.text = loadProjects().length().toString()
        } else if (step == "open") {
            renderSavedProjectsList()
        }
        if (step != "config") {
            cfgErrorText.visibility = View.GONE
        }
    }

    private fun openTemplateConfig(tpl: TemplateDef) {
        pendingTemplate = tpl
        cfgTitle.text = "Konfigurasi ${tpl.badge}"
        cfgAppNameInput.setText(tpl.defaultAppName)
        cfgPkgInput.setText(tpl.defaultPkg)
        cfgLocInput.setText(tpl.defaultLoc)
        cfgBranchInput.setText(tpl.branch)
        cfgErrorText.visibility = View.GONE
        showStartMenuStep("config")
    }

    private fun starterFilesForTemplate(tplId: String, appName: String, pkg: String): Map<String, String> {
        val assetKey = when (tplId) {
            "flutter" -> "flutter"
            "rust" -> "rust"
            "web" -> "web"
            else -> "kotlin"
        }
        val (defaultApp, defaultPkg) = when (assetKey) {
            "flutter" -> "MyFlutterApp" to "com.example.my_flutter_app"
            "rust" -> "MyRustApp" to "com.example.rustapp"
            "web" -> "MyWebApp" to "com.example.webapp"
            else -> "MyAndroidApp" to "com.example.app"
        }
        val defaultPkgPath = defaultPkg.replace('.', '/')
        val newPkgPath = pkg.replace('.', '/')
        val result = linkedMapOf<String, String>()
        try {
            val rawJson = assets.open("templates/$assetKey.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val obj = JSONObject(rawJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val origPath = keys.next()
                val origContent = obj.optString(origPath, "")
                val mappedPath = origPath.replace(defaultPkgPath, newPkgPath)
                var mappedContent = origContent
                    .replace(defaultPkg, pkg)
                    .replace(defaultApp, appName)
                if (assetKey == "flutter") {
                    val dartName = appName.lowercase().replace(Regex("[^a-z0-9_]"), "_").ifBlank { "my_flutter_app" }
                    mappedContent = mappedContent.replace("name: my_flutter_app", "name: $dartName")
                }
                result[mappedPath] = mappedContent
            }
        } catch (_: Exception) {
            result["README.md"] = "# $appName\nTemplate asset templates/$assetKey.json gagal dimuat.\n"
        }
        return result
    }

    private fun loadProjectIntoRust(filesObj: JSONObject?, fallbackTplId: String, appName: String, pkg: String): String {
        NativeCore.nativeClearFiles()
        var firstPath = ""
        if (filesObj != null && filesObj.length() > 0) {
            val existingKeys = mutableSetOf<String>()
            val keys = filesObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                existingKeys.add(k)
                NativeCore.nativeWriteFile(k, filesObj.optString(k, ""))
                if (firstPath.isEmpty()) firstPath = k
            }
            // Hormati daftar file tersimpan: jangan hidupkan kembali file template yang sudah dihapus user
        } else {
            val defaults = starterFilesForTemplate(fallbackTplId, appName, pkg)
            for ((p, c) in defaults) {
                NativeCore.nativeWriteFile(p, c)
                if (firstPath.isEmpty()) firstPath = p
            }
        }
        return firstPath.ifEmpty { "src/lib.rs" }
    }

    private fun persistActiveFileToSavedProject(path: String, content: String) {
        if (activeProjectId.isEmpty()) return
        val arr = loadProjects()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("id") == activeProjectId) {
                val filesObj = obj.optJSONObject("files") ?: JSONObject()
                filesObj.put(path, content)
                obj.put("files", filesObj)
                if (activeTreeUriStr.isNotEmpty()) obj.put("treeUri", activeTreeUriStr)
                obj.put("updatedAt", System.currentTimeMillis())
                saveProjects(arr)
                return
            }
        }
    }

    private fun applyNewProjectConfig() {
        val appName = cfgAppNameInput.text.toString().trim()
        val pkg = cfgPkgInput.text.toString().trim()
        val loc = cfgLocInput.text.toString().trim().ifEmpty { pendingTemplate.defaultLoc }
        val branch = cfgBranchInput.text.toString().trim().ifEmpty { pendingTemplate.branch }
        val minSdk = "30"

        if (appName.isEmpty()) {
            cfgErrorText.text = "Nama aplikasi tidak boleh kosong."
            cfgErrorText.visibility = View.VISIBLE
            cfgAppNameInput.requestFocus()
            return
        }
        // Validasi nama paket langsung di Rust Core!
        if (!NativeCore.nativeValidatePackage(pkg)) {
            cfgErrorText.text = "Nama paket tidak valid. Gunakan huruf kecil & titik, contoh: com.example.myapp"
            cfgErrorText.visibility = View.VISIBLE
            cfgPkgInput.requestFocus()
            return
        }

        val projId = "proj_${System.currentTimeMillis()}"
        val starter = starterFilesForTemplate(pendingTemplate.id, appName, pkg)
        val filesJson = JSONObject()
        starter.forEach { (p, c) -> filesJson.put(p, c) }

        val entry = JSONObject()
            .put("id", projId)
            .put("type", pendingTemplate.id)
            .put("badge", pendingTemplate.badge)
            .put("accentHex", pendingTemplate.accentHex)
            .put("appName", appName)
            .put("packageName", pkg)
            .put("location", loc)
            .put("branch", branch)
            .put("minSdk", minSdk)
            .put("treeUri", activeTreeUriStr)
            .put("updatedAt", System.currentTimeMillis())
            .put("files", filesJson)

        val arr = loadProjects()
        arr.put(entry)
        saveProjects(arr)

        val pickedUriOnCreate = activeTreeUriStr
        enterEditorForProject(entry)
        if (pickedUriOnCreate.isNotEmpty()) {
            syncAllFilesToSaf(pickedUriOnCreate)
        }
    }

    private fun renderSavedProjectsList() {
        openProjectList.removeAllViews()
        val arr = loadProjects()
        if (arr.length() == 0) {
            openProjectList.addView(TextView(this).apply {
                text = "Belum ada projek tersimpan. Pilih Buat Projek dulu."
                textSize = 12f
                setTextColor(textMuted())
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(24), dp(12), dp(24))
            })
            return
        }

        for (i in arr.length() - 1 downTo 0) {
            val obj = arr.optJSONObject(i) ?: continue
            val appName = obj.optString("appName", "Project")
            val pkg = obj.optString("packageName", "-")
            val rawLocation = obj.optString("location", "").trim()
            val rawTreeUri = obj.optString("treeUri", "").trim()
            val displayLocation = when {
                rawLocation.isNotEmpty() -> rawLocation
                rawTreeUri.isNotEmpty() -> Uri.decode(rawTreeUri).substringAfterLast(':').ifBlank { rawTreeUri }
                else -> "-"
            }.replace("/storage/emulated/0", "/0").replace("primary:", "/0/")
            val updatedAt = obj.optLong("updatedAt", 0L)
            val accentHex = obj.optString("accentHex", "#2563EB")
            val projId = obj.optString("id", "")

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBox(bgCard(), borderColor(), 12, 1)
                elevation = dp(2).toFloat()
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }

            val icon = buildTemplateIconView(obj.optString("type", "kotlin"), 28)

            attachFloatPressFeedback(row, 3f)
            row.setOnClickListener { enterEditorForProject(obj) }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, dp(6), 0)
                setOnClickListener { enterEditorForProject(obj) }
            }
            info.addView(TextView(this).apply {
                text = appName
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textPrimary())
            })
            info.addView(TextView(this).apply {
                text = pkg
                textSize = 10f
                typeface = monoFont
                setTextColor(textSub())
            })
            info.addView(TextView(this).apply {
                text = displayLocation
                textSize = 10f
                typeface = monoFont
                setTextColor(textMuted())
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            })

            // 2-tap inline Hapus -> Yakin?
            var armed = false
            var resetTask: Runnable? = null
            val delBtn = TextView(this).apply {
                text = "Hapus"
                textSize = 10.5f
                setTextColor(dangerText())
                setPadding(dp(4), dp(2), dp(4), dp(2))
            }
            delBtn.setOnClickListener {
                if (armed) {
                    resetTask?.let { uiHandler.removeCallbacks(it) }
                    val next = JSONArray()
                    for (j in 0 until arr.length()) {
                        val item = arr.optJSONObject(j) ?: continue
                        if (item.optString("id") != projId) next.put(item)
                    }
                    try { File(filesDir, "web_static/${projId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}").deleteRecursively() } catch (_: Exception) {}
                    saveProjects(next)
                    homeProjectCount.text = next.length().toString()
                    renderSavedProjectsList()
                } else {
                    armed = true
                    delBtn.text = "Yakin?"
                    delBtn.setTypeface(null, Typeface.BOLD)
                    resetTask = Runnable {
                        armed = false
                        delBtn.text = "Hapus"
                        delBtn.setTypeface(null, Typeface.NORMAL)
                    }
                    uiHandler.postDelayed(resetTask!!, 3000)
                }
            }

            val rightCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
            }
            rightCol.addView(TextView(this).apply {
                text = formatShortDate(updatedAt)
                textSize = 9.5f
                setTextColor(textMuted())
                setPadding(dp(4), 0, dp(4), dp(6))
            })
            rightCol.addView(delBtn)

            row.addView(icon, LinearLayout.LayoutParams(dp(30), dp(30)))
            row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(rightCol, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            openProjectList.addView(row, lpMatchWrap(2, 0, 2, 8))
        }
    }

    private fun enterEditorForProject(entry: JSONObject) {
        activeProjectId = entry.optString("id", "")
        activeTemplateId = entry.optString("type", "kotlinrustide")
        activeBadge = entry.optString("badge", "NativeIDE")
        activeProjectName = entry.optString("appName", "MyNativeProject")
        val pkg = entry.optString("packageName", "com.example.app")
        activePackageName = pkg
        activeBranch = entry.optString("branch", "nativeide").ifBlank { "nativeide" }
        activeTreeUriStr = entry.optString("treeUri", "")
        val firstPath = loadProjectIntoRust(entry.optJSONObject("files"), activeTemplateId, activeProjectName, pkg)

        dirtyPaths.clear()
        projectFolders.clear()
        expandedFolders.clear()
        creatingItemParent = null
        renamingPath = null
        val loadedFiles = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
        for (fp in loadedFiles) {
            val parts = fp.split('/')
            if (parts.size > 1) {
                var acc = ""
                for (i in 0 until parts.size - 1) {
                    acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                    projectFolders.add(acc)
                    expandedFolders.add(acc)
                }
            }
        }
        openTabs.clear()
        openTabs.add(firstPath)
        activePath = firstPath

        projectLabel.text = activeProjectName.uppercase()
        if (activeTreeUriStr.isNotEmpty()) syncFromSafAsync(showToast = true)
        projectBadgeBtn.text = activeBadge
        isExplorerOpen = false
        explorerDrawer.visibility = View.GONE
        menuButton.text = "="
        menuButton.background = roundedBox(bgCard(), borderColor(), 999, 1)
        menuButton.setTextColor(textBody())

        startScreen.visibility = View.GONE
        editorScreen.visibility = View.VISIBLE
        openFile(firstPath)
        if (::previewBtnWrap.isInitialized) {
            previewBtnWrap.visibility = if (activeTemplateId == "web") View.VISIBLE else View.GONE
        }
        renderFileTree()
        renderTabs()
    }

    // ==================== NATIVE EDITOR SCREEN ====================

    private fun buildEditorScreen() {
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
            openWebLivePreview()
        }.apply {
            visibility = if (activeTemplateId == "web") View.VISIBLE else View.GONE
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
                VectorIconView(this@MainActivity, "sparkle", accentIndigoText()),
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

    private fun searchCapIconBtn(resId: Int, tintColor: Int, onClick: () -> Unit): FrameLayout {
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

    private fun toolbarIconBtn(resId: Int, tintColor: Int, onClick: () -> Unit): FrameLayout {
        return toolbarIconBtnRef(resId, tintColor, onClick).first
    }

    private fun toolbarIconBtnRef(resId: Int, tintColor: Int, onClick: () -> Unit): Pair<FrameLayout, ImageView> {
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

    private fun updateHistoryIcons() {
        if (!::undoIconView.isInitialized || !::redoIconView.isInitialized) return
        val activeColor = textBody()
        val mutedColor = if (isDark) Color.parseColor("#636E7B") else Color.parseColor("#94A3B8")
        val canUndo = NativeCore.nativeCanUndo(activePath)
        val canRedo = NativeCore.nativeCanRedo(activePath)
        undoIconView.setColorFilter(if (canUndo) activeColor else mutedColor, PorterDuff.Mode.SRC_IN)
        redoIconView.setColorFilter(if (canRedo) activeColor else mutedColor, PorterDuff.Mode.SRC_IN)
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

    private fun toggleExplorer() {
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

    private fun toggleSearch(show: Boolean) {
        isSearchOpen = show
        searchCapsule.visibility = if (show) View.VISIBLE else View.GONE
        if (::searchBtnWrap.isInitialized && ::searchIconView.isInitialized) {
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

    private data class TreeNode(
        val name: String,
        val path: String,
        val isFolder: Boolean,
        val children: MutableMap<String, TreeNode> = linkedMapOf()
    )

    private fun buildFileTreeModel(): TreeNode {
        val root = TreeNode("", "", true)
        fun ensureFolder(folderPath: String): TreeNode {
            if (folderPath.isEmpty()) return root
            val parts = folderPath.split('/')
            var current = root
            var acc = ""
            for (part in parts) {
                if (part.isEmpty()) continue
                acc = if (acc.isEmpty()) part else "$acc/$part"
                val existing = current.children[part]
                current = if (existing != null && existing.isFolder) {
                    existing
                } else {
                    val created = TreeNode(part, acc, true)
                    current.children[part] = created
                    created
                }
            }
            return current
        }
        projectFolders.forEach { ensureFolder(it) }
        val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
        for (fp in files) {
            val parts = fp.split('/')
            val fileName = parts.last()
            val folderPath = if (parts.size > 1) parts.dropLast(1).joinToString("/") else ""
            val parent = ensureFolder(folderPath)
            parent.children[fileName] = TreeNode(fileName, fp, false)
        }
        return root
    }

    private fun detachActiveInlineInput() {
        activeInlineInput?.let { et ->
            et.onFocusChangeListener = null
            et.setOnEditorActionListener(null)
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            et.windowToken?.let { tok -> imm?.hideSoftInputFromWindow(tok, 0) }
        }
        activeInlineInput = null
    }

    private fun startCreateItem(parentPath: String, type: String) {
        detachActiveInlineInput()
        if (parentPath.isNotEmpty()) expandedFolders.add(parentPath)
        creatingItemParent = parentPath
        creatingItemType = type
        renamingPath = null
        renderFileTree()
    }

    private fun showInlineInputRow(parentPath: String, depth: Int): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(depth * 12 + 4), dp(2), dp(4), dp(2))
        }
        val expectedType = creatingItemType
        val input = EditText(this).apply {
            hint = if (expectedType == "folder") "nama-folder" else "NamaFile.kt"
            textSize = 12f
            setTextColor(textPrimary())
            setHintTextColor(textMuted())
            background = roundedBox(bgBase(), Color.parseColor("#60A5FA"), 6, 1)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            includeFontPadding = false
        }
        activeInlineInput = input

        var committed = false
        fun commit() {
            if (committed || activeInlineInput !== input) return
            committed = true
            input.onFocusChangeListener = null
            input.setOnEditorActionListener(null)
            val rawName = input.text.toString().trim().trim('/')
            creatingItemParent = null
            activeInlineInput = null
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            input.windowToken?.let { tok -> imm?.hideSoftInputFromWindow(tok, 0) }

            fileTreeContainer.post {
                if (rawName.isEmpty()) {
                    renderFileTree()
                    return@post
                }
                val fullPath = if (parentPath.isEmpty()) rawName else "$parentPath/$rawName"
                if (expectedType == "folder") {
                    projectFolders.add(fullPath)
                    expandedFolders.add(fullPath)
                    renderFileTree()
                } else {
                    val existingFiles = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                    if (!existingFiles.contains(fullPath)) {
                        val created = NativeCore.nativeCreateFile(fullPath)
                        if (created) {
                            NativeCore.nativeWriteFile(fullPath, "")
                            persistActiveFileToSavedProject(fullPath, "")
                        }
                    }
                    openFile(fullPath)
                }
            }
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                commit()
                true
            } else false
        }
        input.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && !isRenderingTree && activeInlineInput === input && input.isAttachedToWindow) {
                commit()
            }
        }
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.post {
            if (activeInlineInput === input && input.isAttachedToWindow) {
                input.requestFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        }
        return row
    }

    private fun applyRenameItem(oldPath: String, newNameRaw: String, isFolder: Boolean) {
        val cleanName = newNameRaw.trim().trim('/')
        if (cleanName.isEmpty()) return
        val parent = if (oldPath.contains('/')) oldPath.substringBeforeLast('/') else ""
        val newPath = if (parent.isEmpty()) cleanName else "$parent/$cleanName"
        if (newPath == oldPath) return

        if (!isFolder) {
            val content = NativeCore.nativeReadFile(oldPath)
            if (!NativeCore.nativeCreateFile(newPath)) return
            NativeCore.nativeWriteFile(newPath, content)
            NativeCore.nativeDeleteFile(oldPath)
            if (activeTreeUriStr.isNotEmpty()) {
                syncSingleFileToSaf(newPath, content)
                deletePathFromSaf(oldPath)
            }
            val idx = openTabs.indexOf(oldPath)
            if (idx != -1) openTabs[idx] = newPath
            if (activePath == oldPath) activePath = newPath
            if (dirtyPaths.remove(oldPath)) dirtyPaths.add(newPath)
        } else {
            val oldPrefix = "$oldPath/"
            val newPrefix = "$newPath/"
            projectFolders.remove(oldPath)
            projectFolders.add(newPath)
            val subFolders = projectFolders.filter { it.startsWith(oldPrefix) }
            subFolders.forEach {
                projectFolders.remove(it)
                projectFolders.add(newPrefix + it.removePrefix(oldPrefix))
            }
            if (expandedFolders.remove(oldPath)) expandedFolders.add(newPath)
            val allFiles = NativeCore.nativeGetFileList().lines().filter { it.startsWith(oldPrefix) }
            for (fp in allFiles) {
                val target = newPrefix + fp.removePrefix(oldPrefix)
                val content = NativeCore.nativeReadFile(fp)
                if (NativeCore.nativeCreateFile(target)) {
                    NativeCore.nativeWriteFile(target, content)
                    NativeCore.nativeDeleteFile(fp)
                    if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(target, content)
                    val ti = openTabs.indexOf(fp)
                    if (ti != -1) openTabs[ti] = target
                    if (activePath == fp) activePath = target
                }
            }
            if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(oldPath)
        }
        persistAllFilesToSavedProject()
        renderTabs()
        renderFileTree()
    }

    private fun deleteTreeItem(path: String, isFolder: Boolean) {
        if (!isFolder) {
            NativeCore.nativeDeleteFile(path)
            if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(path)
            dirtyPaths.remove(path)
            if (openTabs.size > 1 && openTabs.contains(path)) {
                closeTab(path)
            } else {
                openTabs.remove(path)
                val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
                if (fallback != null) openFile(fallback)
            }
        } else {
            val prefix = "$path/"
            projectFolders.remove(path)
            projectFolders.removeAll { it.startsWith(prefix) }
            expandedFolders.remove(path)
            val toDel = NativeCore.nativeGetFileList().lines().filter { it.startsWith(prefix) }
            for (fp in toDel) {
                NativeCore.nativeDeleteFile(fp)
                dirtyPaths.remove(fp)
                openTabs.remove(fp)
            }
            if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(path)
            if (openTabs.isEmpty()) {
                val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
                if (fallback != null) {
                    openFile(fallback)
                }
            } else if (!openTabs.contains(activePath)) {
                openFile(openTabs[0])
            }
        }
        persistAllFilesToSavedProject()
        renderTabs()
        renderFileTree()
        updateLineNumbers()
    }

    private fun showDeleteConfirmDialog(path: String, isFolder: Boolean) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val dangerColor = Color.parseColor(if (isDark) "#F87171" else "#DC2626")
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(bgCard(), borderColor(), 20, 1)
            setPadding(dp(20), dp(18), dp(20), dp(16))
            elevation = 0f
        }
        val fileName = path.substringAfterLast('/')
        card.addView(TextView(this).apply {
            text = "Hapus $fileName?"
            textSize = 15f
            typeface = uiFont
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary())
        })
        card.addView(TextView(this).apply {
            text = if (isFolder) "Folder dan seluruh isinya akan dihapus dari proyek." else "File akan dihapus permanen dari proyek dan folder."
            textSize = 12f
            typeface = uiFont
            setTextColor(textMuted())
            setPadding(0, dp(6), 0, dp(16))
        })
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelBtn = TextView(this).apply {
            text = "Batal"
            textSize = 13f
            typeface = uiFont
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textBody())
            gravity = Gravity.CENTER
            background = roundedBox(bgSoftHover(), Color.TRANSPARENT, 12, 0)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            setOnClickListener { dialog.dismiss() }
        }
        val deleteBtn = TextView(this).apply {
            text = "Delete"
            textSize = 13f
            typeface = uiFont
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBox(dangerColor, Color.TRANSPARENT, 12, 0)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            setOnClickListener {
                dialog.dismiss()
                deleteTreeItem(path, isFolder)
            }
        }
        btnRow.addView(cancelBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })
        btnRow.addView(deleteBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(btnRow)

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            decorView.setPadding(0, 0, 0, 0)
            setDimAmount(0.30f)
            setLayout(dp(276), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun showItemContextMenu(path: String, isFolder: Boolean) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val dangerColor = Color.parseColor(if (isDark) "#F87171" else "#DC2626")
        val cardBg = if (isDark) Color.parseColor("#1C2128") else Color.WHITE
        val pillBg = if (isDark) Color.parseColor("#272E38") else Color.parseColor("#F4F5F7")
        val cardBorder = if (isDark) Color.parseColor("#30363D") else Color.parseColor("#EAECEF")

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(cardBg, cardBorder, 20, 1)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            elevation = 0f
        }
        val openedAt = System.currentTimeMillis()

        fun makeRow(iconKind: String, label: String, color: Int, highlightBg: Int, onClick: () -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBox(highlightBg, Color.TRANSPARENT, 14, 0)
                setPadding(dp(14), dp(13), dp(14), dp(13))
                isClickable = true
                isFocusable = true
                addView(VectorIconView(this@MainActivity, iconKind, color), LinearLayout.LayoutParams(dp(19), dp(19)).apply {
                    marginEnd = dp(14)
                })
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = 15f
                    typeface = uiFont
                    setTypeface(typeface, Typeface.NORMAL)
                    setTextColor(color)
                })
                setOnClickListener {
                    if (System.currentTimeMillis() - openedAt < 280L) return@setOnClickListener
                    dialog.dismiss()
                    onClick()
                }
            }
        }

        val renameRow = makeRow("pencil", "Rename", textPrimary(), pillBg) {
            renamingPath = path
            renamingType = if (isFolder) "folder" else "file"
            creatingItemParent = null
            renderFileTree()
        }
        val deleteRow = makeRow("trash", "Delete", dangerColor, Color.TRANSPARENT) {
            showDeleteConfirmDialog(path, isFolder)
        }

        card.addView(renameRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(4)
        })
        card.addView(deleteRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            decorView.setPadding(0, 0, 0, 0)
            setDimAmount(0.24f)
            setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            attributes = attributes.apply { y = dp(104) }
            setLayout(dp(212), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun renderFileTree() {
        if (isRenderingTree) return
        isRenderingTree = true
        try {
            detachActiveInlineInput()
            fileTreeContainer.removeAllViews()
            val tree = buildFileTreeModel()

        fun renderNodeChildren(node: TreeNode, depth: Int) {
            val items = node.children.values.sortedWith(
                compareBy<TreeNode>({ !it.isFolder }, { it.name.lowercase() })
            )
            if (creatingItemParent == node.path) {
                fileTreeContainer.addView(showInlineInputRow(node.path, depth), lpMatchWrap(0, 0, 0, 2))
            }
            for (item in items) {
                if (item.isFolder) {
                    val isExpanded = expandedFolders.contains(item.path)
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(depth * 12 + 4), dp(4), dp(6), dp(4))
                    }
                    val left = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    if (renamingPath == item.path) {
                        val renameEt = EditText(this).apply {
                            setText(item.name)
                            textSize = 12f
                            setTextColor(textPrimary())
                            background = roundedBox(bgBase(), Color.parseColor("#60A5FA"), 6, 1)
                            setPadding(dp(6), dp(2), dp(6), dp(2))
                            isSingleLine = true
                            imeOptions = EditorInfo.IME_ACTION_DONE
                            includeFontPadding = false
                        }
                        activeInlineInput = renameEt
                        var done = false
                        fun commitRename() {
                            if (done || activeInlineInput !== renameEt) return
                            done = true
                            renameEt.onFocusChangeListener = null
                            renameEt.setOnEditorActionListener(null)
                            activeInlineInput = null
                            val v = renameEt.text.toString()
                            renamingPath = null
                            fileTreeContainer.post { applyRenameItem(item.path, v, true) }
                        }
                        renameEt.setOnEditorActionListener { _, actionId, _ ->
                            if (actionId == EditorInfo.IME_ACTION_DONE) { commitRename(); true } else false
                        }
                        renameEt.setOnFocusChangeListener { _, has ->
                            if (!has && !isRenderingTree && activeInlineInput === renameEt && renameEt.isAttachedToWindow) commitRename()
                        }
                        left.addView(renameEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        renameEt.post {
                            if (activeInlineInput === renameEt && renameEt.isAttachedToWindow) {
                                renameEt.requestFocus()
                                renameEt.selectAll()
                            }
                        }
                    } else {
                        val chevron = ImageView(this).apply {
                            setImageResource(R.drawable.ex_chevron_right)
                            setColorFilter(Color.parseColor("#94A3B8"), PorterDuff.Mode.SRC_IN)
                            rotation = if (isExpanded) 90f else 0f
                        }
                        val folderIcon = ImageView(this).apply {
                            setImageResource(R.drawable.ex_folder)
                        }
                        val label = TextView(this).apply {
                            text = item.name
                            textSize = 12.5f
                            isSingleLine = true
                            ellipsize = TextUtils.TruncateAt.END
                            if (depth == 0) {
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(textPrimary())
                            } else {
                                setTypeface(null, Typeface.NORMAL)
                                setTextColor(textBody())
                            }
                        }
                        left.addView(chevron, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(4) })
                        left.addView(folderIcon, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(4) })
                        left.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        left.setOnClickListener {
                            if (!expandedFolders.add(item.path)) expandedFolders.remove(item.path)
                            renderFileTree()
                        }
                        left.setOnLongClickListener {
                            showItemContextMenu(item.path, true)
                            true
                        }
                    }

                    val addBtn = TextView(this).apply {
                        text = "+"
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setTextColor(Color.parseColor("#94A3B8"))
                        setOnClickListener { startCreateItem(item.path, "file") }
                    }
                    row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    row.addView(addBtn, LinearLayout.LayoutParams(dp(20), dp(20)))
                    fileTreeContainer.addView(row, lpMatchWrap(0, 0, 0, 2))

                    if (isExpanded) {
                        renderNodeChildren(item, depth + 1)
                    }
                } else {
                    val active = item.path == activePath
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(depth * 12 + 18), dp(4), dp(6), dp(4))
                        background = roundedBox(
                            if (active) accentBlueSoft() else Color.TRANSPARENT,
                            Color.TRANSPARENT,
                            8,
                            0
                        )
                    }
                    if (renamingPath == item.path) {
                        val renameEt = EditText(this).apply {
                            setText(item.name)
                            textSize = 12f
                            setTextColor(textPrimary())
                            background = roundedBox(bgBase(), Color.parseColor("#60A5FA"), 6, 1)
                            setPadding(dp(6), dp(2), dp(6), dp(2))
                            isSingleLine = true
                            imeOptions = EditorInfo.IME_ACTION_DONE
                            includeFontPadding = false
                        }
                        activeInlineInput = renameEt
                        var done = false
                        fun commitRename() {
                            if (done || activeInlineInput !== renameEt) return
                            done = true
                            renameEt.onFocusChangeListener = null
                            renameEt.setOnEditorActionListener(null)
                            activeInlineInput = null
                            val v = renameEt.text.toString()
                            renamingPath = null
                            fileTreeContainer.post { applyRenameItem(item.path, v, false) }
                        }
                        renameEt.setOnEditorActionListener { _, actionId, _ ->
                            if (actionId == EditorInfo.IME_ACTION_DONE) { commitRename(); true } else false
                        }
                        renameEt.setOnFocusChangeListener { _, has ->
                            if (!has && !isRenderingTree && activeInlineInput === renameEt && renameEt.isAttachedToWindow) commitRename()
                        }
                        row.addView(renameEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        renameEt.post {
                            if (activeInlineInput === renameEt && renameEt.isAttachedToWindow) {
                                renameEt.requestFocus()
                                renameEt.selectAll()
                            }
                        }
                    } else {
                        val fileIcon = ImageView(this).apply {
                            setImageResource(R.drawable.ex_file)
                            setColorFilter(
                                if (active) Color.parseColor("#3B82F6") else Color.parseColor("#94A3B8"),
                                PorterDuff.Mode.SRC_IN
                            )
                        }
                        val label = TextView(this).apply {
                            text = item.name
                            textSize = 12.5f
                            isSingleLine = true
                            ellipsize = TextUtils.TruncateAt.END
                            setTextColor(if (active) accentBlueText() else if (isDark) Color.parseColor("#768390") else Color.parseColor("#64748B"))
                            setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                        }
                        row.addView(fileIcon, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) })
                        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        row.setOnClickListener {
                            saveCurrentFile(silent = true)
                            openFile(item.path)
                        }
                        row.setOnLongClickListener {
                            showItemContextMenu(item.path, false)
                            true
                        }
                    }
                    fileTreeContainer.addView(row, lpMatchWrap(0, 0, 0, 2))
                }
            }
        }

        renderNodeChildren(tree, 0)
        } finally {
            isRenderingTree = false
        }
    }

    private fun closeTab(path: String) {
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

    private fun renderTabs() {
        tabBarContainer.removeAllViews()
        for (path in openTabs) {
            val active = path == activePath
            val isDirty = dirtyPaths.contains(path)
            val shortName = path.substringAfterLast('/') + if (isDirty) " *" else ""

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

    private fun openFile(path: String) {
        activePath = path
        if (!openTabs.contains(path)) openTabs.add(path)
        suppressWatcher = true
        codeEditor.setText(NativeCore.nativeReadFile(path))
        suppressWatcher = false
        updateLineNumbers()
        renderTabs()
        renderFileTree()
        updateHistoryIcons()
        scheduleSyntaxHighlight()
    }

    private fun saveCurrentFile(silent: Boolean = false) {
        val text = codeEditor.text.toString()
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
        updateHistoryIcons()
    }

    private fun applyRedo() {
        if (!NativeCore.nativeCanRedo(activePath)) return
        suppressWatcher = true
        codeEditor.setText(NativeCore.nativeRedo(activePath))
        suppressWatcher = false
        updateLineNumbers()
        updateHistoryIcons()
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

    // ==================== PENGATURAN GITHUB ACTIONS (1:1 index.html + github.js) ====================

    private data class GhConfig(
        val owner: String,
        val repo: String,
        val branch: String,
        val token: String
    )

    private fun loadGhConfig(): GhConfig {
        val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_GH_CONFIG, "{}") ?: "{}"
        return try {
            val o = JSONObject(raw)
            GhConfig(
                owner = o.optString("owner", "Afifsuda").ifBlank { "Afifsuda" },
                repo = o.optString("repo", "my-android-app").ifBlank { "my-android-app" },
                branch = activeBranch.ifBlank { o.optString("branch", "nativeide").ifBlank { "nativeide" } },
                token = SecureTokenStore.decrypt(o.optString("token", ""))
            )
        } catch (_: Exception) {
            GhConfig("Afifsuda", "my-android-app", activeBranch.ifBlank { "nativeide" }, "")
        }
    }

    private fun saveGhConfig(cfg: GhConfig) {
        val o = JSONObject().apply {
            put("owner", cfg.owner.trim().ifBlank { "Afifsuda" })
            put("repo", cfg.repo.trim().ifBlank { "my-android-app" })
            put("branch", cfg.branch.trim().ifBlank { activeBranch })
            put("token", SecureTokenStore.encrypt(cfg.token.trim()))
        }
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_GH_CONFIG, o.toString()).apply()
    }

    private fun buildBuildPanelAndGhModal() {
        // Floating Build Progress Panel (#build-panel)
        val panelWidth = (resources.configuration.screenWidthDp - 24).coerceAtMost(416).coerceAtLeast(260)
        buildPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(bgCard(), borderColor(), 16, 1)
            elevation = dp(12).toFloat()
            visibility = View.GONE
        }
        val bpHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(10), dp(8))
            setBackgroundColor(if (isDark) Color.parseColor("#22272E") else Color.parseColor("#F8FAFC"))
        }
        buildStatusDot = View(this).apply {
            background = roundedBox(Color.parseColor("#94A3B8"), Color.TRANSPARENT, 999, 0)
        }
        buildTitleText = TextView(this).apply {
            text = "GitHub Actions Build"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        buildReleasesBtn = TextView(this).apply {
            text = "Releases"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBox(Color.parseColor("#2563EB"), Color.TRANSPARENT, 999, 0)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            visibility = View.GONE
            setOnClickListener {
                val cfg = loadGhConfig()
                val url = "https://github.com/${cfg.owner}/${cfg.repo}/releases"
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, url, Toast.LENGTH_SHORT).show()
                }
            }
        }
        buildCopyErrorBtn = TextView(this).apply {
            text = "Copy Error"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBox(Color.parseColor("#E11D48"), Color.TRANSPARENT, 999, 0)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            visibility = View.GONE
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Build Error", lastBuildErrorText))
                Toast.makeText(this@MainActivity, "Error disalin", Toast.LENGTH_SHORT).show()
            }
        }
        val bpClose = TextView(this).apply {
            text = "×"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(textMuted())
            setOnClickListener {
                pollRunnable?.let { uiHandler.removeCallbacks(it) }
                pollRunnable = null
                buildPanel.visibility = View.GONE
            }
        }
        bpHead.addView(buildStatusDot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
        bpHead.addView(buildTitleText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        buildDownloadApkBtn = TextView(this).apply {
            text = "Download APK"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBox(Color.parseColor("#059669"), Color.TRANSPARENT, 999, 0)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            visibility = View.GONE
            setOnClickListener {
                if (lastReleaseApkUrl.isNotEmpty()) {
                    downloadApkToFolder(lastReleaseApkUrl, releaseFolderForTemplate(activeTemplateId), lastReleaseApkName)
                }
            }
        }
        bpHead.addView(buildDownloadApkBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
        bpHead.addView(buildReleasesBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
        bpHead.addView(buildCopyErrorBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
        bpHead.addView(bpClose, LinearLayout.LayoutParams(dp(24), dp(24)))

        val bpDivider = View(this).apply { setBackgroundColor(if (isDark) Color.parseColor("#373E47") else Color.parseColor("#F1F5F9")) }
        val bpScroll = MaxHeightScrollView(this, dp(220))
        buildLogText = TextView(this).apply {
            textSize = 11f
            typeface = monoFont
            setTextColor(textSub())
            setBackgroundColor(bgBase())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setTextIsSelectable(true)
        }
        bpScroll.addView(buildLogText, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        buildPanel.addView(bpHead)
        buildPanel.addView(bpDivider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        buildPanel.addView(bpScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        editorScreen.addView(buildPanel, FrameLayout.LayoutParams(
            dp(panelWidth),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(72) })

        // GitHub Settings Modal (#github-modal)
        ghModalOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#660F172A"))
            elevation = dp(20).toFloat()
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { ghModalOverlay.visibility = View.GONE }
        }
        val modalWidth = (resources.configuration.screenWidthDp - 32).coerceAtMost(384).coerceAtLeast(260)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(bgCard(), borderColor(), 16, 1)
            elevation = dp(24).toFloat()
            setPadding(dp(16), dp(16), dp(16), dp(16))
            isClickable = true
            setOnClickListener { /* consume tap inside card */ }
        }

        // Modal Header
        val mHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        mHead.addView(TextView(this).apply {
            text = "Pengaturan GitHub Actions"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        mHead.addView(TextView(this).apply {
            text = "×"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(textMuted())
            setOnClickListener { ghModalOverlay.visibility = View.GONE }
        }, LinearLayout.LayoutParams(dp(28), dp(28)))
        card.addView(mHead, lpMatchWrap(0, 0, 0, 12))

        fun makeFieldLabel(title: String, hintNote: String? = null): TextView {
            return TextView(this).apply {
                text = if (hintNote == null) title else "$title $hintNote"
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textSub())
            }
        }
        fun makeInput(hintText: String, mono: Boolean = false, readOnly: Boolean = false): EditText {
            return EditText(this).apply {
                hint = hintText
                textSize = 12f
                if (mono) typeface = monoFont
                setTextColor(if (readOnly) textSub() else textPrimary())
                setHintTextColor(textMuted())
                background = roundedBox(if (readOnly) bgSubtle() else bgBase(), borderColor(), 8, 1)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                isSingleLine = true
                if (readOnly) {
                    isFocusable = false
                    isCursorVisible = false
                    keyListener = null
                }
            }
        }

        // Row: Username & Nama Repo
        val ownerRepoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val ownerCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ownerCol.addView(makeFieldLabel("Username"), lpMatchWrap(0, 0, 0, 4))
        ghOwnerInput = makeInput("Afifsuda")
        ownerCol.addView(ghOwnerInput, lpMatchWrap(0, 0, 0, 0))

        val repoCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        repoCol.addView(makeFieldLabel("Nama Repo"), lpMatchWrap(0, 0, 0, 4))
        ghRepoInput = makeInput("my-android-app")
        repoCol.addView(ghRepoInput, lpMatchWrap(0, 0, 0, 0))

        ownerRepoRow.addView(ownerCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        ownerRepoRow.addView(repoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        card.addView(ownerRepoRow, lpMatchWrap(0, 0, 0, 10))

        // Branch (readonly)
        card.addView(makeFieldLabel("Branch", "(diatur saat buat projek)"), lpMatchWrap(0, 0, 0, 4))
        ghBranchInput = makeInput("nativeide", mono = true, readOnly = true)
        card.addView(ghBranchInput, lpMatchWrap(0, 0, 0, 10))

        // PAT input + Lihat + Salin
        card.addView(makeFieldLabel("Personal Access Token (PAT)"), lpMatchWrap(0, 0, 0, 4))
        val patRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        var patVisible = false
        ghTokenInput = makeInput("ghp_xxxxxxxxxxxx", mono = true).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            typeface = monoFont
        }
        val togglePatBtn = TextView(this).apply {
            text = "Lihat"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textBody())
            background = roundedBox(if (isDark) Color.parseColor("#373E47") else Color.parseColor("#F1F5F9"), borderColor(), 8, 1)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            setOnClickListener {
                patVisible = !patVisible
                val sel = ghTokenInput.selectionEnd.coerceAtLeast(0)
                ghTokenInput.inputType = if (patVisible) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                ghTokenInput.typeface = monoFont
                ghTokenInput.setSelection(sel.coerceIn(0, ghTokenInput.text.length))
                text = if (patVisible) "Tutup" else "Lihat"
            }
        }
        val copyPatBtn = TextView(this).apply {
            text = "Salin"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textBody())
            background = roundedBox(if (isDark) Color.parseColor("#373E47") else Color.parseColor("#F1F5F9"), borderColor(), 8, 1)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            setOnClickListener {
                val tok = ghTokenInput.text.toString().trim()
                if (tok.isNotEmpty()) {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("GitHub PAT", tok))
                    Toast.makeText(this@MainActivity, "PAT disalin", Toast.LENGTH_SHORT).show()
                }
            }
        }
        patRow.addView(ghTokenInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        patRow.addView(togglePatBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
        patRow.addView(copyPatBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(patRow, lpMatchWrap(0, 0, 0, 4))

        card.addView(TextView(this).apply {
            text = "Tersimpan lokal di perangkat (SharedPreferences), tidak dikirim ke mana pun selain api.github.com."
            textSize = 10f
            setTextColor(textMuted())
        }, lpMatchWrap(0, 0, 0, 12))

        // Action Buttons Row: Pull | Commit   ...   Simpan
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pullBtn = TextView(this).apply {
            text = "Pull"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            background = roundedBox(bgSubtle(), borderColor(), 999, 1)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                val cfg = GhConfig(ghOwnerInput.text.toString().trim(), ghRepoInput.text.toString().trim(), ghBranchInput.text.toString().trim(), ghTokenInput.text.toString().trim())
                saveGhConfig(cfg)
                ghModalOverlay.visibility = View.GONE
                pullFromGithub(cfg)
            }
        }
        val commitsBtn = TextView(this).apply {
            text = "Commit"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            background = roundedBox(bgSubtle(), borderColor(), 999, 1)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                val cfg = GhConfig(ghOwnerInput.text.toString().trim(), ghRepoInput.text.toString().trim(), ghBranchInput.text.toString().trim(), ghTokenInput.text.toString().trim())
                saveGhConfig(cfg)
                ghModalOverlay.visibility = View.GONE
                fetchRecentCommits(cfg)
            }
        }
        val saveCfgBtn = TextView(this).apply {
            text = "Simpan"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBox(accentBlue(), Color.TRANSPARENT, 999, 0)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnClickListener {
                val cfg = GhConfig(ghOwnerInput.text.toString().trim(), ghRepoInput.text.toString().trim(), ghBranchInput.text.toString().trim(), ghTokenInput.text.toString().trim())
                saveGhConfig(cfg)
                ghModalOverlay.visibility = View.GONE
                Toast.makeText(this@MainActivity, "Pengaturan GitHub disimpan", Toast.LENGTH_SHORT).show()
            }
        }
        val leftBtns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pullBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
            addView(commitsBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        btnRow.addView(leftBtns, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(saveCfgBtn)
        card.addView(btnRow, lpMatchWrap(0, 0, 0, 10))

        // Sync Folder HP (SAF ↔ IDE)
        val safSyncBtn = TextView(this).apply {
            text = "Sync Folder HP (SAF ↔ IDE)"
            textSize = 12f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            background = roundedBox(bgSubtle(), borderColor(), 999, 1)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                if (activeTreeUriStr.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Project ini belum terhubung ke folder HP (SAF)", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                ghModalOverlay.visibility = View.GONE
                syncFromSafAsync(showToast = true) { _ ->
                    syncAllFilesToSaf(activeTreeUriStr)
                }
            }
        }
        card.addView(safSyncBtn, lpMatchWrap(0, 0, 0, 8))

        // MCP AI Server (Cloudflare D1 Relay)
        val mcpDivider = View(this).apply {
            setBackgroundColor(borderColor())
        }
        card.addView(mcpDivider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            setMargins(0, dp(2), 0, dp(10))
        })
        card.addView(makeFieldLabel("MCP AI Relay", "(Cloudflare D1)"), lpMatchWrap(0, 0, 0, 6))
        mcpUrlInput = makeInput("https://kotlinrustide-mcp.xxx.workers.dev", mono = true)
        card.addView(mcpUrlInput, lpMatchWrap(0, 0, 0, 6))

        val mcpTokRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        var mcpTokVisible = false
        mcpTokenInput = makeInput("MCP_TOKEN rahasia", mono = true).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            typeface = monoFont
        }
        val toggleMcpTokBtn = TextView(this).apply {
            text = "Lihat"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textBody())
            background = roundedBox(if (isDark) Color.parseColor("#373E47") else Color.parseColor("#F1F5F9"), borderColor(), 8, 1)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            setOnClickListener {
                mcpTokVisible = !mcpTokVisible
                val sel = mcpTokenInput.selectionEnd.coerceAtLeast(0)
                mcpTokenInput.inputType = if (mcpTokVisible) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                mcpTokenInput.typeface = monoFont
                mcpTokenInput.setSelection(sel.coerceIn(0, mcpTokenInput.text.length))
                text = if (mcpTokVisible) "Tutup" else "Lihat"
            }
        }
        mcpTokRow.addView(mcpTokenInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        mcpTokRow.addView(toggleMcpTokBtn)
        card.addView(mcpTokRow, lpMatchWrap(0, 0, 0, 6))

        mcpDeviceNameInput = makeInput("Nama HP (misal: HP Utama / HP Kamera)")
        card.addView(mcpDeviceNameInput, lpMatchWrap(0, 0, 0, 6))

        mcpProjectIdInput = makeInput("ID Project Sync (misal: rumah-cam)", mono = true)
        card.addView(mcpProjectIdInput, lpMatchWrap(0, 0, 0, 4))

        mcpDeviceIdLabel = TextView(this).apply {
            text = "ID Perangkat: -"
            textSize = 10f
            typeface = monoFont
            setTextColor(textMuted())
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        card.addView(mcpDeviceIdLabel, lpMatchWrap(0, 0, 0, 4))

        mcpOnlineLabel = TextView(this).apply {
            text = "Online: -"
            textSize = 10f
            setTextColor(textMuted())
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        card.addView(mcpOnlineLabel, lpMatchWrap(0, 0, 0, 8))

        val mcpCtrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        mcpStatusLabel = TextView(this).apply {
            text = "Status: Nonaktif"
            textSize = 10.5f
            setTextColor(textMuted())
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        mcpToggleBtn = TextView(this).apply {
            text = "MCP: OFF"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary())
            background = roundedBox(bgSubtle(), borderColor(), 999, 1)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                val u = mcpUrlInput.text.toString().trim().trimEnd('/')
                val t = mcpTokenInput.text.toString().trim()
                val dName = mcpDeviceNameInput.text.toString().trim()
                val pId = mcpProjectIdInput.text.toString().trim()
                saveMcpConfig(u, t, dName, pId)
                if (mcpPollingActive) {
                    stopMcpPolling()
                    Toast.makeText(this@MainActivity, "MCP dimatikan", Toast.LENGTH_SHORT).show()
                } else {
                    if (u.isEmpty() || t.isEmpty()) {
                        Toast.makeText(this@MainActivity, "Isi Worker URL & MCP Token dulu", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    startMcpPolling()
                    Toast.makeText(this@MainActivity, "MCP diaktifkan", Toast.LENGTH_SHORT).show()
                }
            }
        }
        mcpCtrlRow.addView(mcpStatusLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        mcpCtrlRow.addView(mcpToggleBtn)
        card.addView(mcpCtrlRow, lpMatchWrap(0, 0, 0, 10))

        // Reset ke Template Bawaan
        val resetBtn = TextView(this).apply {
            text = "Reset ke Template Bawaan"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(dangerText())
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Reset Projek?")
                    .setMessage("Semua file lokal di projek ini akan dikembalikan ke template bawaan.")
                    .setPositiveButton("Reset") { _, _ ->
                        ghModalOverlay.visibility = View.GONE
                        resetProjectToTemplateDefault()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
        }
        card.addView(resetBtn, lpMatchWrap(0, 0, 0, 0))

        val modalScroll = MaxHeightScrollView(this, (resources.displayMetrics.heightPixels * 0.84f).toInt()).apply {
            isVerticalScrollBarEnabled = false
        }
        modalScroll.addView(card, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        ghModalOverlay.addView(modalScroll, FrameLayout.LayoutParams(
            dp(modalWidth),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))
        editorScreen.addView(ghModalOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
    }

    private data class McpConfig(
        val url: String,
        val token: String,
        val deviceId: String,
        val deviceName: String,
        val projectId: String
    )

    private fun getOrCreateMcpDeviceId(): String {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_MCP_DEVICE_ID, "")?.trim() ?: ""
        if (existing.isNotEmpty()) return existing
        val gen = "hp-" + java.util.UUID.randomUUID().toString().replace("-", "").take(8)
        prefs.edit().putString(KEY_MCP_DEVICE_ID, gen).apply()
        return gen
    }

    private fun normalizeSyncProjectId(raw: String): String {
        val cleaned = raw.trim().lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-')
        return if (cleaned.isNotEmpty()) cleaned else "default-project"
    }

    private fun loadMcpConfig(): McpConfig {
        val deviceId = getOrCreateMcpDeviceId()
        val defaultName = android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: "HP Android"
        val defaultProj = normalizeSyncProjectId(activeProjectName.ifBlank { activeTemplateId })
        val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_MCP_CONFIG, "{}") ?: "{}"
        return try {
            val o = JSONObject(raw)
            McpConfig(
                url = o.optString("url", "").trim().trimEnd('/'),
                token = SecureTokenStore.decrypt(o.optString("token", "")).trim(),
                deviceId = deviceId,
                deviceName = o.optString("deviceName", "").trim().ifEmpty { defaultName },
                projectId = o.optString("projectId", "").trim().ifEmpty { defaultProj }
            )
        } catch (_: Exception) {
            McpConfig("", "", deviceId, defaultName, defaultProj)
        }
    }

    private fun saveMcpConfig(url: String, token: String, deviceName: String = "", projectId: String = "") {
        val current = loadMcpConfig()
        val cleanUrl = url.trim().trimEnd('/')
        val cleanToken = token.trim()
        val cleanName = deviceName.trim().ifEmpty { current.deviceName }
        val cleanProj = normalizeSyncProjectId(projectId.ifBlank { current.projectId })
        val o = JSONObject().apply {
            put("url", cleanUrl)
            put("token", SecureTokenStore.encrypt(cleanToken))
            put("deviceName", cleanName)
            put("projectId", cleanProj)
        }
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_MCP_CONFIG, o.toString()).apply()
    }

    private fun refreshMcpUi() {
        if (!::mcpToggleBtn.isInitialized || !::mcpStatusLabel.isInitialized) return
        mcpStatusLabel.text = "Status: $mcpStatusText"
        if (::mcpOnlineLabel.isInitialized) {
            mcpOnlineLabel.text = "Online: $mcpOnlineText"
        }
        if (mcpPollingActive) {
            mcpToggleBtn.text = "MCP: ON"
            mcpToggleBtn.setTextColor(Color.WHITE)
            mcpToggleBtn.background = roundedBox(Color.parseColor("#059669"), Color.TRANSPARENT, 999, 0)
        } else {
            mcpToggleBtn.text = "MCP: OFF"
            mcpToggleBtn.setTextColor(textPrimary())
            mcpToggleBtn.background = roundedBox(bgSubtle(), borderColor(), 999, 1)
        }
    }

    private fun setMcpStatus(status: String) {
        mcpStatusText = status
        uiHandler.post { refreshMcpUi() }
    }

    private fun mcpHttpRequest(urlStr: String, method: String, token: String, bodyJson: String? = null): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("Authorization", "Bearer $token")
            if (bodyJson != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (bodyJson != null) {
                conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            code to resp
        } finally {
            conn.disconnect()
        }
    }

    private fun ensureFoldersForPath(path: String) {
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

    private fun persistAllFilesToSavedProject() {
        if (activeProjectId.isEmpty()) return
        synchronized(this) {
            val arr = loadProjects()
            val allPaths = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
            val newFilesObj = JSONObject()
            for (fp in allPaths) {
                newFilesObj.put(fp, NativeCore.nativeReadFile(fp))
            }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optString("id") == activeProjectId) {
                    obj.put("files", newFilesObj)
                    if (activeTreeUriStr.isNotEmpty()) obj.put("treeUri", activeTreeUriStr)
                    obj.put("updatedAt", System.currentTimeMillis())
                    saveProjects(arr)
                    return
                }
            }
        }
    }

    private fun isoNowUtc(): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return sdf.format(java.util.Date())
    }

    private fun saveMcpSnapshot(label: String, paths: List<String>): String {
        val existingSet = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.toSet()
        val uniquePaths = paths.map { it.trim().trimStart('/') }.filter { it.isNotEmpty() && !it.contains("..") }.distinct()
        val files = uniquePaths.map { p ->
            val existed = existingSet.contains(p)
            val content = if (existed) NativeCore.nativeReadFile(p) else ""
            McpSnapshotFile(p, content, existed)
        }
        return synchronized(mcpUndoSnapshots) {
            mcpSnapshotSeq++
            val snapId = "snap-${System.currentTimeMillis()}-$mcpSnapshotSeq"
            mcpUndoSnapshots.add(McpUndoSnapshot(snapId, label, isoNowUtc(), files))
            while (mcpUndoSnapshots.size > mcpMaxSnapshots) {
                mcpUndoSnapshots.removeAt(0)
            }
            snapId
        }
    }

    private fun applyMcpEditorUiRefresh(paths: List<String>) {
        uiHandler.post {
            for (p in paths) {
                dirtyPaths.remove(p)
                if (activePath == p && ::codeEditor.isInitialized) {
                    val refreshed = NativeCore.nativeReadFile(p)
                    suppressWatcher = true
                    codeEditor.setText(refreshed)
                    suppressWatcher = false
                    updateLineNumbers()
                    scheduleSyntaxHighlight()
                }
            }
            renderFileTree()
            renderTabs()
        }
    }

    private fun restoreMcpSnapshot(snap: McpUndoSnapshot): Pair<Boolean, String> {
        val restoredPaths = mutableListOf<String>()
        val deletedPaths = mutableListOf<String>()
        for (f in snap.files) {
            if (f.existed) {
                NativeCore.nativeCreateFile(f.path)
                val ok = NativeCore.nativeWriteFile(f.path, f.content)
                if (!ok) return false to "Gagal memulihkan file: ${f.path}"
                if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(f.path, f.content)
                restoredPaths.add(f.path)
            } else {
                NativeCore.nativeDeleteFile(f.path)
                if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(f.path)
                deletedPaths.add(f.path)
            }
        }
        persistAllFilesToSavedProject()
        uiHandler.post {
            for (p in deletedPaths) {
                dirtyPaths.remove(p)
                openTabs.remove(p)
            }
            for (p in restoredPaths) {
                dirtyPaths.remove(p)
                if (activePath == p && ::codeEditor.isInitialized) {
                    val c = NativeCore.nativeReadFile(p)
                    suppressWatcher = true
                    codeEditor.setText(c)
                    suppressWatcher = false
                    updateLineNumbers()
                    scheduleSyntaxHighlight()
                }
            }
            if (deletedPaths.contains(activePath)) {
                val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
                if (fallback != null) openFile(fallback)
            }
            renderFileTree()
            renderTabs()
        }
        val out = JSONObject()
            .put("ok", true)
            .put("snapshotId", snap.id)
            .put("label", snap.label)
            .put("restored", JSONArray(restoredPaths))
            .put("deleted", JSONArray(deletedPaths))
        return true to out.toString()
    }

    private fun deduplicateMcpLogLines(lines: List<String>): List<String> {
        val counts = LinkedHashMap<String, Int>()
        for (raw in lines) {
            val line = raw.trimEnd()
            if (line.isBlank()) continue
            counts[line] = (counts[line] ?: 0) + 1
        }
        return counts.entries.map { (line, count) ->
            if (count > 1) "[x$count] $line" else line
        }
    }

    private fun matchesMcpConsoleLevel(line: String, level: String): Boolean {
        if (level == "all") return true
        val m = Regex("^\\s*(?:\\[x\\d+\\]\\s*)?\\[([a-zA-Z]+)\\]").find(line)
            ?: return level == "log"
        val tag = m.groupValues[1].lowercase()
        return when (level) {
            "error" -> tag == "error" || tag == "err" || tag == "fatal"
            "warn" -> tag == "warn" || tag == "warning"
            "log" -> tag == "log" || tag == "info" || tag == "debug"
            else -> true
        }
    }

    private fun executeMcpTool(name: String, args: JSONObject): Pair<Boolean, String> {
        return try {
            when (name) {
                "get_project_info" -> {
                    val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                    val info = JSONObject()
                        .put("appName", activeProjectName)
                        .put("template", activeTemplateId)
                        .put("packageName", activePackageName)
                        .put("branch", activeBranch)
                        .put("activePath", activePath)
                        .put("fileCount", files.size)
                        .put("deviceId", loadMcpConfig().deviceId)
                        .put("deviceName", loadMcpConfig().deviceName)
                        .put("projectId", loadMcpConfig().projectId)
                        .put("onlineDevices", mcpOnlineText)
                    true to info.toString(2)
                }
                "export_snapshot" -> {
                    val paths = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                    val filesObj = JSONObject()
                    for (fp in paths) {
                        filesObj.put(fp, NativeCore.nativeReadFile(fp))
                    }
                    val snap = JSONObject()
                        .put("deviceId", loadMcpConfig().deviceId)
                        .put("deviceName", loadMcpConfig().deviceName)
                        .put("projectId", loadMcpConfig().projectId)
                        .put("fileCount", paths.size)
                        .put("files", filesObj)
                    true to snap.toString()
                }
                "import_snapshot" -> {
                    val filesObj = args.optJSONObject("files") ?: return false to "Parameter files kosong."
                    val mirrorDelete = args.optBoolean("mirrorDelete", false)
                    val incomingPaths = mutableSetOf<String>()
                    val keys = filesObj.keys()
                    var written = 0
                    while (keys.hasNext()) {
                        val path = keys.next().trim().trimStart('/')
                        if (path.isEmpty() || path.contains("..")) continue
                        val content = filesObj.optString(path, "")
                        NativeCore.nativeCreateFile(path)
                        if (NativeCore.nativeWriteFile(path, content)) {
                            incomingPaths.add(path)
                            written++
                            if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, content)
                        }
                    }
                    var deleted = 0
                    if (mirrorDelete) {
                        val existing = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                        for (ep in existing) {
                            if (ep !in incomingPaths) {
                                if (NativeCore.nativeDeleteFile(ep)) {
                                    deleted++
                                    if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(ep)
                                }
                            }
                        }
                    }
                    persistAllFilesToSavedProject()
                    uiHandler.post {
                        for (p in incomingPaths) {
                            ensureFoldersForPath(p)
                            dirtyPaths.remove(p)
                            if (activePath == p && ::codeEditor.isInitialized) {
                                suppressWatcher = true
                                codeEditor.setText(filesObj.optString(p, ""))
                                suppressWatcher = false
                                updateLineNumbers()
                                scheduleSyntaxHighlight()
                            }
                        }
                        if (mirrorDelete && activePath !in incomingPaths) {
                            val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
                            if (fallback != null) openFile(fallback)
                        }
                        renderTabs()
                        renderFileTree()
                    }
                    true to "Snapshot diterima: $written file ditulis, $deleted file dihapus."
                }
                "sync_saf" -> {
                    val dir = args.optString("direction", "push").trim().lowercase()
                    if (activeTreeUriStr.isEmpty()) {
                        false to "Belum ada folder SAF yang terhubung di project ini."
                    } else if (dir == "pull") {
                        val n = syncFromSafBlocking(activeTreeUriStr, showToast = false)
                        true to "Pull SAF selesai ($n perubahan)."
                    } else {
                        syncAllFilesToSaf(activeTreeUriStr)
                        true to "Push semua file ke folder SAF selesai."
                    }
                }
                "reset_to_template" -> {
                    uiHandler.post { resetProjectToTemplateDefault() }
                    true to "Reset ke template bawaan + sync SAF dijadwalkan untuk ${activeTemplateId}."
                }
                "list_files" -> {
                    val list = NativeCore.nativeGetFileList().trim()
                    true to if (list.isEmpty()) "(tidak ada file)" else list
                }
                "read_file_lines" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                    val content = NativeCore.nativeReadFile(path)
                    val lines = content.split('\n')
                    val total = lines.size
                    val startLine = args.optInt("start_line", 1).coerceIn(1, maxOf(1, total))
                    val endLine = args.optInt("end_line", minOf(total, startLine + 199)).coerceIn(startLine, maxOf(startLine, total))
                    val sb = StringBuilder()
                    sb.append("# ").append(path).append(" (baris ").append(startLine).append('-').append(endLine).append(" dari ").append(total).append(")\n")
                    for (ln in startLine..endLine) {
                        sb.append(ln).append(": ").append(lines[ln - 1]).append('\n')
                    }
                    true to sb.toString()
                }
                "get_file_outline" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                    val content = NativeCore.nativeReadFile(path)
                    val lines = content.split('\n')
                    val pattern = Regex("^\\s*(?:(?:private|public|internal|protected|override|suspend|export|async|static)\\s+)*(?:fun|class|interface|object|data\\s+class|fn|struct|enum|impl|function|const\\s+\\w+\\s*=\\s*(?:async\\s*)?\\(|let\\s+\\w+\\s*=\\s*(?:async\\s*)?\\(|<section\\b|<div\\s+id=|<script\\b|<style\\b|//\\s*===+)")
                    val sb = StringBuilder()
                    sb.append("# Outline ").append(path).append(" (total ").append(lines.size).append(" baris)\n")
                    var count = 0
                    for (i in lines.indices) {
                        val line = lines[i]
                        if (pattern.containsMatchIn(line)) {
                            sb.append("L").append(i + 1).append(": ").append(line.trim().take(110)).append('\n')
                            count++
                            if (count >= 250) {
                                sb.append("... (dipotong di 250 simbol)\n")
                                break
                            }
                        }
                    }
                    if (count == 0) sb.append("(tidak ada simbol utama terdeteksi — gunakan read_file_lines)")
                    true to sb.toString()
                }
                "patch_file", "edit_file" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    val oldText = args.optString("old_text", "")
                    val newText = args.optString("new_text", "")
                    val replaceAll = args.optBoolean("replace_all", false)
                    if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                    if (oldText.isEmpty()) return false to "old_text wajib diisi."
                    val content = NativeCore.nativeReadFile(path)
                    if (!content.contains(oldText)) return false to "old_text tidak ditemukan di $path."
                    var occurrences = 0
                    var searchIdx = 0
                    while (true) {
                        val found = content.indexOf(oldText, searchIdx)
                        if (found < 0) break
                        occurrences++
                        searchIdx = found + oldText.length
                    }
                    if (occurrences > 1 && !replaceAll) {
                        return false to "old_text cocok di $occurrences lokasi di $path. Tambahkan konteks baris lebih panjang atau set replace_all=true."
                    }
                    val updated = if (replaceAll) content.replace(oldText, newText) else content.replaceFirst(oldText, newText)
                    val snapshotId = saveMcpSnapshot("edit_file: $path", listOf(path))
                    val ok = NativeCore.nativeWriteFile(path, updated)
                    if (!ok) return false to "Gagal menulis perubahan ke $path."
                    persistAllFilesToSavedProject()
                    if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, updated)
                    uiHandler.post {
                        dirtyPaths.remove(path)
                        if (activePath == path && ::codeEditor.isInitialized) {
                            suppressWatcher = true
                            codeEditor.setText(updated)
                            suppressWatcher = false
                            updateLineNumbers()
                            scheduleSyntaxHighlight()
                        }
                        renderFileTree()
                        renderTabs()
                    }
                    val replacedCount = if (replaceAll) occurrences else 1
                    true to "Berhasil edit $path ($replacedCount bagian diganti, ${oldText.length} -> ${newText.length} chars)."
                }
                "replace_lines" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    val startLine = args.optInt("start_line", 0)
                    val endLine = args.optInt("end_line", 0)
                    val newContent = args.optString("new_content", "")
                    if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                    val lines = NativeCore.nativeReadFile(path).split('\n').toMutableList()
                    if (startLine < 1 || endLine < startLine || endLine > lines.size) {
                        return false to "Rentang baris tidak valid ($startLine-$endLine dari ${lines.size})."
                    }
                    val replacement = if (newContent.isEmpty()) emptyList() else newContent.split('\n')
                    for (i in endLine downTo startLine) lines.removeAt(i - 1)
                    lines.addAll(startLine - 1, replacement)
                    val updated = lines.joinToString("\n")
                    saveMcpSnapshot("replace_lines: $path", listOf(path))
                    val ok = NativeCore.nativeWriteFile(path, updated)
                    if (!ok) return false to "Gagal menulis ke $path."
                    persistAllFilesToSavedProject()
                    if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, updated)
                    uiHandler.post {
                        dirtyPaths.remove(path)
                        if (activePath == path && ::codeEditor.isInitialized) {
                            suppressWatcher = true
                            codeEditor.setText(updated)
                            suppressWatcher = false
                            updateLineNumbers()
                            scheduleSyntaxHighlight()
                        }
                        renderFileTree()
                        renderTabs()
                    }
                    true to "Baris $startLine-$endLine di $path diganti (${replacement.size} baris baru, total ${lines.size} baris)."
                }
                "insert_lines" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    val afterLine = args.optInt("after_line", 0)
                    val contentToInsert = args.optString("content", "")
                    if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                    val lines = NativeCore.nativeReadFile(path).split('\n').toMutableList()
                    val pos = afterLine.coerceIn(0, lines.size)
                    val toAdd = contentToInsert.split('\n')
                    lines.addAll(pos, toAdd)
                    val updated = lines.joinToString("\n")
                    saveMcpSnapshot("insert_lines: $path", listOf(path))
                    val ok = NativeCore.nativeWriteFile(path, updated)
                    if (!ok) return false to "Gagal menyisipkan baris ke $path."
                    persistAllFilesToSavedProject()
                    if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, updated)
                    uiHandler.post {
                        dirtyPaths.remove(path)
                        if (activePath == path && ::codeEditor.isInitialized) {
                            suppressWatcher = true
                            codeEditor.setText(updated)
                            suppressWatcher = false
                            updateLineNumbers()
                            scheduleSyntaxHighlight()
                        }
                        renderFileTree()
                        renderTabs()
                    }
                    true to "Berhasil menyisipkan ${toAdd.size} baris setelah baris $pos di $path (total ${lines.size} baris)."
                }
                "get_web_console" -> {
                    val limit = args.optInt("limit", 100).coerceIn(1, 300)
                    val clear = args.optBoolean("clear", false)
                    val rawLevel = args.optString("level", "all").trim().lowercase()
                    val level = if (rawLevel in listOf("all", "error", "warn", "log")) rawLevel else "all"
                    val deduplicate = args.optBoolean("deduplicate", true)
                    val allLogs = synchronized(mcpWebConsoleLogs) {
                        val copy = mcpWebConsoleLogs.toList()
                        if (clear) mcpWebConsoleLogs.clear()
                        copy
                    }
                    if (allLogs.isEmpty()) {
                        true to "(console preview kosong — buka Live Preview dulu atau jalankan open_preview)"
                    } else {
                        val filtered = if (level == "all") allLogs else allLogs.filter { matchesMcpConsoleLevel(it, level) }
                        val processed = if (deduplicate) deduplicateMcpLogLines(filtered) else filtered
                        val finalLines = processed.takeLast(limit)
                        if (finalLines.isEmpty()) {
                            true to "(tidak ada log dengan level \"$level\")"
                        } else {
                            true to finalLines.joinToString("\n")
                        }
                    }
                }
                "get_shader_log" -> {
                    val limit = args.optInt("limit", 100).coerceIn(1, 300)
                    val deduplicate = args.optBoolean("deduplicate", true)
                    val allLogs = synchronized(mcpShaderLogs) { mcpShaderLogs.toList() }
                    if (allLogs.isEmpty()) {
                        true to "(log shader kosong)"
                    } else {
                        val processed = (if (deduplicate) deduplicateMcpLogLines(allLogs) else allLogs).takeLast(limit)
                        val lineRx1 = Regex("\\b\\d+:(\\d+)\\s*:")
                        val lineRx2 = Regex("\\bline\\s+(\\d+)\\b", RegexOption.IGNORE_CASE)
                        val fileRx = Regex("([\\w./-]+\\.(?:glsl|vert|frag|comp|wgsl|shader|kt|js))", RegexOption.IGNORE_CASE)
                        val out = mutableListOf<String>()
                        val fileCache = mutableMapOf<String, List<String>>()
                        for (entry in processed) {
                            out.add(entry)
                            val errLine = lineRx1.find(entry)?.groupValues?.get(1)?.toIntOrNull()
                                ?: lineRx2.find(entry)?.groupValues?.get(1)?.toIntOrNull()
                                ?: 0
                            val fp = fileRx.find(entry)?.groupValues?.get(1) ?: ""
                            if (errLine > 0 && fp.isNotEmpty()) {
                                val srcLines = fileCache.getOrPut(fp) { NativeCore.nativeReadFile(fp).split('\n') }
                                if (errLine <= srcLines.size) {
                                    val from = (errLine - 3).coerceAtLeast(1)
                                    val to = (errLine + 3).coerceAtMost(srcLines.size)
                                    out.add("  --- $fp (baris $from-$to) ---")
                                    for (ln in from..to) {
                                        val marker = if (ln == errLine) ">> " else "   "
                                        out.add("$marker${ln.toString().padStart(4)} | ${srcLines[ln - 1]}")
                                    }
                                }
                            }
                        }
                        true to out.joinToString("\n")
                    }
                }
                "batch_edit" -> {
                    val edits = args.optJSONArray("edits")
                    if (edits == null || edits.length() == 0) {
                        return false to JSONObject().put("ok", false).put("error", "Parameter edits wajib berupa array tidak kosong.").toString()
                    }
                    val existingSet = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.toSet()
                    val simulated = LinkedHashMap<String, String>()
                    val touchedPaths = mutableListOf<String>()
                    // Fase 1: Validasi semua edit sebelum menulis satu byte pun
                    for (i in 0 until edits.length()) {
                        val item = edits.optJSONObject(i)
                            ?: return false to JSONObject().put("ok", false).put("index", i).put("path", "").put("error", "Item edits[$i] harus berupa objek.").toString()
                        val path = item.optString("path", "").trim().trimStart('/')
                        val oldText = item.optString("old_text", "")
                        val newText = item.optString("new_text", "")
                        val replaceAll = item.optBoolean("replace_all", false)
                        if (path.isEmpty() || path.contains("..")) {
                            return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "Path tidak valid.").toString()
                        }
                        if (oldText.isEmpty()) {
                            return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "old_text wajib diisi.").toString()
                        }
                        if (!simulated.containsKey(path)) {
                            if (!existingSet.contains(path)) {
                                return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "File tidak ditemukan: $path").toString()
                            }
                            simulated[path] = NativeCore.nativeReadFile(path)
                        }
                        val current = simulated[path] ?: ""
                        if (!current.contains(oldText)) {
                            return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "old_text tidak ditemukan di $path.").toString()
                        }
                        var occ = 0
                        var sIdx = 0
                        while (true) {
                            val found = current.indexOf(oldText, sIdx)
                            if (found < 0) break
                            occ++
                            sIdx = found + oldText.length
                        }
                        if (occ > 1 && !replaceAll) {
                            return false to JSONObject().put("ok", false).put("index", i).put("path", path).put("error", "old_text cocok di $occ lokasi di $path. Tambahkan konteks atau set replace_all=true.").toString()
                        }
                        simulated[path] = if (replaceAll) current.replace(oldText, newText) else current.replaceFirst(oldText, newText)
                        if (!touchedPaths.contains(path)) touchedPaths.add(path)
                    }
                    // Fase 2: Simpan 1 snapshot grup sebelum menulis
                    val snapshotId = saveMcpSnapshot("batch_edit: ${touchedPaths.size} file", touchedPaths)
                    // Fase 3: Tulis semua perubahan
                    for (p in touchedPaths) {
                        val updated = simulated[p] ?: continue
                        val ok = NativeCore.nativeWriteFile(p, updated)
                        if (!ok) {
                            return false to JSONObject().put("ok", false).put("path", p).put("error", "Gagal menulis ke $p").toString()
                        }
                        if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(p, updated)
                    }
                    persistAllFilesToSavedProject()
                    applyMcpEditorUiRefresh(touchedPaths)
                    val out = JSONObject()
                        .put("ok", true)
                        .put("modified", JSONArray(touchedPaths))
                        .put("snapshotId", snapshotId)
                    true to out.toString()
                }
                "list_snapshots" -> {
                    val arr = JSONArray()
                    synchronized(mcpUndoSnapshots) {
                        for (i in mcpUndoSnapshots.size - 1 downTo 0) {
                            val s = mcpUndoSnapshots[i]
                            val filesArr = JSONArray()
                            for (f in s.files) filesArr.put(f.path)
                            arr.put(
                                JSONObject()
                                    .put("id", s.id)
                                    .put("label", s.label)
                                    .put("timestamp", s.timestamp)
                                    .put("files", filesArr)
                            )
                        }
                    }
                    true to JSONObject().put("ok", true).put("snapshots", arr).toString()
                }
                "undo_last_edit" -> {
                    val lastSnap = synchronized(mcpUndoSnapshots) {
                        if (mcpUndoSnapshots.isEmpty()) null else mcpUndoSnapshots.removeAt(mcpUndoSnapshots.size - 1)
                    }
                    if (lastSnap == null) {
                        false to JSONObject().put("ok", false).put("error", "Tidak ada snapshot untuk di-undo.").toString()
                    } else {
                        restoreMcpSnapshot(lastSnap)
                    }
                }
                "restore_snapshot" -> {
                    val snapId = args.optString("snapshotId", "").trim()
                    if (snapId.isEmpty()) {
                        return false to JSONObject().put("ok", false).put("error", "Parameter snapshotId wajib diisi.").toString()
                    }
                    val targetSnap = synchronized(mcpUndoSnapshots) {
                        val idxSnap = mcpUndoSnapshots.indexOfFirst { it.id == snapId }
                        if (idxSnap < 0) null else mcpUndoSnapshots[idxSnap]
                    }
                    if (targetSnap == null) {
                        false to JSONObject().put("ok", false).put("error", "Snapshot tidak ditemukan: $snapId").toString()
                    } else {
                        restoreMcpSnapshot(targetSnap)
                    }
                }
                "open_preview" -> {
                    val reload = args.optBoolean("reload", true)
                    uiHandler.post {
                        if (::webPreviewModal.isInitialized && webPreviewModal.visibility == View.VISIBLE && reload) {
                            renderWebPreviewContent()
                        } else {
                            openWebLivePreview()
                        }
                    }
                    true to "Web Live Preview dibuka${if (reload) " & direload" else ""}."
                }
                "eval_preview_js" -> {
                    val code = args.optString("code", "").trim()
                    if (code.isEmpty()) return false to "Parameter code wajib diisi."
                    if (!::webPreviewView.isInitialized) return false to "Live Preview belum pernah dibuka. Jalankan open_preview dulu."
                    val latch = java.util.concurrent.CountDownLatch(1)
                    var evalResult = "undefined"
                    uiHandler.post {
                        try {
                            webPreviewView.evaluateJavascript(code) { res ->
                                evalResult = res ?: "undefined"
                                latch.countDown()
                            }
                        } catch (e: Exception) {
                            evalResult = "ERROR: ${e.message}"
                            latch.countDown()
                        }
                    }
                    val ok = latch.await(8, java.util.concurrent.TimeUnit.SECONDS)
                    if (!ok) false to "Timeout evaluasi JS di Live Preview." else true to evalResult
                }
                "get_file_hashes" -> {
                    val paths = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.sorted()
                    val hashes = JSONObject()
                    val md = java.security.MessageDigest.getInstance("SHA-256")
                    for (fp in paths) {
                        val bytes = NativeCore.nativeReadFile(fp).toByteArray(Charsets.UTF_8)
                        md.reset()
                        val digest = md.digest(bytes).joinToString("") { "%02x".format(it) }.take(16)
                        hashes.put(fp, digest)
                    }
                    val out = JSONObject()
                        .put("deviceId", loadMcpConfig().deviceId)
                        .put("deviceName", loadMcpConfig().deviceName)
                        .put("projectId", loadMcpConfig().projectId)
                        .put("fileCount", paths.size)
                        .put("hashes", hashes)
                    true to out.toString()
                }
                "read_file" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                    val content = NativeCore.nativeReadFile(path)
                    true to content
                }
                "write_file" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    val content = args.optString("content", "")
                    if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                    saveMcpSnapshot("write_file: $path", listOf(path))
                    NativeCore.nativeCreateFile(path)
                    val ok = NativeCore.nativeWriteFile(path, content)
                    if (!ok) return false to "Gagal menulis file: $path"
                    persistAllFilesToSavedProject()
                    if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, content)
                    uiHandler.post {
                        ensureFoldersForPath(path)
                        dirtyPaths.remove(path)
                        if (activePath == path && ::codeEditor.isInitialized) {
                            suppressWatcher = true
                            codeEditor.setText(content)
                            suppressWatcher = false
                            updateLineNumbers()
                            scheduleSyntaxHighlight()
                        }
                        renderFileTree()
                        renderTabs()
                    }
                    true to "File $path berhasil disimpan (${content.length} chars)."
                }
                "create_file" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    val content = args.optString("content", "")
                    if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                    NativeCore.nativeCreateFile(path)
                    NativeCore.nativeWriteFile(path, content)
                    persistAllFilesToSavedProject()
                    if (activeTreeUriStr.isNotEmpty()) syncSingleFileToSaf(path, content)
                    uiHandler.post {
                        ensureFoldersForPath(path)
                        renderFileTree()
                        renderTabs()
                    }
                    true to "File baru $path berhasil dibuat."
                }
                "delete_file" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    if (path.isEmpty() || path.contains("..")) return false to "Path tidak valid."
                    saveMcpSnapshot("delete_file: $path", listOf(path))
                    val ok = NativeCore.nativeDeleteFile(path)
                    if (ok) {
                        if (activeTreeUriStr.isNotEmpty()) deletePathFromSaf(path)
                        persistAllFilesToSavedProject()
                    }
                    uiHandler.post {
                        dirtyPaths.remove(path)
                        openTabs.remove(path)
                        if (activePath == path) {
                            val fallback = NativeCore.nativeGetFileList().lines().firstOrNull { it.isNotBlank() }
                            if (fallback != null) openFile(fallback)
                        }
                        renderTabs()
                        renderFileTree()
                    }
                    if (ok) true to "File $path dihapus." else false to "File $path gagal dihapus atau tidak ditemukan."
                }
                "rename_file" -> {
                    val oldPath = args.optString("old_path", "").trim().trimStart('/')
                    val newPath = args.optString("new_path", "").trim().trimStart('/')
                    if (oldPath.isEmpty() || newPath.isEmpty() || oldPath.contains("..") || newPath.contains("..")) {
                        return false to "Parameter old_path/new_path tidak valid."
                    }
                    if (!NativeCore.nativeGetFileList().lines().any { it == oldPath }) {
                        return false to "File sumber $oldPath tidak ditemukan."
                    }
                    val content = NativeCore.nativeReadFile(oldPath)
                    NativeCore.nativeWriteFile(newPath, content)
                    NativeCore.nativeDeleteFile(oldPath)
                    if (activeTreeUriStr.isNotEmpty()) {
                        deletePathFromSaf(oldPath)
                        syncSingleFileToSaf(newPath, content)
                    }
                    persistAllFilesToSavedProject()
                    uiHandler.post {
                        dirtyPaths.remove(oldPath)
                        val idx = openTabs.indexOf(oldPath)
                        if (idx >= 0) openTabs[idx] = newPath
                        if (activePath == oldPath) activePath = newPath
                        renderTabs()
                        renderFileTree()
                    }
                    true to "File berhasil diganti nama: $oldPath -> $newPath"
                }
                "create_folder" -> {
                    val folder = args.optString("path", "").trim().trim('/')
                    if (folder.isEmpty() || folder.contains("..")) {
                        return false to "Parameter path folder tidak valid."
                    }
                    val parts = folder.split('/').filter { it.isNotBlank() }
                    var acc = ""
                    for (seg in parts) {
                        acc = if (acc.isEmpty()) seg else "$acc/$seg"
                        projectFolders.add(acc)
                        expandedFolders.add(acc)
                    }
                    if (activeTreeUriStr.isNotEmpty()) {
                        Thread { SafSyncHelper.createFolder(this@MainActivity, activeTreeUriStr, folder) }.start()
                    }
                    persistAllFilesToSavedProject()
                    uiHandler.post { renderFileTree() }
                    true to "Folder $folder berhasil dibuat."
                }
                "get_file_diff" -> {
                    val path = args.optString("path", "").trim().trimStart('/')
                    val newContent = args.optString("new_content", "")
                    if (path.isEmpty() || path.contains("..")) {
                        return false to "Path tidak valid."
                    }
                    val oldLines = NativeCore.nativeReadFile(path).lines()
                    val newLines = newContent.lines()
                    val maxLen = maxOf(oldLines.size, newLines.size)
                    val sb = StringBuilder()
                    sb.append("--- a/").append(path).append("\n+++ b/").append(path).append('\n')
                    var changes = 0
                    for (i in 0 until maxLen) {
                        val o = oldLines.getOrNull(i)
                        val n = newLines.getOrNull(i)
                        if (o != n) {
                            if (o != null) sb.append('-').append(i + 1).append(": ").append(o).append('\n')
                            if (n != null) sb.append('+').append(i + 1).append(": ").append(n).append('\n')
                            changes++
                            if (changes >= 120) {
                                sb.append("... (diff dipotong di 120 perubahan)\n")
                                break
                            }
                        }
                    }
                    if (changes == 0) {
                        true to "Tidak ada perbedaan pada $path."
                    } else {
                        true to sb.toString().trimEnd()
                    }
                }
                "search_text" -> {
                    val q = args.optString("query", "")
                    if (q.isEmpty()) return false to "Parameter query kosong."
                    val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                    val hits = mutableListOf<String>()
                    for (fp in files) {
                        val content = NativeCore.nativeReadFile(fp)
                        val linesArr = content.lines()
                        for (idx in linesArr.indices) {
                            if (linesArr[idx].contains(q, ignoreCase = true)) {
                                hits.add("$fp:${idx + 1}: ${linesArr[idx].trim().take(120)}")
                                if (hits.size >= 60) break
                            }
                        }
                        if (hits.size >= 60) break
                    }
                    true to if (hits.isEmpty()) "Tidak ada hasil untuk: $q" else hits.joinToString("\n")
                }
                "trigger_build" -> {
                    val cfg = loadGhConfig()
                    if (cfg.token.isEmpty()) return false to "PAT GitHub belum diisi di pengaturan KotlinRustIde."
                    uiHandler.post { runGithubBuild() }
                    true to "Build GitHub Actions dimulai untuk ${cfg.owner}/${cfg.repo} (${cfg.branch})."
                }
                "get_build_status" -> {
                    val title = if (::buildTitleText.isInitialized) buildTitleText.text.toString() else ""
                    val log = if (::buildLogText.isInitialized) buildLogText.text.toString() else ""
                    val err = lastBuildErrorText
                    val sb = StringBuilder()
                    if (title.isNotBlank()) sb.append("Status: ").append(title).append("\n")
                    if (log.isNotBlank()) sb.append("\n").append(log)
                    if (err.isNotBlank()) sb.append("\n\nError terakhir:\n").append(err)
                    true to if (sb.isEmpty()) "Belum ada status build." else sb.toString().trim()
                }
                else -> false to "Tool tidak didukung di APK: $name"
            }
        } catch (e: Exception) {
            false to "Error eksekusi $name: ${e.message ?: "unknown"}"
        }
    }

    private fun startMcpPolling() {
        val cfg = loadMcpConfig()
        if (cfg.url.isEmpty() || cfg.token.isEmpty()) return
        stopMcpPolling()
        mcpPollingActive = true
        setMcpStatus("Menghubungkan...")

        val t = Thread {
            val baseUrl = cfg.url.trimEnd('/')
            val encToken = URLEncoder.encode(cfg.token, "UTF-8")
            val encDevId = URLEncoder.encode(cfg.deviceId, "UTF-8")
            val encDevName = URLEncoder.encode(cfg.deviceName, "UTF-8")
            val encProjId = URLEncoder.encode(cfg.projectId, "UTF-8")
            while (mcpPollingActive) {
                try {
                    val curFileCount = try { NativeCore.nativeGetFileList().lines().count { it.isNotBlank() } } catch (_: Throwable) { 0 }
                    val encErr = URLEncoder.encode(mcpLastError.take(200), "UTF-8")
                    val pollUrl = "$baseUrl/device/poll?token=$encToken&deviceId=$encDevId&deviceName=$encDevName&projectId=$encProjId&sinceSeq=$mcpLastSyncSeq&fileCount=$curFileCount&lastError=$encErr"
                    val (code, resp) = mcpHttpRequest(pollUrl, "GET", cfg.token)
                    if (!mcpPollingActive) break
                    if (code == 401) {
                        setMcpStatus("Token salah (401)")
                        mcpPollingActive = false
                        uiHandler.post { refreshMcpUi() }
                        break
                    }
                    if (code in 200..299) {
                        val obj = JSONObject(resp)
                        val devicesArr = obj.optJSONArray("onlineDevices")
                        if (devicesArr != null && devicesArr.length() > 0) {
                            val names = mutableListOf<String>()
                            for (i in 0 until devicesArr.length()) {
                                val d = devicesArr.optJSONObject(i) ?: continue
                                val dn = d.optString("name", d.optString("id", "HP"))
                                val fc = d.optInt("fileCount", 0)
                                val derr = d.optString("lastError", "").trim()
                                val tag = if (derr.isNotEmpty()) "$dn [$fc file, ERR]" else "$dn [$fc file]"
                                names.add(tag)
                            }
                            mcpOnlineText = "${names.size} HP (" + names.joinToString(", ") + ")"
                        } else {
                            mcpOnlineText = cfg.deviceName
                        }
                        val serverLatestSeq = obj.optLong("latestSeq", 0L)
                        if (mcpLastSyncSeq == 0L && serverLatestSeq > 0L) {
                            mcpLastSyncSeq = serverLatestSeq
                        }
                        val syncArr = obj.optJSONArray("syncEvents")
                        if (mcpLastSyncSeq > 0L && syncArr != null && syncArr.length() > 0) {
                            mcpLastActivityAt = System.currentTimeMillis()
                            var maxSeq = mcpLastSyncSeq
                            for (i in 0 until syncArr.length()) {
                                val ev = syncArr.optJSONObject(i) ?: continue
                                val seq = ev.optLong("seq", 0L)
                                if (seq > maxSeq) maxSeq = seq
                                val fromDev = ev.optString("sourceDeviceId", "")
                                if (fromDev == cfg.deviceId) continue
                                val evOp = ev.optString("op", "")
                                val evArgs = ev.optJSONObject("args") ?: JSONObject()
                                if (evOp.isNotEmpty()) {
                                    setMcpStatus("Sync: $evOp")
                                    executeMcpTool(evOp, evArgs)
                                }
                            }
                            mcpLastSyncSeq = maxSeq
                        }
                        setMcpStatus("Online · ${cfg.deviceName}")
                        val call = obj.optJSONObject("call")
                        if (call != null) {
                            val callId = call.optString("id", "")
                            val toolName = call.optString("name", "")
                            val toolArgs = call.optJSONObject("arguments") ?: JSONObject()
                            if (callId.isNotEmpty() && toolName.isNotEmpty()) {
                                mcpLastActivityAt = System.currentTimeMillis()
                                setMcpStatus("Menjalankan: $toolName")
                                val (ok, text) = executeMcpTool(toolName, toolArgs)
                                mcpLastError = if (!ok) "[$toolName] ${text.take(160)}" else ""
                                val payload = JSONObject()
                                    .put("id", callId)
                                    .put("ok", ok)
                                    .put("isError", !ok)
                                    .put("text", text)
                                    .put("deviceId", cfg.deviceId)
                                    .put("deviceName", cfg.deviceName)
                                    .put("projectId", cfg.projectId)
                                    .put("tool", toolName)
                                    .put("args", toolArgs)
                                    .toString()
                                mcpHttpRequest("$baseUrl/device/result?token=$encToken&deviceId=$encDevId&projectId=$encProjId", "POST", cfg.token, payload)
                                setMcpStatus("Online · ${cfg.deviceName}")
                            }
                        }
                    } else {
                        val errMsg = try { JSONObject(resp).optString("error", "").take(90) } catch (_: Exception) { "" }
                        mcpLastError = if (errMsg.isNotEmpty()) "HTTP $code: $errMsg" else "HTTP $code"
                        setMcpStatus(mcpLastError)
                    }
                } catch (e: Exception) {
                    if (mcpPollingActive) {
                        setMcpStatus("Putus, mencoba lagi...")
                    }
                }
                val idleMs = System.currentTimeMillis() - mcpLastActivityAt
                val nextDelayMs = when {
                    !mcpAppInForeground -> 12000L
                    idleMs < 30_000L -> 1500L
                    idleMs < 120_000L -> 4000L
                    else -> 10000L
                }
                try {
                    Thread.sleep(nextDelayMs)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        mcpPollThread = t
        t.start()
        refreshMcpUi()
    }

    private fun stopMcpPolling() {
        mcpPollingActive = false
        mcpOnlineText = "-"
        mcpLastSyncSeq = 0L
        try { mcpPollThread?.interrupt() } catch (_: Exception) {}
        mcpPollThread = null
        if (mcpStatusText != "Token salah (401)") {
            setMcpStatus("Nonaktif")
        }
    }

    private fun openGhModal() {
        val cfg = loadGhConfig()
        ghOwnerInput.setText(cfg.owner)
        ghRepoInput.setText(cfg.repo)
        ghBranchInput.setText(cfg.branch)
        ghTokenInput.setText(cfg.token)
        if (::mcpUrlInput.isInitialized && ::mcpTokenInput.isInitialized) {
            val mcp = loadMcpConfig()
            mcpUrlInput.setText(mcp.url)
            mcpTokenInput.setText(mcp.token)
            if (::mcpDeviceNameInput.isInitialized) mcpDeviceNameInput.setText(mcp.deviceName)
            if (::mcpProjectIdInput.isInitialized) mcpProjectIdInput.setText(mcp.projectId)
            if (::mcpDeviceIdLabel.isInitialized) mcpDeviceIdLabel.text = "ID Perangkat: ${mcp.deviceId}"
            refreshMcpUi()
        }
        ghModalOverlay.visibility = View.VISIBLE
        ghModalOverlay.bringToFront()
        ghModalOverlay.requestLayout()
    }

    private fun setBuildStatus(state: String, title: String) {
        buildTitleText.text = title
        val dotColor = when (state) {
            "running" -> "#F59E0B"
            "success" -> "#10B981"
            "error" -> "#F43F5E"
            else -> "#94A3B8"
        }
        buildStatusDot.background = roundedBox(Color.parseColor(dotColor), Color.TRANSPARENT, 999, 0)
    }

    private fun appendBuildLog(line: String) {
        val cur = buildLogText.text.toString()
        buildLogText.text = if (cur.isEmpty()) line else "$cur\n$line"
    }

    private fun ghApiCall(cfg: GhConfig, endpoint: String, method: String = "GET", bodyJson: String? = null): String {
        val url = URL("https://api.github.com$endpoint")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (cfg.token.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer ${cfg.token}")
            }
            if (bodyJson != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        if (bodyJson != null) {
            conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) {
            throw RuntimeException("GitHub API $code: ${resp.take(220)}")
        }
        return resp
    }

    private fun fetchRecentCommits(cfg: GhConfig) {
        if (cfg.token.isEmpty()) {
            openGhModal()
            Toast.makeText(this, "Isi PAT GitHub terlebih dahulu", Toast.LENGTH_SHORT).show()
            return
        }
        buildPanel.visibility = View.VISIBLE
        buildReleasesBtn.visibility = View.GONE
        buildCopyErrorBtn.visibility = View.GONE
        buildLogText.text = "Memuat riwayat commit ${cfg.owner}/${cfg.repo} (${cfg.branch})..."
        setBuildStatus("running", "Riwayat Commit")

        Thread {
            try {
                val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
                val raw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/commits?sha=$brEnc&per_page=10")
                val arr = JSONArray(raw)
                val sb = StringBuilder()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val sha = item.optString("sha").take(7)
                    val msg = item.optJSONObject("commit")?.optString("message")?.lines()?.firstOrNull() ?: ""
                    val date = item.optJSONObject("commit")?.optJSONObject("author")?.optString("date")?.take(16)?.replace('T', ' ') ?: ""
                    sb.append("$sha · $date\n  $msg\n\n")
                }
                val textOut = if (sb.isEmpty()) "Belum ada commit di branch ini." else sb.toString().trim()
                uiHandler.post {
                    setBuildStatus("success", "Commit (${arr.length()} terbaru)")
                    buildLogText.text = textOut
                }
            } catch (e: Exception) {
                val err = e.message ?: "Gagal memuat commit"
                uiHandler.post {
                    lastBuildErrorText = err
                    setBuildStatus("error", "Gagal Memuat Commit")
                    buildLogText.text = err
                    buildCopyErrorBtn.visibility = View.VISIBLE
                }
            }
        }.start()
    }

    private fun pullFromGithub(cfg: GhConfig) {
        if (cfg.token.isEmpty()) {
            openGhModal()
            Toast.makeText(this, "Isi PAT GitHub terlebih dahulu", Toast.LENGTH_SHORT).show()
            return
        }
        buildPanel.visibility = View.VISIBLE
        buildReleasesBtn.visibility = View.GONE
        buildCopyErrorBtn.visibility = View.GONE
        buildLogText.text = "Menarik file dari ${cfg.owner}/${cfg.repo} (${cfg.branch})..."
        setBuildStatus("running", "Pull dari GitHub...")

        Thread {
            try {
                val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
                val treeJson = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/trees/$brEnc?recursive=1"))
                val treeArr = treeJson.optJSONArray("tree") ?: JSONArray()
                val blobs = mutableListOf<String>()
                for (i in 0 until treeArr.length()) {
                    val obj = treeArr.optJSONObject(i) ?: continue
                    if (obj.optString("type") == "blob") {
                        val p = obj.optString("path")
                        if (!Regex("\\.(png|jpg|jpeg|gif|webp|ico|apk|aab|zip|so|jar|ttf|otf)$", RegexOption.IGNORE_CASE).containsMatchIn(p)) {
                            blobs.add(p)
                        }
                    }
                }
                var pulled = 0
                for (p in blobs.take(40)) {
                    try {
                        val cObj = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/contents/$p?ref=$brEnc"))
                        val b64 = cObj.optString("content").replace("\n", "")
                        if (b64.isNotEmpty()) {
                            val decoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                            NativeCore.nativeCreateFile(p)
                            NativeCore.nativeWriteFile(p, decoded)
                            pulled++
                        }
                    } catch (_: Exception) {}
                }
                uiHandler.post {
                    projectFolders.clear()
                    NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.forEach { fp ->
                        val parts = fp.split('/')
                        if (parts.size > 1) {
                            var acc = ""
                            for (k in 0 until parts.size - 1) {
                                acc = if (acc.isEmpty()) parts[k] else "$acc/${parts[k]}"
                                projectFolders.add(acc)
                                expandedFolders.add(acc)
                            }
                        }
                    }
                    setBuildStatus("success", "Pull Selesai ($pulled file)")
                    appendBuildLog("✓ $pulled file berhasil ditarik ke Rust Core.")
                    renderFileTree()
                    if (activePath.isNotBlank()) openFile(activePath)
                    if (activeTreeUriStr.isNotEmpty()) syncAllFilesToSaf(activeTreeUriStr)
                }
            } catch (e: Exception) {
                val err = e.message ?: "Gagal Pull"
                uiHandler.post {
                    lastBuildErrorText = err
                    setBuildStatus("error", "Pull Gagal")
                    buildLogText.text = err
                    buildCopyErrorBtn.visibility = View.VISIBLE
                }
            }
        }.start()
    }

    private fun simpleHash(str: String): String {
        var h = 5381L
        for (ch in str) {
            h = ((h shl 5) + h) xor ch.code.toLong()
        }
        return "${(h and 0xFFFFFFFFL).toString(36)}:${str.length}"
    }

    private fun loadSyncCache(): JSONObject {
        val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_GH_SYNC_CACHE, "{}") ?: "{}"
        return try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
    }

    private fun saveSyncCache(obj: JSONObject) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_GH_SYNC_CACHE, obj.toString()).apply()
    }

    private fun ensureBranchExists(cfg: GhConfig) {
        val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
        try {
            ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/ref/heads/$brEnc")
            return
        } catch (e: Exception) {
            if (!(e.message ?: "").contains("404")) throw e
        }
        uiHandler.post { appendBuildLog("Branch \"${cfg.branch}\" belum ada, membuat dari main...") }
        val baseRef = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/ref/heads/main"))
        val baseSha = baseRef.optJSONObject("object")?.optString("sha") ?: throw RuntimeException("Gagal membaca SHA main")
        val body = JSONObject().apply {
            put("ref", "refs/heads/${cfg.branch}")
            put("sha", baseSha)
        }
        ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/refs", "POST", body.toString())
        uiHandler.post { appendBuildLog("✓ Branch \"${cfg.branch}\" berhasil dibuat dari main") }
    }

    private fun pollLatestWorkflowRun(cfg: GhConfig, previousRunId: Long) {
        pollRunnable?.let { uiHandler.removeCallbacks(it) }
        var attempts = 0
        val tick = object : Runnable {
            override fun run() {
                attempts++
                Thread {
                    try {
                        val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
                        val raw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/runs?branch=$brEnc&per_page=1&_t=${System.currentTimeMillis()}")
                        val run = JSONObject(raw).optJSONArray("workflow_runs")?.optJSONObject(0)
                        val runId = run?.optLong("id", -1L) ?: -1L
                        if (run == null || (previousRunId > 0L && runId == previousRunId)) {
                            uiHandler.post {
                                setBuildStatus("running", "Menunggu run baru mulai...")
                                if (attempts < 40) uiHandler.postDelayed(this, 3500L)
                            }
                            return@Thread
                        }
                        val runNum = run.optInt("run_number", 0)
                        val status = run.optString("status")
                        val conclusion = run.optString("conclusion")
                        val htmlUrl = run.optString("html_url")

                        val jobsRaw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/runs/$runId/jobs")
                        val job = JSONObject(jobsRaw).optJSONArray("jobs")?.optJSONObject(0)
                        val steps = job?.optJSONArray("steps")
                        val logSb = StringBuilder("Run #$runNum — ${cfg.owner}/${cfg.repo} (${cfg.branch})")
                        if (steps != null) {
                            for (i in 0 until steps.length()) {
                                val s = steps.optJSONObject(i) ?: continue
                                val sc = s.optString("conclusion")
                                val ss = s.optString("status")
                                val icon = when {
                                    sc == "success" -> "✓"
                                    sc == "failure" -> "✗"
                                    ss == "in_progress" -> "…"
                                    else -> "·"
                                }
                                logSb.append("\n$icon ${s.optString("name")} (${if (sc.isNotEmpty()) sc else ss})")
                            }
                        }
                        val renderedLog = logSb.toString()

                        if (status == "completed") {
                            if (conclusion == "success") {
                                var apkUrl = ""
                                try {
                                    val rel = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/releases/latest?_t=${System.currentTimeMillis()}"))
                                    val assets = rel.optJSONArray("assets")
                                    if (assets != null) {
                                        for (k in 0 until assets.length()) {
                                            val a = assets.optJSONObject(k) ?: continue
                                            if (a.optString("name").lowercase().endsWith(".apk")) {
                                                apkUrl = a.optString("browser_download_url")
                                                break
                                            }
                                        }
                                    }
                                } catch (_: Exception) {}
                                uiHandler.post {
                                    setBuildStatus("success", "Build APK Selesai!")
                                    buildLogText.text = renderedLog + "\n\n🎉 Build sukses!" + if (apkUrl.isNotEmpty()) " Klik \"Download APK\" di atas." else " Klik \"Releases\" untuk unduh APK."
                                    if (apkUrl.isNotEmpty()) {
                                        lastReleaseApkUrl = apkUrl
                                        val safeName = activeProjectName.replace(Regex("[^a-zA-Z0-9_-]"), "").ifBlank { releaseFolderForTemplate(activeTemplateId) }
                                        lastReleaseApkName = "$safeName-r$runNum.apk"
                                        buildDownloadApkBtn.visibility = View.VISIBLE
                                        downloadApkToFolder(apkUrl, releaseFolderForTemplate(activeTemplateId), lastReleaseApkName)
                                    }
                                }
                            } else {
                                uiHandler.post {
                                    setBuildStatus("error", "Build Gagal ($conclusion)")
                                    buildLogText.text = renderedLog
                                    lastBuildErrorText = "GitHub Actions ${cfg.owner}/${cfg.repo} Run #$runNum gagal ($conclusion):\n$renderedLog\nLink: $htmlUrl"
                                    buildCopyErrorBtn.visibility = View.VISIBLE
                                }
                            }
                            return@Thread
                        }

                        uiHandler.post {
                            setBuildStatus("running", "Build berjalan ($status)...")
                            buildLogText.text = renderedLog
                            if (attempts < 90) uiHandler.postDelayed(this, 4000L)
                        }
                    } catch (e: Exception) {
                        val msg = e.message ?: "Polling gagal"
                        uiHandler.post {
                            if (attempts < 90) {
                                uiHandler.postDelayed(this, 5000L)
                            } else {
                                setBuildStatus("error", "Polling Gagal")
                                appendBuildLog("✗ $msg")
                            }
                        }
                    }
                }.start()
            }
        }
        pollRunnable = tick
        uiHandler.postDelayed(tick, 2000L)
    }

    private fun runGithubBuild() {
        val cfg = loadGhConfig()
        if (cfg.token.isEmpty()) {
            openGhModal()
            Toast.makeText(this, "Isi PAT GitHub untuk Build APK", Toast.LENGTH_SHORT).show()
            return
        }
        pollRunnable?.let { uiHandler.removeCallbacks(it) }
        saveCurrentFile(silent = true)
        lastReleaseApkUrl = ""
        buildPanel.visibility = View.VISIBLE
        buildPanel.bringToFront()
        buildDownloadApkBtn.visibility = View.GONE
        buildReleasesBtn.visibility = View.VISIBLE
        buildCopyErrorBtn.visibility = View.GONE
        buildLogText.text = "Menyinkronkan file ke ${cfg.owner}/${cfg.repo} (${cfg.branch})..."
        setBuildStatus("running", "Menyinkronkan ke GitHub...")

        Thread {
            try {
                if (activeTreeUriStr.isNotEmpty()) {
                    val pulledFromSaf = syncFromSafBlocking(activeTreeUriStr, showToast = false)
                    if (pulledFromSaf > 0) {
                        uiHandler.post {
                            buildLogText.text = "$pulledFromSaf file diperbarui dari folder HP, lanjut push ke ${cfg.owner}/${cfg.repo} (${cfg.branch})..."
                        }
                    }
                }
                ensureBranchExists(cfg)
                val brEnc = URLEncoder.encode(cfg.branch, "UTF-8")
                val prevRunId = try {
                    val prevRaw = ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/runs?branch=$brEnc&per_page=1&_t=${System.currentTimeMillis()}")
                    JSONObject(prevRaw).optJSONArray("workflow_runs")?.optJSONObject(0)?.optLong("id", -1L) ?: -1L
                } catch (_: Exception) { -1L }

                val allCache = loadSyncCache()
                val repoKey = "${cfg.owner}/${cfg.repo}@${cfg.branch}"
                val repoCache = allCache.optJSONObject(repoKey) ?: JSONObject()

                val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                val changedEntries = mutableListOf<Triple<String, String, String>>()
                var skipped = 0
                for (fp in files) {
                    val content = NativeCore.nativeReadFile(fp)
                    val hash = simpleHash(content)
                    val cachedObj = repoCache.optJSONObject(fp)
                    if (cachedObj != null && cachedObj.optString("hash") == hash) {
                        skipped++
                        continue
                    }
                    changedEntries.add(Triple(fp, content, hash))
                }

                var pushed = 0
                if (changedEntries.isNotEmpty()) {
                    uiHandler.post {
                        appendBuildLog("⚡ Git Trees API: ${changedEntries.size} diubah, $skipped di-skip (cache)")
                    }
                    val refObj = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/ref/heads/$brEnc"))
                    val baseCommitSha = refObj.getJSONObject("object").getString("sha")
                    val commitObj = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/commits/$baseCommitSha"))
                    val baseTreeSha = commitObj.getJSONObject("tree").getString("sha")

                    val treeArr = JSONArray()
                    val pendingHashes = mutableListOf<Triple<String, String, String>>()
                    for ((fp, content, hash) in changedEntries) {
                        val blobBody = JSONObject().apply {
                            put("content", content)
                            put("encoding", "utf-8")
                        }
                        val blobResp = JSONObject(ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/blobs", "POST", blobBody.toString()))
                        val blobSha = blobResp.getString("sha")
                        treeArr.put(JSONObject().apply {
                            put("path", fp)
                            put("mode", "100644")
                            put("type", "blob")
                            put("sha", blobSha)
                        })
                        pendingHashes.add(Triple(fp, hash, blobSha))
                        pushed++
                    }

                    val treeBody = JSONObject().apply {
                        put("base_tree", baseTreeSha)
                        put("tree", treeArr)
                    }
                    val newTreeSha = JSONObject(
                        ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/trees", "POST", treeBody.toString())
                    ).getString("sha")

                    val newCommitBody = JSONObject().apply {
                        put("message", "chore: sync $pushed file(s) from NativeIDE")
                        put("tree", newTreeSha)
                        put("parents", JSONArray().put(baseCommitSha))
                    }
                    val newCommitSha = JSONObject(
                        ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/commits", "POST", newCommitBody.toString())
                    ).getString("sha")

                    val updateRefBody = JSONObject().put("sha", newCommitSha)
                    ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/git/refs/heads/$brEnc", "PATCH", updateRefBody.toString())

                    for ((fp, hash, blobSha) in pendingHashes) {
                        repoCache.put(fp, JSONObject().apply {
                            put("hash", hash)
                            put("sha", blobSha)
                        })
                    }
                    allCache.put(repoKey, repoCache)
                    saveSyncCache(allCache)
                    uiHandler.post {
                        appendBuildLog("✓ 1 commit atomik terkirim (${newCommitSha.take(7)}): $pushed file, $skipped di-skip")
                        setBuildStatus("running", "Memicu workflow GitHub Actions...")
                    }
                } else {
                    uiHandler.post {
                        appendBuildLog("📦 Semua file up-to-date (0 berubah, $skipped di-skip cache)")
                        setBuildStatus("running", "Memicu workflow GitHub Actions...")
                    }
                }
                var dispatchOk = false
                try {
                    val dispatchBody = JSONObject().put("ref", cfg.branch).toString()
                    ghApiCall(cfg, "/repos/${cfg.owner}/${cfg.repo}/actions/workflows/build-apk.yml/dispatches", "POST", dispatchBody)
                    dispatchOk = true
                    uiHandler.post { appendBuildLog("🚀 Workflow build-apk.yml dipicu (${cfg.branch})") }
                } catch (de: Exception) {
                    val dMsg = de.message ?: "gagal dispatch"
                    uiHandler.post { appendBuildLog("⚠ Dispatch gagal: $dMsg") }
                }
                uiHandler.post {
                    setBuildStatus("running", if (dispatchOk) "Menunggu workflow berjalan..." else "Cek run terakhir...")
                }
                pollLatestWorkflowRun(cfg, if (dispatchOk || pushed > 0) prevRunId else -1L)
            } catch (e: Exception) {
                val err = e.message ?: "Gagal Build/Sync"
                uiHandler.post {
                    lastBuildErrorText = err
                    setBuildStatus("error", "Sync/Build Gagal")
                    appendBuildLog("✗ $err")
                    buildCopyErrorBtn.visibility = View.VISIBLE
                }
            }
        }.start()
    }

    // ==================== NATIVE SYNTAX HIGHLIGHTING (GitHub Light / Dark Dimmed) ====================

    private fun scheduleSyntaxHighlight() {
        highlightRunnable?.let { uiHandler.removeCallbacks(it) }
        val r = Runnable { applySyntaxHighlight() }
        highlightRunnable = r
        uiHandler.postDelayed(r, 180L)
    }

    private fun applySyntaxHighlight() {
        if (!::codeEditor.isInitialized) return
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

    private fun resetProjectToTemplateDefault() {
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

    private fun releaseFolderForTemplate(tplId: String): String {
        return when (tplId) {
            "kotlin" -> "Kotlin"
            "flutter" -> "Flutter"
            "rust" -> "Rust"
            "web", "webviewide" -> "Web"
            "kotlinrustide" -> "NativeIDE"
            else -> "Web"
        }
    }

    private fun downloadApkToFolder(apkUrl: String, subFolder: String, fileName: String) {
        try {
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val req = DownloadManager.Request(Uri.parse(apkUrl)).apply {
                setTitle(fileName)
                setDescription("Mengunduh APK ke Download/$subFolder/")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$subFolder/$fileName")
                setMimeType("application/vnd.android.package-archive")
            }
            dm.enqueue(req)
            Toast.makeText(this, "Mengunduh ke Download/$subFolder/$fileName", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)))
            } catch (_: Exception) {
                Toast.makeText(this, apkUrl, Toast.LENGTH_SHORT).show()
            }
        }
    }


    private fun shouldSkipSafPath(relPath: String): Boolean {
        val parts = relPath.split('/')
        for (p in parts) {
            if (p == ".git" || p == "build" || p == "target" || p == ".gradle" || p == "node_modules") return true
        }
        val lower = relPath.lowercase()
        val binExts = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".ttf", ".otf", ".so", ".apk", ".jar", ".zip", ".ico", ".pdf", ".class", ".dex")
        return binExts.any { lower.endsWith(it) }
    }

    private fun syncFromSafBlocking(treeUriStr: String, showToast: Boolean = false): Int {
        if (treeUriStr.isEmpty() || isSyncingFromSaf) return 0
        isSyncingFromSaf = true
        var changedCount = 0
        val changedPaths = mutableListOf<String>()
        val deletedPaths = mutableListOf<String>()
        val seenInSaf = mutableSetOf<String>()
        val seenBinaryInSaf = mutableSetOf<String>()
        val discoveredFolders = mutableSetOf<String>()
        var rootQueried = false
        try {
            val treeUri = Uri.parse(treeUriStr)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val existingSet = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }.toSet()

            fun walk(parentUri: Uri, prefix: String) {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri,
                    DocumentsContract.getDocumentId(parentUri)
                )
                contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                    ),
                    null, null, null
                )?.use { c ->
                    if (prefix.isEmpty()) rootQueried = true
                    while (c.moveToNext()) {
                        val childId = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        val mime = c.getString(2) ?: ""
                        val size = if (c.isNull(3)) -1L else c.getLong(3)
                        val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        if (shouldSkipSafPath(relPath)) {
                            val lower = relPath.lowercase()
                            val isWebAsset = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico", ".ttf", ".otf", ".woff", ".woff2", ".wasm", ".mp3", ".wav", ".ogg").any { lower.endsWith(it) }
                            val inIgnoredDir = relPath.split('/').any { it == ".git" || it == "build" || it == "target" || it == ".gradle" || it == "node_modules" }
                            if (isWebAsset && !inIgnoredDir && size in 0..(10L * 1024L * 1024L)) {
                                seenBinaryInSaf.add(relPath)
                                try {
                                    val dest = File(webStaticDir(), relPath)
                                    dest.parentFile?.mkdirs()
                                    if (!dest.exists() || dest.length() != size) {
                                        contentResolver.openInputStream(childUri)?.use { input ->
                                            dest.outputStream().use { out -> input.copyTo(out) }
                                        }
                                    }
                                } catch (_: Exception) {}
                            }
                            continue
                        }
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            discoveredFolders.add(relPath)
                            walk(childUri, relPath)
                        } else {
                            seenInSaf.add(relPath)
                            if (size > 2L * 1024L * 1024L) continue
                            val text = try {
                                contentResolver.openInputStream(childUri)?.use { input ->
                                    val bytes = input.readBytes()
                                    if (bytes.size > 2 * 1024 * 1024) return@use null
                                    String(bytes, Charsets.UTF_8)
                                }
                            } catch (_: Exception) {
                                null
                            } ?: continue
                            val current = if (existingSet.contains(relPath)) NativeCore.nativeReadFile(relPath) else null
                            if (current == null || current != text) {
                                NativeCore.nativeWriteFile(relPath, text)
                                val parts = relPath.split('/')
                                if (parts.size > 1) {
                                    var acc = ""
                                    for (i in 0 until parts.size - 1) {
                                        acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                                        discoveredFolders.add(acc)
                                    }
                                }
                                changedPaths.add(relPath)
                                changedCount++
                            }
                        }
                    }
                }
            }

            walk(rootUri, "")

            if (rootQueried) {
                try {
                    val sDir = webStaticDir()
                    sDir.walkBottomUp().forEach { f ->
                        if (f.isFile) {
                            val rel = f.relativeTo(sDir).path.replace('\\', '/')
                            if (!seenBinaryInSaf.contains(rel)) {
                                f.delete()
                            }
                        } else if (f != sDir && f.listFiles()?.isEmpty() == true) {
                            f.delete()
                        }
                    }
                } catch (_: Exception) {}
                if (seenInSaf.isNotEmpty()) {
                    for (fp in existingSet) {
                        if (!shouldSkipSafPath(fp) && !seenInSaf.contains(fp)) {
                            if (NativeCore.nativeDeleteFile(fp)) {
                                deletedPaths.add(fp)
                                changedCount++
                            }
                        }
                    }
                }
            }

            if (changedCount > 0) {
                persistAllFilesToSavedProject()
                if (activeTemplateId == "web") {
                    try { NativeCore.nativeTriggerReload() } catch (_: Throwable) {}
                }
                val delCount = deletedPaths.size
                uiHandler.post {
                    try {
                        for (dp in deletedPaths) {
                            dirtyPaths.remove(dp)
                            openTabs.remove(dp)
                        }
                        projectFolders.clear()
                        projectFolders.addAll(discoveredFolders)
                        val remaining = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
                        for (rp in remaining) {
                            val parts = rp.split('/')
                            if (parts.size > 1) {
                                var acc = ""
                                for (i in 0 until parts.size - 1) {
                                    acc = if (acc.isEmpty()) parts[i] else "$acc/${parts[i]}"
                                    projectFolders.add(acc)
                                }
                            }
                        }
                        if (deletedPaths.contains(activePath)) {
                            val fallback = remaining.firstOrNull()
                            if (fallback != null) {
                                openFile(fallback)
                            } else {
                                activePath = ""
                                if (this::codeEditor.isInitialized) {
                                    suppressWatcher = true
                                    codeEditor.setText("")
                                    suppressWatcher = false
                                    updateLineNumbers()
                                }
                            }
                        } else if (activePath.isNotEmpty() && changedPaths.contains(activePath) && this::codeEditor.isInitialized) {
                            val updated = NativeCore.nativeReadFile(activePath)
                            val sel = codeEditor.selectionStart.coerceIn(0, updated.length)
                            suppressWatcher = true
                            codeEditor.setText(updated)
                            codeEditor.setSelection(sel)
                            suppressWatcher = false
                            updateLineNumbers()
                            scheduleSyntaxHighlight()
                        }
                        renderFileTree()
                        renderTabs()
                        val msg = if (delCount > 0) {
                            "Sync folder HP: $changedCount berubah ($delCount dihapus)"
                        } else {
                            "Sync folder HP: $changedCount file diperbarui"
                        }
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                    }
                }
            } else if (showToast) {
                uiHandler.post {
                    Toast.makeText(this@MainActivity, "Folder HP sudah sinkron (tidak ada perubahan luar)", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {
            if (showToast) {
                uiHandler.post {
                    Toast.makeText(this@MainActivity, "Gagal sync SAF: " + (e.message ?: "error"), Toast.LENGTH_SHORT).show()
                }
            }
        } finally {
            isSyncingFromSaf = false
        }
        return changedCount
    }

    private fun syncFromSafAsync(showToast: Boolean = false, onDone: ((Int) -> Unit)? = null) {
        val uri = activeTreeUriStr
        if (uri.isEmpty()) {
            onDone?.invoke(0)
            return
        }
        Thread {
            val n = syncFromSafBlocking(uri, showToast)
            if (onDone != null) {
                uiHandler.post { onDone(n) }
            }
        }.start()
    }


    private fun createSafFileExact(parentUri: Uri, fileName: String): Uri? {
        // Wajib "application/octet-stream" agar Android SAF tidak menambahkan ekstensi ".txt"
        val created = DocumentsContract.createDocument(
            contentResolver, parentUri, "application/octet-stream", fileName
        ) ?: return null
        return try {
            var actualName: String? = null
            contentResolver.query(
                created,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) actualName = c.getString(0)
            }
            if (actualName != null && actualName != fileName) {
                DocumentsContract.renameDocument(contentResolver, created, fileName) ?: created
            } else {
                created
            }
        } catch (_: Exception) {
            created
        }
    }

    private fun syncAllFilesToSaf(treeUriStr: String) {
        if (treeUriStr.isEmpty()) return
        val files = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
        if (files.isEmpty()) return
        val snapshot = files.map { it to NativeCore.nativeReadFile(it) }
        Thread {
            var synced = 0
            try {
                val treeUri = Uri.parse(treeUriStr)
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)

                fun findChild(parentUri: Uri, name: String): Uri? {
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                        treeUri,
                        DocumentsContract.getDocumentId(parentUri)
                    )
                    contentResolver.query(
                        childrenUri,
                        arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                        null, null, null
                    )?.use { c ->
                        while (c.moveToNext()) {
                            if (c.getString(1) == name) {
                                return DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0))
                            }
                        }
                    }
                    return null
                }

                for ((relPath, content) in snapshot) {
                    val parts = relPath.split('/').filter { it.isNotBlank() }
                    if (parts.isEmpty()) continue
                    var parentUri = rootDocUri
                    var ok = true
                    for (i in 0 until parts.size - 1) {
                        val dirName = parts[i]
                        val existingDir = findChild(parentUri, dirName)
                        parentUri = existingDir ?: DocumentsContract.createDocument(
                            contentResolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, dirName
                        ) ?: run { ok = false; break; parentUri }
                        if (!ok) break
                    }
                    if (!ok) continue
                    val fileName = parts.last()
                    val existingFile = findChild(parentUri, fileName)
                    val targetUri = existingFile ?: createSafFileExact(parentUri, fileName) ?: continue
                    contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                    synced++
                }
            } catch (_: Exception) {}
            val done = synced
            uiHandler.post {
                if (done > 0) {
                    Toast.makeText(this, "✓ $done file tersimpan ke folder pilihan", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun syncSingleFileToSaf(relPath: String, content: String) {
        val treeUriStr = activeTreeUriStr
        if (treeUriStr.isEmpty()) return
        Thread {
            try {
                val treeUri = Uri.parse(treeUriStr)
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                var parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                val parts = relPath.split('/').filter { it.isNotBlank() }
                if (parts.isEmpty()) return@Thread

                fun findChild(parentUri: Uri, name: String): Pair<Uri, String>? {
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                        treeUri,
                        DocumentsContract.getDocumentId(parentUri)
                    )
                    contentResolver.query(
                        childrenUri,
                        arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
                        null, null, null
                    )?.use { c ->
                        while (c.moveToNext()) {
                            if (c.getString(1) == name) {
                                return Pair(DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0)), c.getString(2))
                            }
                        }
                    }
                    return null
                }

                for (i in 0 until parts.size - 1) {
                    val dirName = parts[i]
                    val found = findChild(parentDocUri, dirName)
                    parentDocUri = if (found != null) {
                        found.first
                    } else {
                        DocumentsContract.createDocument(contentResolver, parentDocUri, DocumentsContract.Document.MIME_TYPE_DIR, dirName) ?: return@Thread
                    }
                }
                val fileName = parts.last()
                val existing = findChild(parentDocUri, fileName)
                val targetUri = existing?.first ?: createSafFileExact(parentDocUri, fileName) ?: return@Thread
                contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun deletePathFromSaf(relPath: String) {
        val treeUriStr = activeTreeUriStr
        if (treeUriStr.isEmpty()) return
        Thread {
            SafSyncHelper.deletePath(this@MainActivity, treeUriStr, relPath)
        }.start()
    }

    private fun showWebPreviewControls() {
        if (!::webPreviewBackBtn.isInitialized) return
        uiHandler.removeCallbacks(webPreviewAutoHideRunnable)
        webPreviewBackBtn.animate().cancel()
        webPreviewBackBtn.alpha = 1f
        webPreviewBackBtn.visibility = View.VISIBLE
        if (::webPreviewReloadBtn.isInitialized) {
            webPreviewReloadBtn.alpha = 1f
            webPreviewReloadBtn.visibility = View.VISIBLE
        }
    }

    private fun closeWebLivePreview() {
        uiHandler.removeCallbacks(webPreviewAutoHideRunnable)
        if (::webPreviewModal.isInitialized) {
            webPreviewModal.visibility = View.GONE
        }
        try { NativeCore.nativeStopServer() } catch (_: Throwable) {}
    }

    private fun launchWebFileChooser(
        filePathCallback: android.webkit.ValueCallback<Array<Uri>>?,
        fileChooserParams: android.webkit.WebChromeClient.FileChooserParams?
    ): Boolean {
        pendingWebFileCallback?.onReceiveValue(null)
        pendingWebFileCallback = filePathCallback
        return try {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                val accepts = fileChooserParams?.acceptTypes
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() && it != "*/*" }
                    ?: emptyList()
                type = if (accepts.size == 1 && accepts[0].contains("/")) accepts[0] else "*/*"
                if (accepts.size > 1) {
                    val mimeList = accepts.filter { it.contains("/") }.toTypedArray()
                    if (mimeList.isNotEmpty()) putExtra(Intent.EXTRA_MIME_TYPES, mimeList)
                }
                if (fileChooserParams?.mode == android.webkit.WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }
            startActivityForResult(Intent.createChooser(intent, "Pilih file / dokumen"), REQ_WEB_FILE_CHOOSER)
            true
        } catch (_: Exception) {
            pendingWebFileCallback?.onReceiveValue(null)
            pendingWebFileCallback = null
            Toast.makeText(this, "Gagal membuka pemilih file.", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun buildWebPreviewModal() {
        webPreviewModal = FrameLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            elevation = dp(24).toFloat()
            visibility = View.GONE
            isClickable = true
            isFocusable = true
        }

        // Full-screen edge-to-edge WebView (tanpa card / tanpa header fixed)
        webPreviewView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.setGeolocationEnabled(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            try {
                android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            } catch (_: Exception) {}
            setDownloadListener { url, _, _, _, _ ->
                if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Tidak bisa membuka unduhan.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val hook = """
                        (function(){
                          if (window.__ideNetHooked) return;
                          window.__ideNetHooked = true;
                          function report(name, method, status, type, size, ms){
                            try {
                              console.log("__IDE_NET__:" + JSON.stringify({
                                name: String(name || "").split("/").pop() || String(name || ""),
                                method: String(method || "GET").toUpperCase(),
                                status: status || 0,
                                type: String(type || "fetch"),
                                size: size || 0,
                                ms: Math.round(ms || 0)
                              }));
                            } catch(_){}
                          }
                          var origFetch = window.fetch;
                          if (origFetch) {
                            window.fetch = function(input, init){
                              var url = (typeof input === "string") ? input : (input && input.url) || "";
                              var method = (init && init.method) || (input && input.method) || "GET";
                              var t0 = performance.now();
                              return origFetch.apply(this, arguments).then(function(res){
                                var ct = (res.headers && res.headers.get("content-type")) || "";
                                var tp = ct.indexOf("json") >= 0 ? "json" : (ct.indexOf("html") >= 0 ? "html" : (ct.indexOf("javascript") >= 0 ? "js" : (ct.indexOf("css") >= 0 ? "css" : "fetch")));
                                var cl = parseInt((res.headers && res.headers.get("content-length")) || "0", 10) || 0;
                                report(url, method, res.status, tp, cl, performance.now() - t0);
                                return res;
                              }).catch(function(err){
                                report(url, method, 0, "err", 0, performance.now() - t0);
                                throw err;
                              });
                            };
                          }
                          var origOpen = XMLHttpRequest.prototype.open;
                          var origSend = XMLHttpRequest.prototype.send;
                          XMLHttpRequest.prototype.open = function(method, url){
                            this.__ideM = method;
                            this.__ideU = url;
                            return origOpen.apply(this, arguments);
                          };
                          XMLHttpRequest.prototype.send = function(){
                            var xhr = this;
                            var t0 = performance.now();
                            xhr.addEventListener("loadend", function(){
                              var ct = (xhr.getResponseHeader && xhr.getResponseHeader("content-type")) || "";
                              var tp = ct.indexOf("json") >= 0 ? "json" : (ct.indexOf("html") >= 0 ? "html" : "xhr");
                              var sz = (xhr.responseText && xhr.responseText.length) || 0;
                              report(xhr.__ideU || "", xhr.__ideM || "GET", xhr.status, tp, sz, performance.now() - t0);
                            });
                            return origSend.apply(this, arguments);
                          };
                          // #2: Tangkap semua resource (<script>, <link>, <img>, .wasm, font, dll.)
                          function reportPerfEntry(e){
                            try {
                              if (!e || e.initiatorType === "fetch" || e.initiatorType === "xmlhttprequest") return;
                              if ((e.name || "").indexOf("__ide_events") >= 0) return;
                              var st = (typeof e.responseStatus === "number" && e.responseStatus > 0) ? e.responseStatus : (e.transferSize > 0 || e.decodedBodySize > 0 ? 200 : 0);
                              report(e.name, "GET", st, e.initiatorType || "res", e.transferSize || e.decodedBodySize || 0, e.duration || 0);
                            } catch(_){}
                          }
                          if (window.PerformanceObserver) {
                            try {
                              var po = new PerformanceObserver(function(list){
                                list.getEntries().forEach(reportPerfEntry);
                              });
                              po.observe({ type: "resource", buffered: true });
                            } catch(_) {
                              try { (performance.getEntriesByType("resource") || []).forEach(reportPerfEntry); } catch(__){}
                            }
                          } else if (performance && performance.getEntriesByType) {
                            try { performance.getEntriesByType("resource").forEach(reportPerfEntry); } catch(_){}
                          }
                          // #4: Live Reload otomatis via SSE saat file disimpan / sync SAF / edit MCP
                          if (!window.__ideSseHooked && window.EventSource && location.hostname === "127.0.0.1") {
                            window.__ideSseHooked = true;
                            try {
                              var es = new EventSource("/__ide_events");
                              es.onmessage = function(ev){
                                if (ev && ev.data === "reload") location.reload();
                              };
                            } catch(_){}
                          }
                        })();
                    """.trimIndent()
                    view?.evaluateJavascript(hook, null)
                }
            }
            addJavascriptInterface(PreviewAndroidBridge(this@MainActivity) { webPreviewView }, "AndroidBridge")
            setBackgroundColor(Color.WHITE)
        }
        webPreviewModal.addView(
            webPreviewView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        // Tombol Kembali floating di kiri atas (auto-hide saat idle)
        webPreviewBackBtn = FrameLayout(this).apply {
            background = roundedBox(Color.parseColor("#CC111318"), Color.parseColor("#33FFFFFF"), 999, 1)
            elevation = dp(12).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { closeWebLivePreview() }
        }
        webPreviewBackBtn.addView(
            VectorIconView(this, "back", Color.WHITE),
            FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
        )
        webPreviewModal.addView(
            webPreviewBackBtn,
            FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.START).apply {
                leftMargin = dp(14)
                topMargin = dp(14)
            }
        )
        webPreviewReloadBtn = FrameLayout(this).apply {
            background = roundedBox(Color.parseColor("#CC111318"), Color.parseColor("#33FFFFFF"), 999, 1)
            elevation = dp(12).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (::webPreviewView.isInitialized) webPreviewView.reload()
            }
        }
        webPreviewReloadBtn.addView(
            VectorIconView(this, "refresh", Color.WHITE),
            FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
        )
        webPreviewModal.addView(
            webPreviewReloadBtn,
            FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.START).apply {
                leftMargin = dp(62)
                topMargin = dp(14)
            }
        )

        // Satu tombol floating bebas geser (slot masa depan untuk Console — saat ini untuk memunculkan tombol kembali)
        val orbSize = dp(40)
        val dragSlop = dp(6).toFloat()
        webPreviewDragBtn = FrameLayout(this).apply {
            background = roundedBox(Color.parseColor("#CC111318"), Color.parseColor("#55FFFFFF"), 999, 1)
            elevation = dp(24).toFloat()
            alpha = 0.55f
            isClickable = true
            isFocusable = true
        }
        // Ikon titik/kursor minimalis di tengah orb
        webPreviewDragBtn.addView(
            View(this).apply {
                background = roundedBox(Color.parseColor("#E6FFFFFF"), Color.TRANSPARENT, 999, 0)
            },
            FrameLayout.LayoutParams(dp(10), dp(10), Gravity.CENTER)
        )

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0f
        var startY = 0f
        var moved = false

        webPreviewDragBtn.setOnTouchListener { v, ev ->
            val parent = webPreviewModal
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = v.translationX
                    startY = v.translationY
                    moved = false
                    v.animate().alpha(1f).setDuration(120L).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!moved && (kotlin.math.abs(dx) > dragSlop || kotlin.math.abs(dy) > dragSlop)) {
                        moved = true
                    }
                    val maxX = (parent.width - v.width - dp(8)).coerceAtLeast(0).toFloat()
                    val maxY = (parent.height - v.height - dp(8)).coerceAtLeast(0).toFloat()
                    v.translationX = (startX + dx).coerceIn(dp(8).toFloat(), maxX)
                    v.translationY = (startY + dy).coerceIn(dp(8).toFloat(), maxY)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().alpha(0.55f).setDuration(300L).start()
                    if (!moved) {
                        showWebPreviewControls()
                        val consolePanel = webPreviewModal.findViewWithTag<View>("js_console_panel")
                        if (consolePanel != null) {
                            val show = consolePanel.visibility != View.VISIBLE
                            consolePanel.visibility = if (show) View.VISIBLE else View.GONE
                            if (show) webPreviewDragBtn.bringToFront()
                        }
                    }
                    true
                }
                else -> false
            }
        }

        webPreviewModal.addView(
            webPreviewDragBtn,
            FrameLayout.LayoutParams(orbSize, orbSize, Gravity.TOP or Gravity.START)
        )
        webPreviewModal.post {
            val initX = (webPreviewModal.width - orbSize - dp(14)).coerceAtLeast(dp(8)).toFloat()
            val initY = (webPreviewModal.height * 0.65f).coerceAtLeast(dp(64).toFloat())
            webPreviewDragBtn.translationX = initX
            webPreviewDragBtn.translationY = initY
        }

        // Solid opaque Light-Mode DevTools (Console | Network). Buka/tutup hanya lewat orb webPreviewDragBtn.
        data class ConsoleEntry(val level: String, val text: String, val lineInfo: String)
        data class NetEntry(val name: String, val method: String, val status: Int, val type: String, val size: Int, val ms: Int)

        val consoleEntries = mutableListOf<ConsoleEntry>()
        val netEntries = mutableListOf<NetEntry>()
        var activeDevTab = "console"
        var activeLogFilter = "ALL"
        var netRecording = true

        fun makeClearIcon(): View = object : View(this) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#444444")
                style = Paint.Style.STROKE
                strokeWidth = dp(1.7f.toInt()).coerceAtLeast(3).toFloat()
            }
            override fun onDraw(canvas: Canvas) {
                val cx = width / 2f
                val cy = height / 2f
                val r = (minOf(width, height) * 0.34f)
                canvas.drawCircle(cx, cy, r, p)
                val d = r * 0.707f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, p)
            }
        }

        val consolePanel = LinearLayout(this).apply {
            tag = "js_console_panel"
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.WHITE)
            elevation = dp(18).toFloat()
            isClickable = true
            isFocusable = true
        }

        // Top hairline
        consolePanel.addView(View(this).apply { setBackgroundColor(Color.parseColor("#D9D9D9")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        // Tab strip: hanya Console & Network (fixed 40dp height, 50/50 split agar tidak overflow/melar)
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#F3F3F3"))
        }

        fun makeTabCell(title: String): Triple<FrameLayout, TextView, View> {
            val box = FrameLayout(this)
            val tv = TextView(this).apply {
                text = title
                setTextColor(Color.parseColor("#333333"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                isSingleLine = true
            }
            val ind = View(this).apply { setBackgroundColor(Color.parseColor("#1A73E8")) }
            box.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            box.addView(ind, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2), Gravity.BOTTOM))
            return Triple(box, tv, ind)
        }

        val (tabConsoleBox, tabConsoleTv, tabConsoleInd) = makeTabCell("Console")
        val (tabNetworkBox, tabNetworkTv, tabNetworkInd) = makeTabCell("Network")
        tabBar.addView(tabConsoleBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        tabBar.addView(tabNetworkBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        consolePanel.addView(tabBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
        consolePanel.addView(View(this).apply { setBackgroundColor(Color.parseColor("#DCDCDC")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        // --- CONSOLE CONTAINER ---
        val consoleContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        val consoleToolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F7F7F7"))
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }
        val consoleClearIcon = makeClearIcon().apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        consoleToolbar.addView(consoleClearIcon, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(10) })

        val filterLabels = listOf("ALL" to "All", "LOG" to "Info", "WRN" to "Warning", "ERR" to "Error")
        val filterViews = mutableMapOf<String, TextView>()
        for ((key, lbl) in filterLabels) {
            val pill = TextView(this).apply {
                text = lbl
                setTextColor(Color.parseColor("#333333"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(9), dp(3), dp(9), dp(3))
            }
            filterViews[key] = pill
            consoleToolbar.addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
        }
        consoleContainer.addView(consoleToolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
        consoleContainer.addView(View(this).apply { setBackgroundColor(Color.parseColor("#DCDCDC")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        val consoleList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        val consoleScroll = ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(consoleList, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        consoleContainer.addView(consoleScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Eval JS input bar
        consoleContainer.addView(View(this).apply { setBackgroundColor(Color.parseColor("#DCDCDC")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        val consoleInputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#FAFAFA"))
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val consolePrompt = TextView(this).apply {
            text = ">"
            setTextColor(Color.parseColor("#1A73E8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = monoFont
            setPadding(0, 0, dp(6), 0)
        }
        val consoleInput = EditText(this).apply {
            hint = "eval JS..."
            setHintTextColor(Color.parseColor("#9AA0A6"))
            setTextColor(Color.parseColor("#202124"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = monoFont
            isSingleLine = true
            background = null
            setPadding(0, dp(4), dp(6), dp(4))
        }
        val consoleRunBtn = TextView(this).apply {
            text = "Run"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = roundedBox(Color.parseColor("#1A73E8"), Color.TRANSPARENT, 6, 0)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        consoleInputRow.addView(consolePrompt)
        consoleInputRow.addView(consoleInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        consoleInputRow.addView(consoleRunBtn)
        consoleContainer.addView(consoleInputRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // --- NETWORK CONTAINER (tanpa ikon filter/copy/eye kanan) ---
        val networkContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.WHITE)
        }
        val netToolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F7F7F7"))
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        val netRecDot = View(this).apply {
            background = roundedBox(Color.parseColor("#EA4335"), Color.TRANSPARENT, 999, 0)
        }
        val netClearIcon = makeClearIcon()
        netToolbar.addView(netRecDot, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(12) })
        netToolbar.addView(netClearIcon, LinearLayout.LayoutParams(dp(24), dp(24)))
        networkContainer.addView(netToolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
        networkContainer.addView(View(this).apply { setBackgroundColor(Color.parseColor("#DCDCDC")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        val netTable = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        val netHScroll = HorizontalScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(netTable, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val netVScroll = ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(netHScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        networkContainer.addView(netVScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        consolePanel.addView(consoleContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        consolePanel.addView(networkContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun refreshFilterPills() {
            for ((k, tv) in filterViews) {
                if (k == activeLogFilter) {
                    tv.background = roundedBox(Color.parseColor("#E8EAED"), Color.TRANSPARENT, 4, 0)
                    tv.setTextColor(Color.parseColor("#202124"))
                } else {
                    tv.background = null
                    tv.setTextColor(Color.parseColor("#444444"))
                }
            }
        }

        fun renderConsoleRows() {
            consoleList.removeAllViews()
            val shown = consoleEntries.filter {
                activeLogFilter == "ALL" ||
                    (activeLogFilter == "LOG" && (it.level == "LOG" || it.level == "INF" || it.level == "IN" || it.level == "OUT")) ||
                    it.level == activeLogFilter
            }
            for (e in shown) {
                val bg = when (e.level) {
                    "ERR" -> Color.parseColor("#FFF0F0")
                    "WRN" -> Color.parseColor("#FFFBEB")
                    else -> Color.WHITE
                }
                val fg = when (e.level) {
                    "ERR" -> Color.parseColor("#C5221F")
                    "WRN" -> Color.parseColor("#9A6700")
                    "IN" -> Color.parseColor("#1A73E8")
                    "OUT" -> Color.parseColor("#137333")
                    else -> Color.parseColor("#202124")
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setBackgroundColor(bg)
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                }
                val msgTv = TextView(this).apply {
                    text = e.text
                    setTextColor(fg)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = monoFont
                }
                val locTv = TextView(this).apply {
                    text = e.lineInfo
                    setTextColor(Color.parseColor("#80868B"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    setPadding(dp(8), 0, 0, 0)
                }
                row.addView(msgTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (e.lineInfo.isNotEmpty()) row.addView(locTv)
                consoleList.addView(row)
                consoleList.addView(View(this).apply { setBackgroundColor(Color.parseColor("#ECEFF1")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            }
            consoleScroll.post { consoleScroll.fullScroll(View.FOCUS_DOWN) }
        }

        fun formatSize(b: Int): String = if (b <= 0) "0" else if (b < 1024) "$b" else String.format(Locale.US, "%.1fk", b / 1024.0)
        fun formatTime(ms: Int): String = if (ms < 1000) "${ms}ms" else String.format(Locale.US, "%.2fs", ms / 1000.0)

        fun makeNetRow(c1: String, c2: String, c3: String, c4: String, c5: String, c6: String, bg: Int, isErr: Boolean = false, isHeader: Boolean = false): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(bg)
                setPadding(dp(8), dp(6), dp(8), dp(6))
            }
            val fg = if (isErr) Color.parseColor("#C5221F") else if (isHeader) Color.parseColor("#333333") else Color.parseColor("#202124")
            val cols = listOf(c1 to dp(140), c2 to dp(58), c3 to dp(52), c4 to dp(48), c5 to dp(56), c6 to dp(62))
            for ((txt, w) in cols) {
                row.addView(TextView(this).apply {
                    text = txt
                    setTextColor(fg)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    if (isHeader) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }, LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            return row
        }

        fun renderNetworkRows() {
            netTable.removeAllViews()
            netTable.addView(makeNetRow("Name", "Method", "Status", "Type", "Size", "Time", Color.parseColor("#F5F5F5"), isHeader = true))
            netTable.addView(View(this).apply { setBackgroundColor(Color.parseColor("#DCDCDC")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            for ((idx, n) in netEntries.withIndex()) {
                val bg = if (idx % 2 == 0) Color.WHITE else Color.parseColor("#F8F9FA")
                val err = n.status == 0 || n.status >= 400
                netTable.addView(makeNetRow(n.name, n.method, if (n.status == 0) "ERR" else n.status.toString(), n.type, formatSize(n.size), formatTime(n.ms), bg, isErr = err))
                netTable.addView(View(this).apply { setBackgroundColor(Color.parseColor("#EFEFEF")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            }
        }

        fun refreshDevTabs() {
            val isCon = activeDevTab == "console"
            consoleContainer.visibility = if (isCon) View.VISIBLE else View.GONE
            networkContainer.visibility = if (isCon) View.GONE else View.VISIBLE
            tabConsoleBox.setBackgroundColor(if (isCon) Color.parseColor("#E6E6E6") else Color.TRANSPARENT)
            tabNetworkBox.setBackgroundColor(if (!isCon) Color.parseColor("#E6E6E6") else Color.TRANSPARENT)
            tabConsoleInd.visibility = if (isCon) View.VISIBLE else View.INVISIBLE
            tabNetworkInd.visibility = if (!isCon) View.VISIBLE else View.INVISIBLE
            tabConsoleTv.typeface = if (isCon) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
            tabNetworkTv.typeface = if (!isCon) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
            if (!isCon) renderNetworkRows()
        }

        tabConsoleBox.setOnClickListener { activeDevTab = "console"; refreshDevTabs() }
        tabNetworkBox.setOnClickListener { activeDevTab = "network"; refreshDevTabs() }
        for ((k, tv) in filterViews) {
            tv.setOnClickListener { activeLogFilter = k; refreshFilterPills(); renderConsoleRows() }
        }
        consoleClearIcon.setOnClickListener { consoleEntries.clear(); renderConsoleRows() }
        netClearIcon.setOnClickListener { netEntries.clear(); renderNetworkRows() }
        netRecDot.setOnClickListener {
            netRecording = !netRecording
            netRecDot.background = roundedBox(if (netRecording) Color.parseColor("#EA4335") else Color.parseColor("#9AA0A6"), Color.TRANSPARENT, 999, 0)
        }

        fun appendConsoleLine(level: String, msg: String, loc: String = "") {
            uiHandler.post {
                if (consoleEntries.size > 300) consoleEntries.removeAt(0)
                consoleEntries.add(ConsoleEntry(level, msg, loc))
                synchronized(mcpWebConsoleLogs) {
                    if (mcpWebConsoleLogs.size >= 300) mcpWebConsoleLogs.removeAt(0)
                    val locTag = if (loc.isNotBlank()) " ($loc)" else ""
                    mcpWebConsoleLogs.add("[$level] $msg$locTag")
                }
                if (activeDevTab == "console") renderConsoleRows()
            }
        }
        logToWebConsole = { lvl, msg, loc -> appendConsoleLine(lvl, msg, loc) }

        consoleRunBtn.setOnClickListener {
            val code = consoleInput.text.toString().trim()
            if (code.isNotEmpty()) {
                appendConsoleLine("IN", code)
                webPreviewView.evaluateJavascript(code) { res ->
                    appendConsoleLine("OUT", res ?: "undefined")
                }
                consoleInput.setText("")
            }
        }

        webPreviewView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
                uiHandler.post {
                    try {
                        val needed = mutableListOf<String>()
                        for (res in request.resources) {
                            if (res == android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE &&
                                checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                            ) needed.add(Manifest.permission.CAMERA)
                            if (res == android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE &&
                                checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                            ) needed.add(Manifest.permission.RECORD_AUDIO)
                        }
                        if (needed.isNotEmpty()) {
                            pendingWebPermRequest = request
                            requestPermissions(needed.toTypedArray(), 4102)
                        } else {
                            request.grant(request.resources)
                        }
                    } catch (_: Exception) {
                        request.deny()
                    }
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: android.webkit.ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                return launchWebFileChooser(filePathCallback, fileChooserParams)
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: android.webkit.GeolocationPermissions.Callback?
            ) {
                if (origin == null || callback == null) return
                val fineOk = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                val coarseOk = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                if (fineOk || coarseOk) {
                    callback.invoke(origin, true, false)
                } else {
                    pendingGeoOrigin = origin
                    pendingGeoCallback = callback
                    requestPermissions(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        REQ_WEB_GEO_PERM
                    )
                }
            }

            override fun onConsoleMessage(cm: android.webkit.ConsoleMessage): Boolean {
                val msg = cm.message() ?: ""
                if (msg.startsWith("__IDE_NET__:")) {
                    if (netRecording) {
                        try {
                            val o = JSONObject(msg.removePrefix("__IDE_NET__:"))
                            uiHandler.post {
                                if (netEntries.size > 200) netEntries.removeAt(0)
                                netEntries.add(
                                    NetEntry(
                                        o.optString("name", ""),
                                        o.optString("method", "GET"),
                                        o.optInt("status", 0),
                                        o.optString("type", "fetch"),
                                        o.optInt("size", 0),
                                        o.optInt("ms", 0)
                                    )
                                )
                                if (activeDevTab == "network") renderNetworkRows()
                            }
                        } catch (_: Exception) {}
                    }
                    return true
                }
                val lvl = when (cm.messageLevel()) {
                    android.webkit.ConsoleMessage.MessageLevel.ERROR -> "ERR"
                    android.webkit.ConsoleMessage.MessageLevel.WARNING -> "WRN"
                    else -> "LOG"
                }
                appendConsoleLine(lvl, msg, "L${cm.lineNumber()}")
                return true
            }
        }

        refreshFilterPills()
        refreshDevTabs()
        renderNetworkRows()

        consolePanel.setPadding(0, 0, 0, dp(10))
        webPreviewModal.addView(
            consolePanel,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320), Gravity.BOTTOM)
        )
        webPreviewDragBtn.bringToFront()

        editorScreen.addView(
            webPreviewModal,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    private fun webStaticDir(): File {
        val id = activeProjectId.ifBlank { "default" }.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(filesDir, "web_static/$id").apply { mkdirs() }
    }

    private fun renderWebPreviewContent() {
        saveCurrentFile(silent = true)
        if (activeTemplateId == "web") {
            try {
                NativeCore.nativeSetServerRoot(webStaticDir().absolutePath)
            } catch (_: Throwable) {}
            val started = try { NativeCore.nativeStartServer(8080) } catch (_: Throwable) { false }
            if (started) {
                val lanIp = try {
                    java.net.NetworkInterface.getNetworkInterfaces().toList()
                        .flatMap { it.inetAddresses.toList() }
                        .firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address }
                        ?.hostAddress ?: "127.0.0.1"
                } catch (_: Exception) { "127.0.0.1" }
                webPreviewView.loadUrl("http://127.0.0.1:8080/")
                logToWebConsole?.invoke("LOG", "Server HTTP lokal aktif (Rust):", "")
                logToWebConsole?.invoke("LOG", "Local: http://127.0.0.1:8080/", "")
                logToWebConsole?.invoke("LOG", "LAN  : http://$lanIp:8080/", "")
                return
            }
        }
        val allFiles = NativeCore.nativeGetFileList().lines().filter { it.isNotBlank() }
        var html = NativeCore.nativeReadFile(allFiles.firstOrNull { it.endsWith("index.html") } ?: "index.html")
        if (html.isBlank()) html = "<html><body><h3>index.html kosong</h3></body></html>"

        val cssSb = StringBuilder()
        for (fp in allFiles.filter { it.endsWith(".css") }) {
            cssSb.append("\n/* ").append(fp).append(" */\n").append(NativeCore.nativeReadFile(fp))
        }
        val jsSb = StringBuilder()
        for (fp in allFiles.filter { it.endsWith(".js") }) {
            jsSb.append("\n// ").append(fp).append("\n").append(NativeCore.nativeReadFile(fp))
        }
        if (cssSb.isNotEmpty()) {
            html = if (html.contains("</head>", ignoreCase = true)) {
                html.replace(Regex("</head>", RegexOption.IGNORE_CASE)) { "<style>$cssSb</style></head>" }
            } else {
                "<style>$cssSb</style>$html"
            }
        }
        if (jsSb.isNotEmpty()) {
            html = if (html.contains("</body>", ignoreCase = true)) {
                html.replace(Regex("</body>", RegexOption.IGNORE_CASE)) { "<script>$jsSb</script></body>" }
            } else {
                "$html<script>$jsSb</script>"
            }
        }
        webPreviewView.loadDataWithBaseURL("https://preview.local/", html, "text/html", "UTF-8", null)
    }

    private fun buildGeminiOverlay() {
        geminiOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#550F172A"))
            elevation = dp(22).toFloat()
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { closeGeminiOverlay() }
        }

        val dm = resources.displayMetrics
        val cardWidth = (dm.widthPixels - dp(28)).coerceAtLeast(dp(260))
        val cardHeight = (dm.heightPixels * 0.74f).toInt().coerceAtLeast(dp(320))

        geminiCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(bgCard(), borderColor(), 18, 1)
            elevation = dp(24).toFloat()
            clipChildren = true
            clipToPadding = true
            isClickable = true
            setOnClickListener { /* consume tap inside overlay card */ }
        }

        // Compact overlay header: Back | URL Input | Reload | Close
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(if (isDark) Color.parseColor("#22272E") else Color.parseColor("#F8FAFC"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        fun makeHeaderBtn(kind: String, tint: Int, desc: String, onClick: () -> Unit): FrameLayout {
            return FrameLayout(this).apply {
                contentDescription = desc
                setOnClickListener { onClick() }
                addView(
                    VectorIconView(this@MainActivity, kind, tint),
                    FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                )
            }
        }

        val iconTint = textBody()
        val backBtn = makeHeaderBtn("back", iconTint, "Kembali") {
            if (::geminiWebView.isInitialized && geminiWebView.canGoBack()) {
                geminiWebView.goBack()
            }
        }

        geminiUrlInput = EditText(this).apply {
            setText(geminiDefaultUrl)
            hint = "https://gemini.google.com"
            textSize = 11.5f
            typeface = monoFont
            setTextColor(textPrimary())
            setHintTextColor(textMuted())
            background = roundedBox(bgBase(), borderColor(), 999, 1)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            includeFontPadding = false
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    var targetUrl = text.toString().trim()
                    if (targetUrl.isNotEmpty() && !targetUrl.startsWith("http://") && !targetUrl.startsWith("https://")) {
                        targetUrl = "https://$targetUrl"
                    }
                    if (targetUrl.isNotEmpty() && ::geminiWebView.isInitialized) {
                        geminiWebView.loadUrl(targetUrl)
                    }
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(windowToken, 0)
                    clearFocus()
                    true
                } else false
            }
        }

        val reloadBtn = makeHeaderBtn("refresh", iconTint, "Muat Ulang") {
            if (::geminiWebView.isInitialized) geminiWebView.reload()
        }

        val closeTv = TextView(this).apply {
            text = "×"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(textSub())
            contentDescription = "Tutup Overlay"
            setOnClickListener { closeGeminiOverlay() }
        }

        header.addView(backBtn, LinearLayout.LayoutParams(dp(30), dp(30)))
        header.addView(geminiUrlInput, LinearLayout.LayoutParams(0, dp(30), 1f).apply {
            marginStart = dp(4)
            marginEnd = dp(4)
        })
        header.addView(reloadBtn, LinearLayout.LayoutParams(dp(30), dp(30)))
        header.addView(closeTv, LinearLayout.LayoutParams(dp(30), dp(30)))

        val divider = View(this).apply {
            setBackgroundColor(borderColor())
        }

        geminiWebView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.textZoom = 100
            settings.setSupportMultipleWindows(false)
            setInitialScale(80)
            try {
                android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            } catch (_: Exception) {}
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                    val u = request?.url?.toString() ?: return false
                    return if (u.startsWith("http://") || u.startsWith("https://")) {
                        false
                    } else {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                        } catch (_: Exception) {}
                        true
                    }
                }

                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    super.onPageCommitVisible(view, url)
                    injectGeminiOverlayTweaks(view, url)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank() && ::geminiUrlInput.isInitialized && !geminiUrlInput.hasFocus()) {
                        geminiUrlInput.setText(url)
                    }
                    try { android.webkit.CookieManager.getInstance().flush() } catch (_: Exception) {}
                    injectGeminiOverlayTweaks(view, url)
                }
            }
            settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: android.webkit.ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    return launchWebFileChooser(filePathCallback, fileChooserParams)
                }
            }
        }

        geminiCard.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        geminiCard.addView(divider, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(1)
        ))
        geminiCard.addView(geminiWebView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        geminiCard.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(18).toFloat())
            }
        }
        geminiCard.clipToOutline = true

        geminiOverlay.addView(
            geminiCard,
            FrameLayout.LayoutParams(cardWidth, cardHeight, Gravity.CENTER)
        )
        editorScreen.addView(
            geminiOverlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun injectGeminiOverlayTweaks(view: WebView?, url: String?) {
        val wv = view ?: return
        val isGemini = url?.contains("gemini.google.com", ignoreCase = true) == true
        val script = if (isGemini) {
            """
            (function() {
              try {
                var vp = document.querySelector('meta[name="viewport"]');
                if (!vp && document.head) {
                  vp = document.createElement('meta');
                  vp.name = 'viewport';
                  document.head.appendChild(vp);
                }
                if (vp) {
                  vp.setAttribute('content', 'width=device-width, initial-scale=0.8, minimum-scale=0.5, maximum-scale=2.0');
                }
                var hideRx = /^(download aplikasi|download app|dapatkan aplikasi|get app|buka di aplikasi|open in app)$/i;
                function hidePromo() {
                  var nodes = document.querySelectorAll('a, button, [role="button"], span, div');
                  for (var i = 0; i < nodes.length; i++) {
                    var el = nodes[i];
                    if (el.children.length > 2) continue;
                    var t = (el.textContent || '').replace(/\s+/g, ' ').trim();
                    if (!t || t.length > 28) continue;
                    if (hideRx.test(t)) {
                      var target = el.closest('button, a, [role="button"]') || el;
                      if (target && target.tagName !== 'BODY' && target.tagName !== 'HEADER') {
                        target.style.setProperty('display', 'none', 'important');
                      }
                    }
                  }
                }
                hidePromo();
                if (!window.__geminiOverlayObserver && document.documentElement) {
                  window.__geminiOverlayObserver = new MutationObserver(function() { hidePromo(); });
                  window.__geminiOverlayObserver.observe(document.documentElement, { childList: true, subtree: true });
                }
              } catch (e) {}
            })();
            """.trimIndent()
        } else {
            """
            (function() {
              try {
                var vp = document.querySelector('meta[name="viewport"]');
                if (!vp && document.head) {
                  vp = document.createElement('meta');
                  vp.name = 'viewport';
                  document.head.appendChild(vp);
                }
                if (vp) {
                  vp.setAttribute('content', 'width=device-width, initial-scale=0.8, minimum-scale=0.5, maximum-scale=2.0');
                }
              } catch (e) {}
            })();
            """.trimIndent()
        }
        wv.evaluateJavascript(script, null)
    }

    private fun openGeminiOverlay() {
        if (!::geminiOverlay.isInitialized) buildGeminiOverlay()
        if (!geminiLoadedOnce) {
            geminiLoadedOnce = true
            geminiWebView.loadUrl(geminiDefaultUrl)
        }
        geminiOverlay.visibility = View.VISIBLE
        geminiOverlay.bringToFront()
        geminiCard.animate().cancel()
        geminiCard.alpha = 0f
        geminiCard.scaleX = 0.97f
        geminiCard.scaleY = 0.97f
        geminiCard.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180L)
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
            .start()
    }

    private fun closeGeminiOverlay() {
        if (!::geminiOverlay.isInitialized || geminiOverlay.visibility != View.VISIBLE) return
        try { android.webkit.CookieManager.getInstance().flush() } catch (_: Exception) {}
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (::geminiUrlInput.isInitialized) imm?.hideSoftInputFromWindow(geminiUrlInput.windowToken, 0)
        geminiCard.animate().cancel()
        geminiCard.animate()
            .alpha(0f)
            .scaleX(0.97f)
            .scaleY(0.97f)
            .setDuration(140L)
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
            .withEndAction {
                geminiOverlay.visibility = View.GONE
                geminiCard.alpha = 1f
                geminiCard.scaleX = 1f
                geminiCard.scaleY = 1f
            }
            .start()
    }

    private fun toggleGeminiOverlay() {
        if (::geminiOverlay.isInitialized && geminiOverlay.visibility == View.VISIBLE) {
            closeGeminiOverlay()
        } else {
            openGeminiOverlay()
        }
    }

    private fun openWebLivePreview() {
        if (!::webPreviewModal.isInitialized) buildWebPreviewModal()
        renderWebPreviewContent()
        webPreviewModal.visibility = View.VISIBLE
        webPreviewModal.bringToFront()
        webPreviewModal.requestLayout()
        showWebPreviewControls()
    }

    private fun toggleTheme() {
        val wasInEditor = editorScreen.visibility == View.VISIBLE
        val wasExplorerOpen = isExplorerOpen
        val wasSearchOpen = isSearchOpen
        val savedSearchQuery = searchInput.text.toString()
        val wasGhModalOpen = ::ghModalOverlay.isInitialized && ghModalOverlay.visibility == View.VISIBLE
        val wasBuildPanelOpen = ::buildPanel.isInitialized && buildPanel.visibility == View.VISIBLE
        val savedBuildLog = if (wasBuildPanelOpen) buildLogText.text.toString() else ""
        val savedBuildTitle = if (wasBuildPanelOpen) buildTitleText.text.toString() else "" 
        val savedStep = currentStartStep
        val savedText = if (wasInEditor) codeEditor.text.toString() else ""
        val savedSelStart = if (wasInEditor) codeEditor.selectionStart.coerceAtLeast(0) else 0
        val savedSelEnd = if (wasInEditor) codeEditor.selectionEnd.coerceAtLeast(0) else 0
        val savedCfgApp = cfgAppNameInput.text.toString()
        val savedCfgPkg = cfgPkgInput.text.toString()
        val savedCfgLoc = cfgLocInput.text.toString()
        val savedCfgBranch = cfgBranchInput.text.toString()

        if (wasInEditor) saveCurrentFile(silent = true)
        detachActiveInlineInput()

        isDark = !isDark
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DARK, isDark).apply()

        // Rebuild view tree in-place without recreate() so screen/tabs/drawer/cursor stay untouched
        rootFrame.removeAllViews()
        buildStartMenu()
        buildEditorScreen()

        if (wasInEditor) {
            startScreen.visibility = View.GONE
            editorScreen.visibility = View.VISIBLE
            projectLabel.text = activeProjectName.uppercase()
            projectBadgeBtn.text = activeBadge

            suppressWatcher = true
            codeEditor.setText(savedText)
            val maxLen = codeEditor.text.length
            codeEditor.setSelection(
                savedSelStart.coerceIn(0, maxLen),
                savedSelEnd.coerceIn(0, maxLen)
            )
            suppressWatcher = false

            updateLineNumbers()
            renderTabs()
            renderFileTree()
            updateHistoryIcons()

            isExplorerOpen = wasExplorerOpen
            explorerDrawer.visibility = if (isExplorerOpen) View.VISIBLE else View.GONE
            if (isExplorerOpen) {
                menuButton.text = "×"
                menuButton.background = roundedBox(bgSoftHover(), borderColor(), 999, 1)
                menuButton.setTextColor(accentBlueText())
            } else {
                menuButton.text = "="
                menuButton.background = roundedBox(bgCard(), borderColor(), 999, 1)
                menuButton.setTextColor(textBody())
            }

            if (savedSearchQuery.isNotEmpty()) {
                searchInput.setText(savedSearchQuery)
                searchInput.setSelection(savedSearchQuery.length)
            }
            toggleSearch(wasSearchOpen)
            scheduleSyntaxHighlight()
            if (wasBuildPanelOpen) {
                buildPanel.visibility = View.VISIBLE
                buildTitleText.text = savedBuildTitle
                buildLogText.text = savedBuildLog
                buildReleasesBtn.visibility = View.VISIBLE
            }
            if (wasGhModalOpen) {
                openGhModal()
            }
        } else {
            showStartMenuStep(savedStep)
            if (savedStep == "config") {
                cfgAppNameInput.setText(savedCfgApp)
                cfgPkgInput.setText(savedCfgPkg)
                cfgLocInput.setText(savedCfgLoc)
                cfgBranchInput.setText(savedCfgBranch)
            }
        }
    }
}

// Simple crisp vector icons (plus, folder, back) rendered natively via Canvas
class VectorIconView(context: Context, private val kind: String, color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        paint.strokeWidth = (w * 0.14f).coerceAtLeast(3f)
        when (kind) {
            "plus" -> {
                canvas.drawLine(w * 0.5f, h * 0.18f, w * 0.5f, h * 0.82f, paint)
                canvas.drawLine(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f, paint)
            }
            "sparkle" -> {
                val oldStyle = paint.style
                paint.style = Paint.Style.FILL
                val cx = w * 0.5f
                val cy = h * 0.5f
                val outer = w * 0.44f
                val inner = w * 0.13f
                val p = Path()
                p.moveTo(cx, cy - outer)
                p.quadTo(cx + inner, cy - inner, cx + outer, cy)
                p.quadTo(cx + inner, cy + inner, cx, cy + outer)
                p.quadTo(cx - inner, cy + inner, cx - outer, cy)
                p.quadTo(cx - inner, cy - inner, cx, cy - outer)
                p.close()
                canvas.drawPath(p, paint)
                paint.style = oldStyle
            }
            "back" -> {
                canvas.drawLine(w * 0.82f, h * 0.5f, w * 0.2f, h * 0.5f, paint)
                val p = Path()
                p.moveTo(w * 0.48f, h * 0.22f)
                p.lineTo(w * 0.2f, h * 0.5f)
                p.lineTo(w * 0.48f, h * 0.78f)
                canvas.drawPath(p, paint)
            }
            "refresh" -> {
                paint.strokeWidth = (w * 0.12f).coerceAtLeast(2.6f)
                val oval = android.graphics.RectF(w * 0.20f, h * 0.20f, w * 0.80f, h * 0.80f)
                canvas.drawArc(oval, -50f, 290f, false, paint)
                val arrow = Path()
                arrow.moveTo(w * 0.62f, h * 0.14f)
                arrow.lineTo(w * 0.78f, h * 0.26f)
                arrow.lineTo(w * 0.60f, h * 0.36f)
                canvas.drawPath(arrow, paint)
            }
            "folder" -> {
                val p = Path()
                p.moveTo(w * 0.12f, h * 0.26f)
                p.lineTo(w * 0.38f, h * 0.26f)
                p.lineTo(w * 0.48f, h * 0.36f)
                p.lineTo(w * 0.88f, h * 0.36f)
                p.lineTo(w * 0.88f, h * 0.76f)
                p.lineTo(w * 0.12f, h * 0.76f)
                p.close()
                canvas.drawPath(p, paint)
            }
            "pencil" -> {
                paint.strokeWidth = (w * 0.10f).coerceAtLeast(2.4f)
                val p = Path()
                p.moveTo(w * 0.18f, h * 0.72f)
                p.lineTo(w * 0.22f, h * 0.56f)
                p.lineTo(w * 0.66f, h * 0.12f)
                p.lineTo(w * 0.82f, h * 0.28f)
                p.lineTo(w * 0.38f, h * 0.72f)
                p.close()
                canvas.drawPath(p, paint)
                canvas.drawLine(w * 0.56f, h * 0.22f, w * 0.72f, h * 0.38f, paint)
                canvas.drawLine(w * 0.50f, h * 0.82f, w * 0.82f, h * 0.82f, paint)
            }
            "trash" -> {
                paint.strokeWidth = (w * 0.10f).coerceAtLeast(2.4f)
                // Lid & handle
                canvas.drawLine(w * 0.16f, h * 0.26f, w * 0.84f, h * 0.26f, paint)
                val handle = Path()
                handle.moveTo(w * 0.36f, h * 0.26f)
                handle.lineTo(w * 0.38f, h * 0.14f)
                handle.lineTo(w * 0.62f, h * 0.14f)
                handle.lineTo(w * 0.64f, h * 0.26f)
                canvas.drawPath(handle, paint)
                // Can body
                val body = Path()
                body.moveTo(w * 0.24f, h * 0.26f)
                body.lineTo(w * 0.28f, h * 0.82f)
                body.lineTo(w * 0.72f, h * 0.82f)
                body.lineTo(w * 0.76f, h * 0.26f)
                canvas.drawPath(body, paint)
                // Inner lines
                canvas.drawLine(w * 0.42f, h * 0.42f, w * 0.42f, h * 0.68f, paint)
                canvas.drawLine(w * 0.58f, h * 0.42f, w * 0.58f, h * 0.68f, paint)
            }
        }
    }
}

// ScrollView tinggi dinamis: WRAP_CONTENT sampai maxHeightPx (persis CSS max-h-56)
class MaxHeightScrollView(context: Context, private val maxHeightPx: Int) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val cappedHeight = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, cappedHeight)
    }
}

// Bridge native untuk Live Preview template Web (1:1 dengan template web MainActivity.kt)
class PreviewAndroidBridge(private val activity: Activity, private val webViewProvider: () -> WebView? = { null }) {

    private val prefs by lazy { activity.getSharedPreferences("web_bridge_prefs", Context.MODE_PRIVATE) }
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    @JavascriptInterface
    fun toast(message: String) {
        activity.runOnUiThread {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun vibrate(ms: Long) {
        try {
            val vibrator = activity.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            val duration = ms.coerceIn(10L, 1000L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(duration)
            }
        } catch (_: Exception) {}
    }

    @JavascriptInterface
    fun getDeviceInfo(): String {
        return try {
            val pkg = activity.packageManager.getPackageInfo(activity.packageName, 0)
            JSONObject()
                .put("manufacturer", Build.MANUFACTURER)
                .put("model", Build.MODEL)
                .put("sdkInt", Build.VERSION.SDK_INT)
                .put("appVersion", pkg.versionName ?: "1.0")
                .toString(2)
        } catch (_: Exception) {
            "{}"
        }
    }

    @JavascriptInterface
    fun copyText(text: String) {
        activity.runOnUiThread {
            try {
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runOnUiThread
                cm.setPrimaryClip(ClipData.newPlainText("App", text))
            } catch (_: Exception) {}
        }
    }

    @JavascriptInterface
    fun readClipboard(): String {
        return try {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
            cm.primaryClip?.getItemAt(0)?.coerceToText(activity)?.toString() ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    @JavascriptInterface
    fun openUrl(url: String) {
        activity.runOnUiThread {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {}
        }
    }

    @JavascriptInterface
    fun shareText(title: String, text: String) {
        activity.runOnUiThread {
            try {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                activity.startActivity(Intent.createChooser(send, title.ifBlank { "Bagikan" }))
            } catch (_: Exception) {}
        }
    }

    @JavascriptInterface
    fun exitApp() {
        activity.runOnUiThread {
            activity.finishAffinity()
        }
    }

    @JavascriptInterface
    fun keepScreenOn(enabled: Boolean) {
        activity.runOnUiThread {
            if (enabled) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    @JavascriptInterface
    fun setSystemBarsColor(statusHex: String, navHex: String, lightIcons: Boolean) {
        activity.runOnUiThread {
            try {
                val w = activity.window
                if (statusHex.isNotBlank()) w.statusBarColor = Color.parseColor(statusHex)
                if (navHex.isNotBlank()) w.navigationBarColor = Color.parseColor(navHex)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val ctrl = w.insetsController ?: return@runOnUiThread
                    val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    ctrl.setSystemBarsAppearance(if (lightIcons) mask else 0, mask)
                }
            } catch (_: Exception) {}
        }
    }

    @JavascriptInterface
    fun setOrientation(mode: String) {
        activity.runOnUiThread {
            activity.requestedOrientation = when (mode.lowercase()) {
                "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    @JavascriptInterface
    fun openAppSettings() {
        activity.runOnUiThread {
            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", activity.packageName, null)
                }
                activity.startActivity(intent)
            } catch (_: Exception) {}
        }
    }

    @JavascriptInterface
    fun savePref(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    @JavascriptInterface
    fun getPref(key: String, defaultValue: String): String {
        return prefs.getString(key, defaultValue) ?: defaultValue
    }

    @JavascriptInterface
    fun removePref(key: String) {
        prefs.edit().remove(key).apply()
    }

    @JavascriptInterface
    fun downloadFile(url: String, folder: String, fileName: String): Boolean {
        return try {
            val dm = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val sub = folder.trim('/').ifBlank { "App" }
            val fname = fileName.ifBlank { "download.bin" }
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fname)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$sub/$fname")
            }
            dm.enqueue(req)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun getNetworkStatus(): String {
        return try {
            val cm = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork
            val caps = if (net != null) cm.getNetworkCapabilities(net) else null
            val connected = caps != null
            val type = when {
                caps == null -> "none"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                else -> "other"
            }
            JSONObject()
                .put("connected", connected)
                .put("type", type)
                .toString()
        } catch (_: Exception) {
            "{\"connected\":false,\"type\":\"none\"}"
        }
    }

    @JavascriptInterface
    fun getBatteryInfo(): String {
        return try {
            val intent = activity.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            JSONObject()
                .put("level", pct)
                .put("charging", charging)
                .toString()
        } catch (_: Exception) {
            "{\"level\":-1,\"charging\":false}"
        }
    }

    @JavascriptInterface
    fun setFlashlight(on: Boolean): Boolean {
        return try {
            val cam = activity.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = cam.cameraIdList.firstOrNull() ?: return false
            cam.setTorchMode(camId, on)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun speak(text: String, lang: String) {
        activity.runOnUiThread {
            try {
                if (tts == null) {
                    tts = TextToSpeech(activity) { status ->
                        ttsReady = status == TextToSpeech.SUCCESS
                        if (ttsReady) {
                            try {
                                val loc = if (lang.isNotBlank()) Locale.forLanguageTag(lang) else Locale.getDefault()
                                tts?.language = loc
                                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bridge_tts")
                            } catch (_: Exception) {}
                        }
                    }
                } else if (ttsReady) {
                    val loc = if (lang.isNotBlank()) Locale.forLanguageTag(lang) else Locale.getDefault()
                    tts?.language = loc
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bridge_tts")
                }
            } catch (_: Exception) {}
        }
    }

    @JavascriptInterface
    fun stopSpeak() {
        try { tts?.stop() } catch (_: Exception) {}
    }

    @JavascriptInterface
    fun playTone() {
        try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        } catch (_: Exception) {}
    }

    @JavascriptInterface
    fun showNotification(title: String, body: String): Boolean {
        return try {
            val nm = activity.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val chId = "bridge_default_ch"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(chId, "Notifikasi", NotificationManager.IMPORTANCE_DEFAULT)
                nm.createNotificationChannel(ch)
            }
            val n = android.app.Notification.Builder(activity, chId)
                .setContentTitle(title)
                .setContentText(body)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setAutoCancel(true)
                .build()
            nm.notify((System.currentTimeMillis() and 0xFFFF).toInt(), n)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun getInstalledInfo(): String {
        return try {
            val pkg = activity.packageManager.getPackageInfo(activity.packageName, 0)
            val hasFlash = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
            val night = (activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
            JSONObject()
                .put("packageName", activity.packageName)
                .put("versionName", pkg.versionName ?: "1.0")
                .put("sdkInt", Build.VERSION.SDK_INT)
                .put("hasFlash", hasFlash)
                .put("isDarkMode", night)
                .toString()
        } catch (_: Exception) {
            "{}"
        }
    }

    private var activeCameraDialog: Dialog? = null
    private var activeImageCapture: ImageCapture? = null
    private var activeCameraProvider: ProcessCameraProvider? = null
    private var activeFacingBack: Boolean = true
    private var activeMapDialog: Dialog? = null

    private fun evalJsCallback(fnName: String, argJsonOrString: String) {
        activity.runOnUiThread {
            try {
                val wv = webViewProvider() ?: return@runOnUiThread
                wv.evaluateJavascript("if (window.$fnName) window.$fnName($argJsonOrString);", null)
            } catch (_: Exception) {
            }
        }
    }

    @JavascriptInterface
    fun requestCameraPermission(): Boolean {
        val camOk = activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (camOk) return true
        activity.runOnUiThread {
            activity.requestPermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), 4101)
        }
        return false
    }

    @JavascriptInterface
    fun openCameraPreview(facing: String): Boolean {
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestCameraPermission()
            toast("Izinkan akses kamera terlebih dahulu")
            return false
        }
        activeFacingBack = facing.lowercase() != "front"
        activity.runOnUiThread {
            try {
                closeCameraPreviewInternal()
                val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
                val root = FrameLayout(activity).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
                val previewView = PreviewView(activity).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
                root.addView(previewView)

                val controls = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    setPadding(24, 24, 24, 40)
                    setBackgroundColor(android.graphics.Color.argb(120, 0, 0, 0))
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM
                    )
                }

                val switchBtn = Button(activity).apply {
                    text = "Putar"
                    setOnClickListener {
                        activeFacingBack = !activeFacingBack
                        bindCameraX(previewView)
                    }
                }
                val captureBtn = Button(activity).apply {
                    text = "Ambil Foto"
                    setOnClickListener { capturePhotoInternal() }
                }
                val closeBtn = Button(activity).apply {
                    text = "Tutup"
                    setOnClickListener { closeCameraPreviewInternal() }
                }

                controls.addView(switchBtn)
                controls.addView(captureBtn)
                controls.addView(closeBtn)
                root.addView(controls)

                dialog.setContentView(root)
                dialog.setOnDismissListener {
                    try { activeCameraProvider?.unbindAll() } catch (_: Exception) {}
                    activeCameraDialog = null
                    activeImageCapture = null
                }
                activeCameraDialog = dialog
                dialog.show()
                bindCameraX(previewView)
            } catch (e: Exception) {
                toast("Gagal buka CameraX: " + (e.message ?: "error"))
            }
        }
        return true
    }

    private fun bindCameraX(previewView: PreviewView) {
        val owner = activity as? LifecycleOwner ?: return
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            try {
                val provider = future.get()
                activeCameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                activeImageCapture = imageCapture
                val selector = if (activeFacingBack) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(owner, selector, preview, imageCapture)
            } catch (e: Exception) {
                toast("CameraX bind error: " + (e.message ?: "error"))
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    private fun capturePhotoInternal() {
        val capture = activeImageCapture ?: run {
            toast("Kamera belum siap")
            return
        }
        val dir = File(activity.filesDir, "photos").apply { mkdirs() }
        val file = File(dir, "img_" + System.currentTimeMillis() + ".jpg")
        val opts = ImageCapture.OutputFileOptions.Builder(file).build()
        capture.takePicture(
            opts,
            ContextCompat.getMainExecutor(activity),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    toast("Foto tersimpan: " + file.name)
                    evalJsCallback("onCameraPhoto", JSONObject.quote(file.absolutePath))
                }

                override fun onError(exception: ImageCaptureException) {
                    toast("Gagal foto: " + (exception.message ?: "error"))
                    evalJsCallback("onCameraPhoto", "null")
                }
            }
        )
    }

    private fun closeCameraPreviewInternal() {
        try { activeCameraProvider?.unbindAll() } catch (_: Exception) {}
        try { activeCameraDialog?.dismiss() } catch (_: Exception) {}
        activeCameraDialog = null
        activeImageCapture = null
    }

    @JavascriptInterface
    fun capturePhoto(): String {
        if (activeImageCapture == null) {
            return JSONObject().put("ok", false).put("error", "Camera preview belum dibuka").toString()
        }
        activity.runOnUiThread { capturePhotoInternal() }
        return JSONObject().put("ok", true).toString()
    }

    @JavascriptInterface
    fun closeCameraPreview(): Boolean {
        activity.runOnUiThread { closeCameraPreviewInternal() }
        return true
    }

    @JavascriptInterface
    fun getLocationPermissionStatus(): String {
        val fine = activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val lm = activity.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val gpsEnabled = try {
            lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true || lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
        } catch (_: Exception) {
            false
        }
        return JSONObject()
            .put("fine", fine)
            .put("coarse", coarse)
            .put("gpsEnabled", gpsEnabled)
            .toString()
    }

    @JavascriptInterface
    fun requestLocationPermission(): Boolean {
        val ok = activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (ok) return true
        activity.runOnUiThread {
            activity.requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                4102
            )
        }
        return false
    }

    @JavascriptInterface
    fun getCurrentLocation(): String {
        val fine = activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            requestLocationPermission()
            return JSONObject().put("ok", false).put("error", "PERMISSION_REQUIRED").toString()
        }
        activity.runOnUiThread {
            try {
                val client = LocationServices.getFusedLocationProviderClient(activity)
                client.lastLocation.addOnSuccessListener { last ->
                    if (last != null) {
                        val payload = JSONObject()
                            .put("ok", true)
                            .put("lat", last.latitude)
                            .put("lng", last.longitude)
                            .put("accuracy", last.accuracy.toDouble())
                            .put("provider", last.provider ?: "fused")
                            .put("time", last.time)
                        evalJsCallback("onLocationResult", payload.toString())
                    } else {
                        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                            .addOnSuccessListener { cur ->
                                if (cur != null) {
                                    val payload = JSONObject()
                                        .put("ok", true)
                                        .put("lat", cur.latitude)
                                        .put("lng", cur.longitude)
                                        .put("accuracy", cur.accuracy.toDouble())
                                        .put("provider", cur.provider ?: "fused")
                                        .put("time", cur.time)
                                    evalJsCallback("onLocationResult", payload.toString())
                                } else {
                                    evalJsCallback("onLocationResult", JSONObject().put("ok", false).put("error", "LOCATION_UNAVAILABLE").toString())
                                }
                            }
                            .addOnFailureListener { e ->
                                evalJsCallback("onLocationResult", JSONObject().put("ok", false).put("error", e.message ?: "ERROR").toString())
                            }
                    }
                }.addOnFailureListener { e ->
                    evalJsCallback("onLocationResult", JSONObject().put("ok", false).put("error", e.message ?: "ERROR").toString())
                }
            } catch (e: Exception) {
                evalJsCallback("onLocationResult", JSONObject().put("ok", false).put("error", e.message ?: "ERROR").toString())
            }
        }
        return JSONObject().put("ok", true).put("pending", true).toString()
    }

    @JavascriptInterface
    fun openNativeMap(lat: Double, lng: Double, label: String): Boolean {
        return try {
            val appInfo = activity.packageManager.getApplicationInfo(activity.packageName, PackageManager.GET_META_DATA)
            val apiKey = appInfo.metaData?.getString("com.google.android.geo.API_KEY") ?: ""
            if (apiKey.isBlank()) {
                val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(" + Uri.encode(label.ifBlank { "Lokasi" }) + ")")
                val intent = Intent(Intent.ACTION_VIEW, geoUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                activity.startActivity(intent)
                return true
            }
            activity.runOnUiThread {
                try {
                    activeMapDialog?.dismiss()
                    MapsInitializer.initialize(activity.applicationContext)
                    val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
                    val root = FrameLayout(activity)
                    val mapView = MapView(activity).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                    mapView.onCreate(null)
                    mapView.onResume()
                    mapView.getMapAsync { googleMap ->
                        val target = LatLng(lat, lng)
                        googleMap.uiSettings.isZoomControlsEnabled = true
                        googleMap.uiSettings.isCompassEnabled = true
                        googleMap.addMarker(MarkerOptions().position(target).title(label.ifBlank { "Lokasi" }))
                        googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(target, 15f))
                    }
                    val closeBtn = Button(activity).apply {
                        text = "Tutup Peta"
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP or Gravity.END
                        ).apply { setMargins(0, 48, 24, 0) }
                        setOnClickListener { dialog.dismiss() }
                    }
                    root.addView(mapView)
                    root.addView(closeBtn)
                    dialog.setContentView(root)
                    dialog.setOnDismissListener {
                        try {
                            mapView.onPause()
                            mapView.onDestroy()
                        } catch (_: Exception) {}
                        activeMapDialog = null
                    }
                    activeMapDialog = dialog
                    dialog.show()
                } catch (e: Exception) {
                    toast("Gagal buka Maps: " + (e.message ?: "error"))
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun openFilePicker(mimeType: String): Boolean {
        return try {
            val safeMime = mimeType.ifBlank { "*/*" }
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = safeMime
            }
            activity.runOnUiThread {
                try {
                    @Suppress("DEPRECATION")
                    activity.startActivityForResult(intent, 4103)
                } catch (e: Exception) {
                    toast("Gagal buka pemilih file: " + (e.message ?: "error"))
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    // ==================== FULL SAF FILE I/O BRIDGE ====================

    private fun safTreeUri(): Uri? {
        val raw = prefs.getString("saf_tree_uri", "") ?: ""
        return if (raw.isNotBlank()) try { Uri.parse(raw) } catch (_: Exception) { null } else null
    }

    private fun safFindChild(treeUri: Uri, parentUri: Uri, name: String): Triple<Uri, String, Long>? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getDocumentId(parentUri)
        )
        activity.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            ),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0))
                    val mime = c.getString(2) ?: ""
                    val size = if (c.isNull(3)) -1L else c.getLong(3)
                    return Triple(docUri, mime, size)
                }
            }
        }
        return null
    }

    private fun safResolve(treeUri: Uri, relPath: String, createParents: Boolean = false): Triple<Uri, String, Long>? {
        val clean = relPath.trim().trim('/').replace("\\", "/")
        if (clean.contains("..")) return null
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        var cur = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        if (clean.isEmpty()) return Triple(cur, DocumentsContract.Document.MIME_TYPE_DIR, -1L)
        val parts = clean.split('/').filter { it.isNotBlank() }
        for (i in parts.indices) {
            val part = parts[i]
            val found = safFindChild(treeUri, cur, part)
            if (found != null) {
                if (i == parts.lastIndex) return found
                cur = found.first
            } else if (createParents && i < parts.lastIndex) {
                cur = DocumentsContract.createDocument(
                    activity.contentResolver, cur, DocumentsContract.Document.MIME_TYPE_DIR, part
                ) ?: return null
            } else {
                return null
            }
        }
        return Triple(cur, DocumentsContract.Document.MIME_TYPE_DIR, -1L)
    }

    @JavascriptInterface
    fun pickSafFolder(): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                )
            }
            activity.runOnUiThread {
                try {
                    @Suppress("DEPRECATION")
                    activity.startActivityForResult(intent, 4104)
                } catch (e: Exception) {
                    toast("Gagal buka pemilih folder: " + (e.message ?: "error"))
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun getSafFolderInfo(): String {
        val uri = safTreeUri() ?: return JSONObject().put("picked", false).toString()
        val label = (uri.lastPathSegment ?: uri.toString()).replace("primary:", "/storage/emulated/0/")
        return JSONObject()
            .put("picked", true)
            .put("uri", uri.toString())
            .put("name", label)
            .toString()
    }

    @JavascriptInterface
    fun listSafFolder(relPath: String): String {
        return try {
            val treeUri = safTreeUri() ?: return JSONObject().put("ok", false).put("error", "FOLDER_NOT_PICKED").toString()
            val dir = safResolve(treeUri, relPath, false)
                ?: return JSONObject().put("ok", false).put("error", "PATH_NOT_FOUND").toString()
            val arr = JSONArray()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getDocumentId(dir.first)
            )
            val prefix = relPath.trim().trim('/')
            activity.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val mime = c.getString(1) ?: ""
                    val size = if (c.isNull(2)) -1L else c.getLong(2)
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val full = if (prefix.isEmpty()) name else "$prefix/$name"
                    arr.put(
                        JSONObject()
                            .put("name", name)
                            .put("path", full)
                            .put("isDir", isDir)
                            .put("size", size)
                    )
                }
            }
            JSONObject().put("ok", true).put("items", arr).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "ERROR").toString()
        }
    }

    @JavascriptInterface
    fun readSafFile(relPath: String): String {
        return try {
            val treeUri = safTreeUri() ?: return JSONObject().put("ok", false).put("error", "FOLDER_NOT_PICKED").toString()
            val target = safResolve(treeUri, relPath, false)
                ?: return JSONObject().put("ok", false).put("error", "FILE_NOT_FOUND").toString()
            val bytes = activity.contentResolver.openInputStream(target.first)?.use { it.readBytes() }
                ?: return JSONObject().put("ok", false).put("error", "READ_FAILED").toString()
            val text = String(bytes, Charsets.UTF_8)
            JSONObject().put("ok", true).put("path", relPath).put("text", text).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "ERROR").toString()
        }
    }

    @JavascriptInterface
    fun writeSafFile(relPath: String, content: String): Boolean {
        return try {
            val treeUri = safTreeUri() ?: return false
            val clean = relPath.trim().trim('/').replace("\\", "/")
            if (clean.isEmpty() || clean.contains("..")) return false
            val parts = clean.split('/').filter { it.isNotBlank() }
            if (parts.isEmpty()) return false
            val parentRel = if (parts.size > 1) parts.dropLast(1).joinToString("/") else ""
            val fileName = parts.last()
            val parent = safResolve(treeUri, parentRel, createParents = true) ?: return false
            val existing = safFindChild(treeUri, parent.first, fileName)
            val targetUri = if (existing != null) {
                existing.first
            } else {
                val created = DocumentsContract.createDocument(
                    activity.contentResolver, parent.first, "application/octet-stream", fileName
                ) ?: return false
                try {
                    var actualName: String? = null
                    activity.contentResolver.query(
                        created,
                        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                        null, null, null
                    )?.use { c -> if (c.moveToFirst()) actualName = c.getString(0) }
                    if (actualName != null && actualName != fileName) {
                        DocumentsContract.renameDocument(activity.contentResolver, created, fileName) ?: created
                    } else created
                } catch (_: Exception) { created }
            }
            activity.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: return false
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun deleteSafFile(relPath: String): Boolean {
        return try {
            val treeUri = safTreeUri() ?: return false
            val target = safResolve(treeUri, relPath, false) ?: return false
            DocumentsContract.deleteDocument(activity.contentResolver, target.first)
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun makeSafDir(relPath: String): Boolean {
        return try {
            val treeUri = safTreeUri() ?: return false
            val clean = relPath.trim().trim('/').replace("\\", "/")
            if (clean.isEmpty() || clean.contains("..")) return false
            val parts = clean.split('/').filter { it.isNotBlank() }
            val parentRel = if (parts.size > 1) parts.dropLast(1).joinToString("/") else ""
            val dirName = parts.last()
            val parent = safResolve(treeUri, parentRel, createParents = true) ?: return false
            if (safFindChild(treeUri, parent.first, dirName) != null) return true
            DocumentsContract.createDocument(
                activity.contentResolver, parent.first, DocumentsContract.Document.MIME_TYPE_DIR, dirName
            ) != null
        } catch (_: Exception) {
            false
        }
    }

}
