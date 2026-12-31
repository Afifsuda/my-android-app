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
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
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

internal data class McpSnapshotFile(val path: String, val content: String, val existed: Boolean)

internal data class McpUndoSnapshot(val id: String, val label: String, val timestamp: String, val files: List<McpSnapshotFile>)

internal data class TreeNode(
    val name: String,
    val path: String,
    val isFolder: Boolean,
    val children: MutableMap<String, TreeNode> = linkedMapOf()
)

internal data class GhConfig(
    val owner: String,
    val repo: String,
    val branch: String,
    val token: String
)

internal data class McpConfig(
    val url: String,
    val token: String,
    val deviceId: String,
    val deviceName: String,
    val projectId: String
)


class MainActivity : Activity(), LifecycleOwner {
    internal val lifecycleRegistry = LifecycleRegistry(this)
    override fun getLifecycle(): Lifecycle = lifecycleRegistry

    internal val PREFS_NAME = "ide_native_prefs"
    internal val KEY_DARK = "dark"
    internal val KEY_GH_CONFIG = "ide_github_config_v1"
    internal val KEY_GH_SYNC_CACHE = "ide_github_sync_cache_v1"
    internal val REQ_PICK_FOLDER = 1042
    internal val KEY_PROJECTS = "ide_projects_v1"
    internal val KEY_MCP_CONFIG = "ide_mcp_config_v1"
    internal val KEY_MCP_DEVICE_ID = "ide_mcp_device_id_v1"
    @Volatile internal var mcpPollingActive = false
    @Volatile internal var mcpAppInForeground = true
    @Volatile internal var mcpLastActivityAt = 0L
    @Volatile internal var mcpStatusText = "Nonaktif"
    @Volatile internal var mcpOnlineText = "-"
    @Volatile internal var mcpLastSyncSeq = 0L
    @Volatile internal var mcpLastError = ""
    internal val mcpWebConsoleLogs = java.util.Collections.synchronizedList(mutableListOf<String>())
    internal val mcpShaderLogs = java.util.Collections.synchronizedList(mutableListOf<String>())
    internal val mcpUndoSnapshots = mutableListOf<McpUndoSnapshot>()
    internal var mcpSnapshotSeq = 0L
    internal val mcpMaxSnapshots = 10
    internal lateinit var mcpUrlInput: EditText
    internal lateinit var mcpTokenInput: EditText
    internal lateinit var mcpDeviceNameInput: EditText
    internal lateinit var mcpProjectIdInput: EditText
    internal lateinit var mcpDeviceIdLabel: TextView
    internal lateinit var mcpOnlineLabel: TextView
    internal lateinit var mcpToggleBtn: TextView
    internal lateinit var mcpStatusLabel: TextView
    internal var mcpPollThread: Thread? = null

    internal val templates = listOf(
        TemplateDef("kotlin", "Umum", "Kotlin", "main", "MyAndroidApp", "com.example.app", "projects/umum", "#2563EB"),
        TemplateDef("flutter", "Flutter", "Flutter", "flutter", "MyFlutterApp", "com.example.my_flutter_app", "projects/flutter", "#0EA5E9"),
        TemplateDef("rust", "Rust", "Rust", "rust", "MyRustApp", "com.example.rustapp", "projects/rust", "#F97316"),
        TemplateDef("web", "Web", "Web", "web", "MyWebApp", "com.example.webapp", "projects/web", "#10B981")
    )

    internal var isDark = false
    internal var pendingTemplate: TemplateDef = templates[0]
    internal var activeProjectId = ""
    internal var activeTemplateId = "kotlinrustide"
    internal var activeBadge = "NativeIDE"
    internal var activeProjectName = "MyNativeProject"
    internal var activePackageName = "com.example.app"
    internal var activeBranch = "nativeide"
    internal var lastBuildErrorText = ""
    internal lateinit var ghModalOverlay: FrameLayout
    internal lateinit var ghOwnerInput: EditText
    internal lateinit var ghRepoInput: EditText
    internal lateinit var ghBranchInput: EditText
    internal lateinit var ghTokenInput: EditText
    internal lateinit var buildPanel: LinearLayout
    internal lateinit var buildStatusDot: View
    internal lateinit var buildTitleText: TextView
    internal lateinit var buildLogText: TextView
    internal lateinit var buildReleasesBtn: TextView
    internal lateinit var buildCopyErrorBtn: TextView
    internal lateinit var buildDownloadApkBtn: TextView
    internal var lastReleaseApkUrl = ""
    internal var lastReleaseApkName = "app-release.apk"
    internal var activeTreeUriStr = ""
    @Volatile internal var isSyncingFromSaf = false
    internal var uiFont: Typeface = Typeface.SANS_SERIF
    internal var monoFont: Typeface = Typeface.MONOSPACE
    internal lateinit var previewBtnWrap: FrameLayout
    internal lateinit var webPreviewModal: FrameLayout
    internal lateinit var webPreviewView: WebView
    internal lateinit var webPreviewBackBtn: FrameLayout
    internal lateinit var webPreviewReloadBtn: FrameLayout
    internal var pendingWebPermRequest: android.webkit.PermissionRequest? = null
    internal var pendingWebFileCallback: android.webkit.ValueCallback<Array<Uri>>? = null
    internal val REQ_WEB_FILE_CHOOSER = 4105
    internal val REQ_WEB_GEO_PERM = 4106
    internal var pendingGeoOrigin: String? = null
    internal var pendingGeoCallback: android.webkit.GeolocationPermissions.Callback? = null
    internal var logToWebConsole: ((String, String, String) -> Unit)? = null
    internal lateinit var webPreviewDragBtn: FrameLayout
    internal lateinit var geminiOverlay: FrameLayout
    internal lateinit var geminiCard: LinearLayout
    internal lateinit var geminiWebView: WebView
    internal lateinit var geminiUrlInput: EditText
    internal var geminiLoadedOnce = false
    internal val geminiDefaultUrl = "https://gemini.google.com"
    internal val webPreviewAutoHideRunnable = Runnable {
        if (::webPreviewBackBtn.isInitialized && webPreviewBackBtn.visibility == View.VISIBLE) {
            webPreviewBackBtn.animate().alpha(0f).setDuration(220L).withEndAction {
                webPreviewBackBtn.visibility = View.GONE
            }.start()
        }
    }
    internal var pollRunnable: Runnable? = null
    internal var highlightRunnable: Runnable? = null
    internal val dirtyPaths = mutableSetOf<String>()
    internal val projectFolders = mutableSetOf<String>()
    internal val expandedFolders = mutableSetOf<String>()
    internal var creatingItemParent: String? = null
    internal var creatingItemType: String = "file"
    internal var renamingPath: String? = null
    internal var renamingType: String = "file"
    internal var activeInlineInput: EditText? = null
    internal var isRenderingTree = false
    internal lateinit var expThemeIconView: ImageView
    internal lateinit var projectBadgeBtn: TextView
    internal var activePath = "src/lib.rs"
    internal var openTabs = mutableListOf("src/lib.rs")
    internal var currentStartStep = "home"
    internal var isExplorerOpen = false
    internal var isSearchOpen = false
    internal var searchMatches = mutableListOf<Int>()
    internal var searchIndex = -1
    internal var suppressWatcher = false

    internal val uiHandler = Handler(Looper.getMainLooper())

    internal lateinit var rootFrame: FrameLayout
    internal lateinit var startScreen: FrameLayout
    internal lateinit var stepHomeView: LinearLayout
    internal lateinit var stepOpenView: LinearLayout
    internal lateinit var stepTemplatesView: LinearLayout
    internal lateinit var stepConfigView: LinearLayout

    internal lateinit var homeProjectCount: TextView
    internal lateinit var openProjectList: LinearLayout
    internal lateinit var cfgTitle: TextView
    internal lateinit var cfgAppNameInput: EditText
    internal lateinit var cfgPkgInput: EditText
    internal lateinit var cfgLocInput: EditText
    internal lateinit var cfgBranchInput: EditText
    internal lateinit var cfgErrorText: TextView

    internal lateinit var editorScreen: FrameLayout
    internal lateinit var explorerDrawer: LinearLayout
    internal lateinit var fileTreeContainer: LinearLayout
    internal lateinit var tabBarContainer: LinearLayout
    internal lateinit var cfWorkerBar: LinearLayout
    internal lateinit var searchCapsule: LinearLayout
    internal lateinit var searchInput: EditText
    internal lateinit var searchCountLabel: TextView
    internal lateinit var lineNumbersView: TextView
    internal lateinit var codeEditor: EditText
    internal lateinit var menuButton: TextView
    internal lateinit var projectLabel: TextView
    internal lateinit var undoIconView: ImageView
    internal lateinit var redoIconView: ImageView
    internal lateinit var searchBtnWrap: FrameLayout
    internal lateinit var searchIconView: ImageView

    // Exact palette matching styles.css (Light & Dark)
    internal fun bgBase() = if (isDark) Color.parseColor("#22272E") else Color.WHITE
    internal fun bgCard() = if (isDark) Color.parseColor("#2D333B") else Color.WHITE
    internal fun bgSubtle() = if (isDark) Color.parseColor("#22272E") else Color.parseColor("#F8FAFC")
    internal fun bgSoftHover() = if (isDark) Color.parseColor("#373E47") else Color.parseColor("#E2E8F0")
    internal fun borderColor() = if (isDark) Color.parseColor("#444C56") else Color.parseColor("#E2E8F0")
    internal fun textPrimary() = if (isDark) Color.parseColor("#CDD9E5") else Color.parseColor("#1E293B")
    internal fun textBody() = if (isDark) Color.parseColor("#ADBAC7") else Color.parseColor("#334155")
    internal fun textMuted() = if (isDark) Color.parseColor("#768390") else Color.parseColor("#64748B")
    internal fun textSub() = if (isDark) Color.parseColor("#909DAB") else Color.parseColor("#64748B")
    internal fun accentBlue() = Color.parseColor("#2563EB")
    internal fun accentBlueSoft() = if (isDark) Color.parseColor("#253652") else Color.parseColor("#EFF6FF")
    internal fun accentBlueBorder() = if (isDark) Color.parseColor("#3B82F6") else Color.parseColor("#BFDBFE")
    internal fun accentBlueText() = if (isDark) Color.parseColor("#93C5FD") else Color.parseColor("#1D4ED8")
    internal fun accentIndigoSoft() = if (isDark) Color.parseColor("#272B47") else Color.parseColor("#EEF2FF")
    internal fun accentIndigoBorder() = if (isDark) Color.parseColor("#6366F1") else Color.parseColor("#A5B4FC")
    internal fun accentIndigoText() = if (isDark) Color.parseColor("#A5B4FC") else Color.parseColor("#4338CA")
    internal fun dangerText() = if (isDark) Color.parseColor("#FB7185") else Color.parseColor("#E11D48")

    internal fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v.toFloat(),
        resources.displayMetrics
    ).toInt()

    internal fun roundedBox(fill: Int, stroke: Int, radiusDp: Int, strokeDp: Int = 1): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), stroke)
        }
    }

    internal fun roundedRipple(
        fill: Int,
        stroke: Int,
        radiusDp: Int,
        strokeDp: Int = 1,
        rippleColor: Int = if (isDark) Color.parseColor("#33FFFFFF") else Color.parseColor("#240F172A")
    ): Drawable {
        val content = roundedBox(fill, stroke, radiusDp, strokeDp)
        val mask = roundedBox(Color.WHITE, Color.TRANSPARENT, radiusDp, 0)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
    }

    internal fun attachPressFeedback(view: View, pressScale: Float = 0.96f, pressAlpha: Float = 0.85f) {
        view.isClickable = true
        view.isFocusable = true
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(pressScale).scaleY(pressScale).alpha(pressAlpha).setDuration(90).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start()
                }
            }
            false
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








    internal fun ensureFoldersForPath(path: String) {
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

    internal fun persistAllFilesToSavedProject() {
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


    internal fun toggleTheme() {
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

    // Helper cek inisialisasi lateinit var untuk file ekstensi
    internal fun _isInit_buildLogText(): Boolean = ::buildLogText.isInitialized
    internal fun _isInit_buildTitleText(): Boolean = ::buildTitleText.isInitialized
    internal fun _isInit_codeEditor(): Boolean = ::codeEditor.isInitialized
    internal fun _isInit_geminiOverlay(): Boolean = ::geminiOverlay.isInitialized
    internal fun _isInit_geminiUrlInput(): Boolean = ::geminiUrlInput.isInitialized
    internal fun _isInit_geminiWebView(): Boolean = ::geminiWebView.isInitialized
    internal fun _isInit_mcpDeviceIdLabel(): Boolean = ::mcpDeviceIdLabel.isInitialized
    internal fun _isInit_mcpDeviceNameInput(): Boolean = ::mcpDeviceNameInput.isInitialized
    internal fun _isInit_mcpOnlineLabel(): Boolean = ::mcpOnlineLabel.isInitialized
    internal fun _isInit_mcpProjectIdInput(): Boolean = ::mcpProjectIdInput.isInitialized
    internal fun _isInit_mcpStatusLabel(): Boolean = ::mcpStatusLabel.isInitialized
    internal fun _isInit_mcpToggleBtn(): Boolean = ::mcpToggleBtn.isInitialized
    internal fun _isInit_mcpTokenInput(): Boolean = ::mcpTokenInput.isInitialized
    internal fun _isInit_mcpUrlInput(): Boolean = ::mcpUrlInput.isInitialized
    internal fun _isInit_previewBtnWrap(): Boolean = ::previewBtnWrap.isInitialized
    internal fun _isInit_redoIconView(): Boolean = ::redoIconView.isInitialized
    internal fun _isInit_searchBtnWrap(): Boolean = ::searchBtnWrap.isInitialized
    internal fun _isInit_searchIconView(): Boolean = ::searchIconView.isInitialized
    internal fun _isInit_undoIconView(): Boolean = ::undoIconView.isInitialized
    internal fun _isInit_webPreviewBackBtn(): Boolean = ::webPreviewBackBtn.isInitialized
    internal fun _isInit_webPreviewModal(): Boolean = ::webPreviewModal.isInitialized
    internal fun _isInit_webPreviewReloadBtn(): Boolean = ::webPreviewReloadBtn.isInitialized
    internal fun _isInit_webPreviewView(): Boolean = ::webPreviewView.isInitialized
    internal fun _isInit_cfWorkerBar(): Boolean = ::cfWorkerBar.isInitialized

}

// Simple crisp vector icons (plus, folder, back) rendered natively via Canvas
class VectorIconView(context: Context, private val kind: String, color: Int) : View(context) {
    internal val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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

    internal val prefs by lazy { activity.getSharedPreferences("web_bridge_prefs", Context.MODE_PRIVATE) }
    internal var tts: TextToSpeech? = null
    internal var ttsReady = false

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

    internal var activeCameraDialog: Dialog? = null
    internal var activeImageCapture: ImageCapture? = null
    internal var activeCameraProvider: ProcessCameraProvider? = null
    internal var activeFacingBack: Boolean = true
    internal var activeMapDialog: Dialog? = null

    internal fun evalJsCallback(fnName: String, argJsonOrString: String) {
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

    internal fun bindCameraX(previewView: PreviewView) {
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

    internal fun capturePhotoInternal() {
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

    internal fun closeCameraPreviewInternal() {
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

    internal fun safTreeUri(): Uri? {
        val raw = prefs.getString("saf_tree_uri", "") ?: ""
        return if (raw.isNotBlank()) try { Uri.parse(raw) } catch (_: Exception) { null } else null
    }

    internal fun safFindChild(treeUri: Uri, parentUri: Uri, name: String): Triple<Uri, String, Long>? {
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

    internal fun safResolve(treeUri: Uri, relPath: String, createParents: Boolean = false): Triple<Uri, String, Long>? {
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
