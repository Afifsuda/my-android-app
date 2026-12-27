package com.example.webapp

import android.Manifest
import android.app.Dialog
import android.location.LocationManager
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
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
import android.annotation.SuppressLint
import android.app.Activity
import java.util.Locale
import android.view.WindowManager
import android.view.WindowInsetsController
import android.speech.tts.TextToSpeech
import android.provider.Settings
import android.os.Environment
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
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import androidx.webkit.WebViewAssetLoader
import android.widget.Toast
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity(), LifecycleOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    override fun getLifecycle(): Lifecycle = lifecycleRegistry
    private lateinit var webView: WebView
    private var pendingWebPermissionRequest: PermissionRequest? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#22272E"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): android.webkit.WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                        ?: super.shouldInterceptRequest(view, request)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    runOnUiThread {
                        val allowedResources = request.resources.filter {
                            it == PermissionRequest.RESOURCE_VIDEO_CAPTURE ||
                                it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
                        }
                        if (allowedResources.isEmpty()) {
                            request.deny()
                            return@runOnUiThread
                        }

                        val missingPermissions = mutableListOf<String>()
                        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in allowedResources &&
                            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                        ) {
                            missingPermissions.add(Manifest.permission.CAMERA)
                        }
                        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in allowedResources &&
                            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                        ) {
                            missingPermissions.add(Manifest.permission.RECORD_AUDIO)
                        }

                        if (missingPermissions.isEmpty()) {
                            request.grant(allowedResources.toTypedArray())
                        } else {
                            pendingWebPermissionRequest?.deny()
                            pendingWebPermissionRequest = request
                            requestPermissions(missingPermissions.toTypedArray(), 4105)
                        }
                    }
                }

                override fun onPermissionRequestCanceled(request: PermissionRequest) {
                    if (pendingWebPermissionRequest === request) {
                        pendingWebPermissionRequest = null
                    }
                }
            }
            addJavascriptInterface(AndroidBridge(this@MainActivity) { webView }, "AndroidBridge")
            loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
        }

        setContentView(webView)
    }


    override fun onStart() {
        super.onStart()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    }

    override fun onResume() {
        super.onResume()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onPause() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        super.onPause()
    }

    override fun onStop() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onStop()
    }

    override fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 4105) {
            val request = pendingWebPermissionRequest
            pendingWebPermissionRequest = null
            if (request != null) {
                val requestedResources = request.resources.filter {
                    it == PermissionRequest.RESOURCE_VIDEO_CAPTURE ||
                        it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
                }
                val cameraGranted =
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE !in requestedResources ||
                        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                val audioGranted =
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE !in requestedResources ||
                        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

                if (requestedResources.isNotEmpty() && cameraGranted && audioGranted) {
                    request.grant(requestedResources.toTypedArray())
                } else {
                    request.deny()
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 4103) {
            handleFilePickerResult(resultCode, data, if (this::webView.isInitialized) webView else null)
        }
        if (requestCode == 4104) {
            handleSafFolderResult(resultCode, data, if (this::webView.isInitialized) webView else null)
        }
    }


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

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (this::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }
}

class AndroidBridge(private val activity: Activity, private val webViewProvider: () -> WebView? = { null }) {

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