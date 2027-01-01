package app.cctv.hd

import android.app.Activity
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Port 1:1 dari index.html ke Kotlin native murni (tanpa Material 3 / Jetpack Compose).
 * Mencakup:
 * - Canvas gambar landscape 16:9 di tengah layar berlatar #000000
 * - #viewer-button di pojok kanan atas yang dinamis mengikuti safe area / display cutout
 * - Capsule UI dengan tombol Mic (Push to Talk) dan Flashlight (On/Off toggle)
 * - Layar #sender dengan tombol tunggal bergaya kapsul yang sama
 * - Long-press 600ms (toleransi geser 10px) untuk berpindah antara Viewer dan Sender
 */
class MainActivity : Activity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val imageExecutor = Executors.newSingleThreadExecutor()

    private lateinit var rootLayout: FrameLayout
    private lateinit var viewerCanvas: FrameLayout
    private lateinit var viewerImageView: ImageView
    private lateinit var viewerButtonContainer: FrameLayout
    private lateinit var senderScreen: FrameLayout

    private lateinit var micBtn: FrameLayout
    private lateinit var micIcon: SvgIconView
    private lateinit var flashBtn: FrameLayout
    private lateinit var flashIcon: SvgIconView

    private lateinit var senderStreamBtn: LinearLayout
    private lateinit var senderStreamIcon: SvgIconView
    private lateinit var senderStreamLabel: TextView

    private var isFlashOn = false
    private var isStreaming = false

    private val imageUrl =
        "https://images.unsplash.com/photo-1506744038136-46273834b3fb?auto=format&fit=crop&w=1600&h=900&q=85"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Konfigurasi edge-to-edge agar inset safe area dapat dihitung dinamis
        configureEdgeToEdge()

        // Root layout hitam solid (#000000)
        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Area Konten Utama (.bg-main)
        viewerCanvas = createViewerCanvas()
        rootLayout.addView(viewerCanvas)

        // 2. Capsule UI di pojok kanan atas (#viewer-button)
        viewerButtonContainer = createViewerButton()
        rootLayout.addView(viewerButtonContainer)

        // 3. Layar #sender (default tersembunyi / View.GONE)
        senderScreen = createSenderScreen()
        rootLayout.addView(senderScreen)

        setContentView(rootLayout)

        // Sembunyikan system bars setelah DecorView terpasang agar tidak force close
        rootLayout.post {
            hideSystemBars()
        }

        // Terapkan safe-area insets secara dinamis (mirip env(safe-area-inset-*))
        applyDynamicInsets()

        // Pasang gestur long-press 600ms
        attachLongPress(viewerCanvas, 600L) {
            showSenderScreen()
        }
        attachLongPress(senderScreen, 600L, ignoreView = senderStreamBtn) {
            showViewerScreen()
        }

        // Muat gambar landscape dari URL
        loadLandscapeImage(imageUrl)
    }

    override fun onDestroy() {
        super.onDestroy()
        imageExecutor.shutdownNow()
        mainHandler.removeCallbacksAndMessages(null)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    /**
     * Membuat tampilan .bg-main dengan ImageView rasio 16:9 fitCenter tanpa sudut melengkung.
     */
    private fun createViewerCanvas(): FrameLayout {
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            isClickable = true
        }

        viewerImageView = object : ImageView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxW = MeasureSpec.getSize(widthMeasureSpec)
                val maxH = MeasureSpec.getSize(heightMeasureSpec)
                val aspect = 16f / 9f

                val measuredW: Int
                val measuredH: Int
                if (maxW.toFloat() / maxH.toFloat() > aspect) {
                    // Layar lebih lebar dari 16:9 (mis. 19.3:9): ikuti tinggi, tidak di-zoom
                    measuredH = maxH
                    measuredW = (maxH * aspect).roundToInt()
                } else {
                    // Layar lebih sempit / portrait: penuhi ujung kiri-kanan layar
                    measuredW = maxW
                    measuredH = (maxW / aspect).roundToInt()
                }
                setMeasuredDimension(measuredW, measuredH)
            }
        }.apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Pemandangan alam landscape"
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }

        container.addView(viewerImageView)
        return container
    }

    /**
     * Membuat wadah #viewer-button dengan Capsule UI (Mic Push-to-Talk & Flashlight Toggle).
     */
    private fun createViewerButton(): FrameLayout {
        val wrapper = FrameLayout(this).apply {
            val lp = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            )
            layoutParams = lp
            clipToPadding = false
            clipChildren = false
        }

        val capsule = createCapsuleLayout()

        // Tombol Mic (Push to Talk)
        micIcon = SvgIconView(this, SvgIconView.IconType.MIC, Color.parseColor("#334155"))
        micBtn = createCircleButton(micIcon).apply {
            contentDescription = "Mikrofon (Tahan untuk bicara)"
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                        setMicActive(true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        setMicActive(false)
                        true
                    }
                    else -> false
                }
            }
        }

        // Jarak antar tombol di dalam kapsul (gap: 8px)
        val micLp = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
            marginEnd = dp(8)
        }
        micBtn.layoutParams = micLp

        // Tombol Flashlight (On/Off Toggle)
        flashIcon = SvgIconView(this, SvgIconView.IconType.FLASH, Color.parseColor("#334155"))
        flashBtn = createCircleButton(flashIcon).apply {
            contentDescription = "Senter (On/Off)"
            setOnClickListener {
                isFlashOn = !isFlashOn
                updateFlashState()
            }
        }
        flashBtn.layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))

        capsule.addView(micBtn)
        capsule.addView(flashBtn)
        wrapper.addView(capsule)

        return wrapper
    }

    /**
     * Membuat layar #sender dengan satu tombol kapsul di tengah.
     */
    private fun createSenderScreen(): FrameLayout {
        val screen = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        val capsule = createCapsuleLayout()

        senderStreamBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(44)
            setPadding(dp(22), 0, dp(22), 0)
            background = createPillButtonDefaultDrawable()
            elevation = dpF(2f)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(44)
            )
        }

        senderStreamIcon = SvgIconView(
            this,
            SvgIconView.IconType.CAMERA,
            Color.parseColor("#334155")
        ).apply {
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                marginEnd = dp(10)
            }
        }

        senderStreamLabel = TextView(this).apply {
            text = "Mulai Kamera & Audio"
            setTextColor(Color.parseColor("#334155"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = -0.01f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        senderStreamBtn.addView(senderStreamIcon)
        senderStreamBtn.addView(senderStreamLabel)

        senderStreamBtn.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(100).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
                }
            }
            false
        }

        senderStreamBtn.setOnClickListener {
            isStreaming = !isStreaming
            updateSenderStreamState()
        }

        capsule.addView(senderStreamBtn)
        capsule.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )

        screen.addView(capsule)
        return screen
    }

    /**
     * Membuat wadah kapsul (.capsule) dengan gradasi abu-abu lembut dan border tipis.
     */
    private fun createCapsuleLayout(): LinearLayout {
        val capsuleDrawable = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#E2E8F0"),
                Color.parseColor("#E6CBD5E1")
            )
        ).apply {
            cornerRadius = dpF(9999f)
            setStroke(dp(1), Color.parseColor("#5994A3B8"))
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = capsuleDrawable
            elevation = dpF(6f)
            clipToPadding = false
            clipChildren = false
        }
    }

    /**
     * Membuat tombol bulat (.circle-btn) ukuran 36dp dengan gaya putih berbayangan halus.
     */
    private fun createCircleButton(iconView: View): FrameLayout {
        val btn = FrameLayout(this).apply {
            background = createCircleButtonDefaultDrawable()
            elevation = dpF(2f)
            isClickable = true
            isFocusable = true
        }
        iconView.layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
        btn.addView(iconView)
        return btn
    }

    private fun createCircleButtonDefaultDrawable(): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#FFFFFF"), Color.parseColor("#F8FAFC"))
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(1), Color.WHITE)
        }
    }

    private fun createCircleButtonActiveDrawable(colorHex: String): GradientDrawable {
        val color = Color.parseColor(colorHex)
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(1), color)
        }
    }

    private fun createPillButtonDefaultDrawable(): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#FFFFFF"), Color.parseColor("#F8FAFC"))
        ).apply {
            cornerRadius = dpF(9999f)
            setStroke(dp(1), Color.WHITE)
        }
    }

    private fun createPillButtonActiveDrawable(colorHex: String): GradientDrawable {
        val color = Color.parseColor(colorHex)
        return GradientDrawable().apply {
            cornerRadius = dpF(9999f)
            setColor(color)
            setStroke(dp(1), color)
        }
    }

    private fun setMicActive(isActive: Boolean) {
        if (isActive) {
            micBtn.background = createCircleButtonActiveDrawable("#0F172A")
            micIcon.setIconColor(Color.WHITE)
            micBtn.animate().scaleX(0.94f).scaleY(0.94f).setDuration(100).start()
            micBtn.elevation = 0f
        } else {
            micBtn.background = createCircleButtonDefaultDrawable()
            micIcon.setIconColor(Color.parseColor("#334155"))
            micBtn.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
            micBtn.elevation = dpF(2f)
        }
    }

    private fun updateFlashState() {
        if (isFlashOn) {
            flashBtn.background = createCircleButtonActiveDrawable("#007AFF")
            flashIcon.setIconColor(Color.WHITE)
            flashBtn.elevation = dpF(2f)
        } else {
            flashBtn.background = createCircleButtonDefaultDrawable()
            flashIcon.setIconColor(Color.parseColor("#334155"))
            flashBtn.elevation = dpF(2f)
        }
    }

    private fun updateSenderStreamState() {
        if (isStreaming) {
            senderStreamBtn.background = createPillButtonActiveDrawable("#007AFF")
            senderStreamIcon.setIconColor(Color.WHITE)
            senderStreamLabel.setTextColor(Color.WHITE)
            senderStreamLabel.text = "Hentikan Kamera & Audio"
        } else {
            senderStreamBtn.background = createPillButtonDefaultDrawable()
            senderStreamIcon.setIconColor(Color.parseColor("#334155"))
            senderStreamLabel.setTextColor(Color.parseColor("#334155"))
            senderStreamLabel.text = "Mulai Kamera & Audio"
        }
    }

    private fun showSenderScreen() {
        viewerButtonContainer.visibility = View.GONE
        viewerCanvas.visibility = View.GONE
        senderScreen.visibility = View.VISIBLE
    }

    private fun showViewerScreen() {
        senderScreen.visibility = View.GONE
        viewerButtonContainer.visibility = View.VISIBLE
        viewerCanvas.visibility = View.VISIBLE
    }

    /**
     * Helper long-press dengan durasi 600ms dan toleransi geser jari 10px.
     */
    private fun attachLongPress(
        target: View,
        delayMs: Long = 600L,
        ignoreView: View? = null,
        onHold: () -> Unit
    ) {
        var pressRunnable: Runnable? = null
        var startX = 0f
        var startY = 0f

        fun cancelPress() {
            pressRunnable?.let { mainHandler.removeCallbacks(it) }
            pressRunnable = null
        }

        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (ignoreView != null && isTouchInsideView(ignoreView, event.rawX, event.rawY)) {
                        return@setOnTouchListener false
                    }
                    cancelPress()
                    startX = event.x
                    startY = event.y
                    val runnable = Runnable {
                        pressRunnable = null
                        onHold()
                    }
                    pressRunnable = runnable
                    mainHandler.postDelayed(runnable, delayMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (pressRunnable != null) {
                        val dx = abs(event.x - startX)
                        val dy = abs(event.y - startY)
                        if (dx > 10f || dy > 10f) {
                            cancelPress()
                        }
                    }
                    false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    cancelPress()
                    false
                }
                else -> false
            }
        }
    }

    private fun isTouchInsideView(view: View, rawX: Float, rawY: Float): Boolean {
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val left = loc[0]
        val top = loc[1]
        val right = left + view.width
        val bottom = top + view.height
        return rawX >= left && rawX <= right && rawY >= top && rawY <= bottom
    }

    @Suppress("DEPRECATION")
    private fun configureEdgeToEdge() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        }
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val controller = window.decorView.windowInsetsController
                if (controller != null) {
                    controller.hide(
                        WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                    )
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    return
                }
            }
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                )
        } catch (_: Exception) {
            // Fallback aman agar tidak pernah force close di ROM tertentu
        }
    }

    /**
     * Menyesuaikan posisi #viewer-button & padding #sender secara dinamis terhadap notch/cutout saja
     * agar tidak terdorong ke bawah oleh status bar dan konsisten di portrait maupun landscape.
     */
    private fun applyDynamicInsets() {
        val baseMargin = dp(16)

        rootLayout.setOnApplyWindowInsetsListener { _, insets ->
            val topInset: Int
            val rightInset: Int
            val bottomInset: Int

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val safe = insets.getInsets(WindowInsets.Type.displayCutout())
                topInset = safe.top
                rightInset = safe.right
                bottomInset = safe.bottom
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val cutout = insets.displayCutout
                topInset = cutout?.safeInsetTop ?: 0
                rightInset = cutout?.safeInsetRight ?: 0
                bottomInset = cutout?.safeInsetBottom ?: 0
            } else {
                topInset = 0
                rightInset = 0
                bottomInset = 0
            }

            val lp = viewerButtonContainer.layoutParams as FrameLayout.LayoutParams
            lp.topMargin = baseMargin + topInset
            lp.rightMargin = baseMargin + rightInset
            viewerButtonContainer.layoutParams = lp

            senderScreen.setPadding(
                dp(24),
                dp(24) + topInset,
                dp(24),
                dp(24) + bottomInset
            )

            insets
        }
    }

    /**
     * Memuat gambar pemandangan landscape secara asynchronous tanpa library pihak ketiga.
     */
    private fun loadLandscapeImage(urlString: String) {
        imageExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                val url = URL(urlString)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    instanceFollowRedirects = true
                    doInput = true
                    connect()
                }
                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    connection.inputStream.use { stream ->
                        val bitmap = BitmapFactory.decodeStream(stream)
                        if (bitmap != null) {
                            mainHandler.post {
                                viewerImageView.setImageBitmap(bitmap)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Tidak ada fallback sesuai perilaku index.html
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).roundToInt()
    }

    private fun dpF(value: Float): Float {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics
        )
    }

    /**
     * Custom View untuk menggambar ikon SVG 24x24 yang sama persis dengan index.html
     * tanpa file XML drawable tambahan.
     */
    private class SvgIconView(
        context: Context,
        private val type: IconType,
        initialColor: Int
    ) : View(context) {

        enum class IconType { MIC, FLASH, CAMERA }

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = initialColor
        }

        private val path = Path()
        private val rect = RectF()

        fun setIconColor(color: Int) {
            paint.color = color
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val scaleX = width / 24f
            val scaleY = height / 24f
            val scale = minOf(scaleX, scaleY)

            canvas.save()
            canvas.scale(scale, scale)

            when (type) {
                IconType.MIC -> {
                    // <path d="M12 1a3 3 0 0 0-3 3v8a3 3 0 0 0 6 0V4a3 3 0 0 0-3-3z"/>
                    rect.set(9f, 1f, 15f, 15f)
                    canvas.drawRoundRect(rect, 3f, 3f, paint)
                    // <path d="M19 10v2a7 7 0 0 1-14 0v-2"/>
                    path.reset()
                    path.moveTo(19f, 10f)
                    path.lineTo(19f, 12f)
                    rect.set(5f, 5f, 19f, 19f)
                    path.arcTo(rect, 0f, 180f, false)
                    path.lineTo(5f, 10f)
                    canvas.drawPath(path, paint)
                    // <line x1="12" y1="19" x2="12" y2="23"/>
                    canvas.drawLine(12f, 19f, 12f, 23f, paint)
                    // <line x1="8" y1="23" x2="16" y2="23"/>
                    canvas.drawLine(8f, 23f, 16f, 23f, paint)
                }

                IconType.FLASH -> {
                    // <path d="M18 6c0 2-2 2-2 4v10a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2V10c0-2-2-2-2-4V2h12z"/>
                    path.reset()
                    path.moveTo(18f, 6f)
                    path.cubicTo(18f, 8f, 16f, 8f, 16f, 10f)
                    path.lineTo(16f, 20f)
                    path.quadTo(16f, 22f, 14f, 22f)
                    path.lineTo(10f, 22f)
                    path.quadTo(8f, 22f, 8f, 20f)
                    path.lineTo(8f, 10f)
                    path.cubicTo(8f, 8f, 6f, 8f, 6f, 6f)
                    path.lineTo(6f, 2f)
                    path.lineTo(18f, 2f)
                    path.close()
                    canvas.drawPath(path, paint)
                    // <line x1="6" y1="6" x2="18" y2="6"/>
                    canvas.drawLine(6f, 6f, 18f, 6f, paint)
                    // <line x1="12" y1="12" x2="12" y2="12"/>
                    canvas.drawPoint(12f, 12f, paint)
                }

                IconType.CAMERA -> {
                    // <path d="M23 7l-7 5 7 5V7z"/>
                    path.reset()
                    path.moveTo(23f, 7f)
                    path.lineTo(16f, 12f)
                    path.lineTo(23f, 17f)
                    path.close()
                    canvas.drawPath(path, paint)
                    // <rect x="1" y="5" width="15" height="14" rx="2" ry="2"/>
                    rect.set(1f, 5f, 16f, 19f)
                    canvas.drawRoundRect(rect, 2f, 2f, paint)
                }
            }

            canvas.restore()
        }
    }
}
