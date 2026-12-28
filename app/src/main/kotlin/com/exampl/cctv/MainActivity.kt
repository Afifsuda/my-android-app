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
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private val PERMISSION_REQUEST_CODE = 101
    private val LOCAL_PORT = 8080
    private var serverSocket: ServerSocket? = null

    // Localhost asli di dalam APK (menyajikan folder app/src/main/assets/www/)
    private val URL_PEMANTAU = "http://localhost:$LOCAL_PORT/index.html"
    private val URL_PENGIRIM = "http://localhost:$LOCAL_PORT/sender.html"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        startLocalServer()

        webView = WebView(this)
        setContentView(webView)

        setupWebView()
        requestNeededPermissions()
    }

    private fun startLocalServer() {
        thread(isDaemon = true) {
            try {
                serverSocket = ServerSocket(LOCAL_PORT, 50, InetAddress.getByName("127.0.0.1"))
                while (serverSocket?.isClosed == false) {
                    val client = serverSocket?.accept() ?: break
                    thread(isDaemon = true) {
                        try {
                            client.use { socket ->
                                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                                val requestLine = reader.readLine() ?: return@use
                                val pathPart = requestLine.split(" ").getOrNull(1) ?: "/index.html"
                                val cleanPath = pathPart.substringBefore("?").removePrefix("/").ifEmpty { "index.html" }

                                val assetPath = "www/$cleanPath"
                                val out = socket.getOutputStream()
                                try {
                                    val bytes = assets.open(assetPath).use { it.readBytes() }
                                    val mime = when {
                                        cleanPath.endsWith(".html") -> "text/html; charset=utf-8"
                                        cleanPath.endsWith(".js") -> "application/javascript; charset=utf-8"
                                        cleanPath.endsWith(".css") -> "text/css; charset=utf-8"
                                        cleanPath.endsWith(".json") -> "application/json; charset=utf-8"
                                        cleanPath.endsWith(".png") -> "image/png"
                                        cleanPath.endsWith(".svg") -> "image/svg+xml"
                                        else -> "application/octet-stream"
                                    }
                                    val header = "HTTP/1.1 200 OK\r\n" +
                                        "Content-Type: $mime\r\n" +
                                        "Content-Length: ${bytes.size}\r\n" +
                                        "Connection: close\r\n\r\n"
                                    out.write(header.toByteArray())
                                    out.write(bytes)
                                    out.flush()
                                } catch (e: Exception) {
                                    val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                    out.write(notFound.toByteArray())
                                    out.flush()
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {}
        }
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

        webView.webViewClient = WebViewClient()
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
        try {
            serverSocket?.close()
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
