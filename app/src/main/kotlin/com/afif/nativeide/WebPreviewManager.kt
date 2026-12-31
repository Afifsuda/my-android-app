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


// --- WebPreviewManager.kt (ekstensi MainActivity) ---


internal fun MainActivity.showWebPreviewControls() {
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

internal fun MainActivity.closeWebLivePreview() {
    uiHandler.removeCallbacks(webPreviewAutoHideRunnable)
    if (::webPreviewModal.isInitialized) {
        webPreviewModal.visibility = View.GONE
    }
    try { NativeCore.nativeStopServer() } catch (_: Throwable) {}
}

internal fun MainActivity.launchWebFileChooser(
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

internal fun MainActivity.buildWebPreviewModal() {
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
                    Toast.makeText(this@buildWebPreviewModal, "Tidak bisa membuka unduhan.", Toast.LENGTH_SHORT).show()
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
        addJavascriptInterface(PreviewAndroidBridge(this@buildWebPreviewModal) { webPreviewView }, "AndroidBridge")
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

internal fun MainActivity.webStaticDir(): File {
    val id = activeProjectId.ifBlank { "default" }.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    return File(filesDir, "web_static/$id").apply { mkdirs() }
}

internal fun MainActivity.renderWebPreviewContent() {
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

internal fun MainActivity.openWebLivePreview() {
    if (!::webPreviewModal.isInitialized) buildWebPreviewModal()
    renderWebPreviewContent()
    webPreviewModal.visibility = View.VISIBLE
    webPreviewModal.bringToFront()
    webPreviewModal.requestLayout()
    showWebPreviewControls()
}
