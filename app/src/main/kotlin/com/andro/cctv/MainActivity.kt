package com.andro.cctv

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private lateinit var rootLayout: FrameLayout
    private lateinit var viewerBg: LandscapeBgView
    private lateinit var viewerCapsule: CapsuleLayout
    private lateinit var senderOverlay: SenderOverlayView

    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureEdgeToEdge()

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            clipChildren = false
            clipToPadding = false
        }

        // Area Konten Utama (.bg-main)
        viewerBg = LandscapeBgView(this) { showSenderScreen() }
        rootLayout.addView(
            viewerBg,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Capsule UI di pojok kanan atas (#viewer-button)
        viewerCapsule = CapsuleLayout(this).apply {
            val micBtn = CircleIconButton(
                context = this@MainActivity,
                icon = SvgIcon.MIC,
                isMomentary = true,
                activeBgColor = 0xFF0F172A.toInt(),
                activeInsetShadowColor = 0x40000000, // rgba(0, 0, 0, 0.25)
                activeInsetBlurDp = 2f,
                description = "Mikrofon (Tahan untuk bicara)"
            )
            val flashBtn = CircleIconButton(
                context = this@MainActivity,
                icon = SvgIcon.FLASHLIGHT,
                isMomentary = false,
                activeBgColor = 0xFF007AFF.toInt(),
                activeOuterShadowColor = 0x47007AFF, // rgba(0, 122, 255, 0.28)
                description = "Senter (On/Off)"
            )
            addCapsuleButton(micBtn)
            addCapsuleButton(flashBtn, gapBeforeDp = 8f)
        }
        rootLayout.addView(
            viewerCapsule,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            )
        )

        // Layar #sender (hidden awal, tampil setelah tahan area canvas 600ms)
        senderOverlay = SenderOverlayView(this) { showViewerScreen() }.apply {
            visibility = View.GONE
        }
        rootLayout.addView(
            senderOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        rootLayout.setOnApplyWindowInsetsListener { _, insets ->
            val safe = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            insetTop = safe.top
            insetRight = safe.right
            insetBottom = safe.bottom
            applySafeAreaOffsets()
            insets
        }

        setContentView(rootLayout)
        window.insetsController?.setSystemBarsAppearance(
            0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        )
        applySafeAreaOffsets()
        rootLayout.requestApplyInsets()
        viewerBg.loadImage(LANDSCAPE_IMAGE_URL)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rootLayout.requestApplyInsets()
        applySafeAreaOffsets()
    }

    override fun onDestroy() {
        viewerBg.release()
        senderOverlay.cancelPending()
        super.onDestroy()
    }

    private fun configureEdgeToEdge() {
        window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun applySafeAreaOffsets() {
        val density = resources.displayMetrics.density
        val widthDp = resources.displayMetrics.widthPixels / density
        val edgeDp = if (widthDp >= 640f) 24f else 16f
        val edgePx = (edgeDp * density).roundToInt()
        val shadowPad = viewerCapsule.shadowPadPx

        val capsuleLp = viewerCapsule.layoutParams as FrameLayout.LayoutParams
        capsuleLp.topMargin = insetTop + edgePx - shadowPad
        capsuleLp.rightMargin = insetRight + edgePx - shadowPad
        viewerCapsule.layoutParams = capsuleLp

        val senderPad = (24f * density).roundToInt()
        senderOverlay.setPadding(
            senderPad,
            senderPad + insetTop,
            senderPad,
            senderPad + insetBottom
        )
    }

    private fun showSenderScreen() {
        viewerCapsule.visibility = View.GONE
        viewerBg.visibility = View.GONE
        senderOverlay.visibility = View.VISIBLE
    }

    private fun showViewerScreen() {
        senderOverlay.visibility = View.GONE
        viewerCapsule.visibility = View.VISIBLE
        viewerBg.visibility = View.VISIBLE
    }

    companion object {
        private const val LANDSCAPE_IMAGE_URL =
            "https://images.unsplash.com/photo-1506744038136-46273834b3fb?auto=format&fit=crop&w=1600&h=900&q=85"
    }
}

private class LongPressHandler(
    context: Context,
    private val delayMs: Long = 600L,
    toleranceDp: Float = 10f,
    private val onHold: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val tolerancePx = dpToPx(context, toleranceDp)
    private var startX = 0f
    private var startY = 0f
    private var armed = false

    private val trigger = Runnable {
        if (armed) {
            armed = false
            onHold()
        }
    }

    fun onTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancel()
                startX = event.x
                startY = event.y
                armed = true
                handler.postDelayed(trigger, delayMs)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (armed) {
                    val dx = abs(event.x - startX)
                    val dy = abs(event.y - startY)
                    if (dx > tolerancePx || dy > tolerancePx) {
                        cancel()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cancel()
                return true
            }
        }
        return false
    }

    fun cancel() {
        armed = false
        handler.removeCallbacks(trigger)
    }
}

private class LandscapeBgView(
    context: Context,
    onLongPress: () -> Unit
) : View(context) {

    private val longPress = LongPressHandler(context, 600L, 10f, onLongPress)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destRect = RectF()

    @Volatile private var bitmap: Bitmap? = null
    @Volatile private var released = false
    @Volatile private var activeConn: HttpURLConnection? = null
    private var loadThread: Thread? = null

    init {
        setBackgroundColor(Color.BLACK)
        contentDescription = "Pemandangan alam landscape"
    }

    fun loadImage(urlString: String) {
        loadThread = Thread({
            var currentUrl = urlString
            var conn: HttpURLConnection? = null
            try {
                repeat(5) {
                    val next = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 10_000
                        readTimeout = 12_000
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", "AndroCCTV/1.0")
                    }
                    conn = next
                    activeConn = next
                    val code = next.responseCode
                    if (code in 301..308 && code != 304) {
                        val location = next.getHeaderField("Location")
                        next.disconnect()
                        if (location.isNullOrBlank()) return@Thread
                        currentUrl = URL(URL(currentUrl), location).toString()
                    } else if (code == HttpURLConnection.HTTP_OK) {
                        val decoded = next.inputStream.use { BitmapFactory.decodeStream(it) }
                        if (!released && decoded != null) {
                            post {
                                if (released) {
                                    decoded.recycle()
                                } else {
                                    bitmap?.recycle()
                                    bitmap = decoded
                                    invalidate()
                                }
                            }
                        }
                        return@Thread
                    } else {
                        return@Thread
                    }
                }
            } catch (_: Exception) {
                // Tanpa fallback sesuai versi web
            } finally {
                runCatching { conn?.disconnect() }
                if (activeConn === conn) activeConn = null
            }
        }, "LandscapeLoader").apply {
            isDaemon = true
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        if (bmp.isRecycled || width <= 0 || height <= 0) return

        val viewW = width.toFloat()
        val viewH = height.toFloat()
        val targetAspect = 16f / 9f

        // Box 16:9 terpusat yang memenuhi max-width/max-height 100%
        val boxW: Float
        val boxH: Float
        if (viewW / viewH > targetAspect) {
            boxH = viewH
            boxW = boxH * targetAspect
        } else {
            boxW = viewW
            boxH = boxW / targetAspect
        }

        // object-fit: contain di dalam box 16:9
        val scale = min(boxW / bmp.width.toFloat(), boxH / bmp.height.toFloat())
        val drawW = bmp.width * scale
        val drawH = bmp.height * scale
        val left = (viewW - drawW) * 0.5f
        val top = (viewH - drawH) * 0.5f
        destRect.set(left, top, left + drawW, top + drawH)

        canvas.drawBitmap(bmp, null, destRect, bitmapPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return longPress.onTouch(event)
    }

    fun release() {
        released = true
        longPress.cancel()
        runCatching { activeConn?.disconnect() }
        loadThread?.interrupt()
        bitmap?.recycle()
        bitmap = null
    }
}

private class SenderOverlayView(
    context: Context,
    onLongPressEmptyArea: () -> Unit
) : FrameLayout(context) {

    private val longPress = LongPressHandler(context, 600L, 10f, onLongPressEmptyArea)

    init {
        setBackgroundColor(Color.BLACK)
        clipChildren = false
        clipToPadding = false
        isClickable = true
        isFocusable = true

        val capsule = CapsuleLayout(context).apply {
            addCapsuleButton(SenderCapsuleButton(context))
        }
        addView(
            capsule,
            LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return longPress.onTouch(event)
    }

    fun cancelPending() {
        longPress.cancel()
    }
}
