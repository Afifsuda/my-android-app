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


// --- GeminiOverlayManager.kt (ekstensi MainActivity) ---


internal fun MainActivity.buildGeminiOverlay() {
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
                VectorIconView(this@buildGeminiOverlay, kind, tint),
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

internal fun MainActivity.injectGeminiOverlayTweaks(view: WebView?, url: String?) {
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

internal fun MainActivity.openGeminiOverlay() {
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

internal fun MainActivity.closeGeminiOverlay() {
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

internal fun MainActivity.toggleGeminiOverlay() {
    if (::geminiOverlay.isInitialized && geminiOverlay.visibility == View.VISIBLE) {
        closeGeminiOverlay()
    } else {
        openGeminiOverlay()
    }
}
