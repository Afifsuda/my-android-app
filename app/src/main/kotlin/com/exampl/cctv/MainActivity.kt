package com.exampl.cctv

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private val PERMISSION_REQUEST_CODE = 101

    // Gunakan domain virtual HTTPS agar WebRTC (kamera/mic/PeerJS) dianggap Secure Context!
    private val BASE_HOST = "appassets.androidplatform.net"
    private val URL_PEMANTAU = "https://$BASE_HOST/www/index.html"
    private val URL_PENGIRIM = "https://$BASE_HOST/www/sender.html"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        setupWebView()
        requestNeededPermissions()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        @Suppress("DEPRECATION")
        settings.allowUniversalAccessFromFileURLs = true
        settings.mediaPlaybackRequiresUserGesture = false // Bebas blokir autoplay audio/video!
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

        webView.webViewClient = object : WebViewClient() {
            // Sajikan file lokal dari folder assets/ melalui origin HTTPS virtual
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val uri = request.url
                if (uri.host == BASE_HOST) {
                    val assetPath = uri.path?.removePrefix("/") ?: return null
                    return try {
                        val inputStream = assets.open(assetPath)
                        val mimeType = when {
                            assetPath.endsWith(".html") -> "text/html"
                            assetPath.endsWith(".js") -> "application/javascript"
                            assetPath.endsWith(".css") -> "text/css"
                            assetPath.endsWith(".json") -> "application/json"
                            assetPath.endsWith(".png") -> "image/png"
                            assetPath.endsWith(".svg") -> "image/svg+xml"
                            else -> "application/octet-stream"
                        }
                        WebResourceResponse(mimeType, "UTF-8", inputStream)
                    } catch (e: Exception) {
                        null
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            // Otomatis izinkan kamera & mikrofon untuk WebRTC di dalam APK
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    request.grant(request.resources)
                }
            }
        }
    }

    private fun startByDeviceModel() {
        val model = Build.MODEL.lowercase()
        val isPengirim = model.contains("2007")
        val isPemantau = model.contains("1901")

        if (isPengirim) {
            // Jalankan Foreground Service agar HP RAM 3GB tidak membunuh aplikasi di background
            val serviceIntent = Intent(this, CctvService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            webView.loadUrl(URL_PENGIRIM)
        } else if (isPemantau) {
            webView.loadUrl(URL_PEMANTAU)
        } else {
            // Fallback jika dites di HP lain: default ke pemantau
            webView.loadUrl(URL_PEMANTAU)
        }
    }

    private fun requestNeededPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            startByDeviceModel()
        } else {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), PERMISSION_REQUEST_CODE)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            startByDeviceModel()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
