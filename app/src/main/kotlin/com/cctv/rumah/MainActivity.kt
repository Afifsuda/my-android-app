package com.cctv.rumah

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Data class state utama pengaturan (setara settingsState di versi HTML/JS).
 */
data class SettingsState(
    var videoResolution: String = "1080p",
    var videoBitrateKbps: Int = 8000, // 8 Mbps
    var audioBitrateKbps: Int = 128
)

class MainActivity : Activity() {

    private val state = SettingsState()

    private var isRecording = false
    private var isFlashOn = false
    private var isScreenOpen = false
    private var isDragging = false
    private var swipeStartX = 0f

    private var currentBitrate = 8
    private var lastLoggedBitrate = 8
    private val sliderMin = 1
    private val sliderMax = 20

    // Referensi view utama
    private lateinit var rootLayout: FrameLayout
    private lateinit var capsuleLayout: LinearLayout
    private lateinit var micBtn: CircleIconButton
    private lateinit var flashBtn: CircleIconButton
    private lateinit var swipeHandle: FrameLayout
    private lateinit var secondScreenScroll: ScrollView
    private lateinit var secondScreenContent: LinearLayout
    private lateinit var settingsCard: LinearLayout
    private lateinit var logCard: LinearLayout
    private lateinit var logListContainer: LinearLayout
    private lateinit var logScrollView: ScrollView
    private lateinit var bitrateValueText: TextView
    private lateinit var bitrateFill: View
    private lateinit var bitrateThumb: View
    private lateinit var bitrateSliderContainer: FrameLayout

    private val resPills = mutableListOf<Pair<String, TextView>>()
    private val audioPills = mutableListOf<Pair<Int, TextView>>()

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val slideInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        rootLayout = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            // Izinkan shadow child menggambar di luar bounds parent.
            clipChildren = false
            clipToPadding = false
            setBackgroundColor(Color.parseColor("#dbeafe"))
        }

        buildMainScreen()
        buildSecondScreen()
        setContentView(rootLayout)

        // Pastikan secondScreen mulai di luar layar kanan setelah layout terukur
        rootLayout.post {
            val width = rootLayout.width.toFloat()
            if (!isScreenOpen && width > 0f) {
                secondScreenScroll.translationX = width
            }
            applyOrientationLayout(resources.configuration.orientation)
            updateBitrateUI(currentBitrate)
        }

        addLog("Sistem siap")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientationLayout(newConfig.orientation)
        rootLayout.post {
            if (!isScreenOpen) {
                secondScreenScroll.translationX = rootLayout.width.toFloat()
            }
            updateBitrateUI(currentBitrate)
        }
    }

    // -------------------------------------------------------------------------
    // 1. LAYAR UTAMA (Area Pantau, Kapsul Mengambang, Handle Geser)
    // -------------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility")
    private fun buildMainScreen() {
        // Area pantau fullscreen
        val monitorArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#dbeafe"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val statusText = TextView(this).apply {
            text = "Standby • Siap Memantau"
            setTextColor(Color.parseColor("#3b82f6"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val hintText = TextView(this).apply {
            text = "Area tampilan kamera / monitor"
            setTextColor(Color.parseColor("#64748b"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 8.dp, 0, 0)
        }

        monitorArea.addView(statusText)
        monitorArea.addView(hintText)
        rootLayout.addView(monitorArea)

        // Kapsul Mengambang
        capsuleLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            // Ruang ekstra agar tombol dan shadow punya area gambar yang cukup.
            setPadding(14.dp, 14.dp, 14.dp, 14.dp)
            // Jangan clip shadow tombol pada batas kapsul.
            clipChildren = false
            clipToPadding = false
            background = roundedBg("#ffffff", 999f)
            // Satu bayangan lembut untuk seluruh kapsul, bukan per tombol.
            elevation = 7.dp.toFloat()
        }

        // Tombol Mic (Push-to-Talk)
        micBtn = CircleIconButton(this, IconType.MIC).apply {
            contentDescription = "Mic"
            setIdleColors("#f1f5f9", "#334155")
            // Bayangan ditangani kapsul induk agar tidak bertumpuk.
            elevation = 0f
        }
        micBtn.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    startRecording()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopRecording()
                    true
                }
                else -> false
            }
        }

        // Tombol Senter (Toggle)
        flashBtn = CircleIconButton(this, IconType.FLASH).apply {
            contentDescription = "Senter"
            setIdleColors("#f1f5f9", "#334155")
            elevation = 0f
        }
        flashBtn.setOnClickListener {
            isFlashOn = !isFlashOn
            if (isFlashOn) {
                flashBtn.setIdleColors("#60a5fa", "#ffffff")
            } else {
                flashBtn.setIdleColors("#f1f5f9", "#334155")
            }
            addLog("Senter: ${if (isFlashOn) "ON" else "OFF"}")
        }

        val btnLp1 = LinearLayout.LayoutParams(40.dp, 40.dp)
        val btnLp2 = LinearLayout.LayoutParams(40.dp, 40.dp).apply {
            marginStart = 8.dp
        }
        capsuleLayout.addView(micBtn, btnLp1)
        capsuleLayout.addView(flashBtn, btnLp2)
        rootLayout.addView(capsuleLayout)

        // Handle Geser ke Kiri di Tepi Kanan
        swipeHandle = FrameLayout(this).apply {
            contentDescription = "Geser ke kiri untuk pengaturan"
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#ffffff"))
                cornerRadii = floatArrayOf(
                    18.dp.toFloat(), 18.dp.toFloat(), // top-left
                    0f, 0f,                           // top-right
                    0f, 0f,                           // bottom-right
                    18.dp.toFloat(), 18.dp.toFloat()  // bottom-left
                )
            }
            elevation = 8.dp.toFloat()
            layoutParams = FrameLayout.LayoutParams(34.dp, 84.dp).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
        }

        val chevronIcon = SimpleIconView(this, IconType.CHEVRON_LEFT, Color.parseColor("#60a5fa")).apply {
            layoutParams = FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER)
        }
        swipeHandle.addView(chevronIcon)

        swipeHandle.setOnTouchListener { v, event ->
            if (isScreenOpen) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    isDragging = true
                    swipeStartX = event.rawX
                    secondScreenScroll.animate().cancel()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!isDragging) return@setOnTouchListener false
                    val width = rootLayout.width.toFloat()
                    val deltaX = swipeStartX - event.rawX // Positif jika geser ke kiri
                    val clamped = max(0f, min(width, deltaX))
                    secondScreenScroll.translationX = width - clamped
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!isDragging) return@setOnTouchListener false
                    isDragging = false
                    val width = rootLayout.width.toFloat()
                    val deltaX = swipeStartX - event.rawX
                    val unlockThreshold = width * 0.55f

                    if (deltaX >= unlockThreshold) {
                        isScreenOpen = true
                        secondScreenScroll.animate()
                            .translationX(0f)
                            .setDuration(280)
                            .setInterpolator(slideInterpolator)
                            .start()
                        swipeHandle.visibility = View.GONE
                        addLog("Layar pengaturan dibuka")
                    } else {
                        secondScreenScroll.animate()
                            .translationX(width)
                            .setDuration(240)
                            .setInterpolator(slideInterpolator)
                            .start()
                    }
                    true
                }
                else -> false
            }
        }

        rootLayout.addView(swipeHandle)
    }

    private fun startRecording() {
        if (isRecording) return
        isRecording = true
        micBtn.setIdleColors("#ef4444", "#ffffff")
        micBtn.elevation = 1.dp.toFloat()
        micBtn.animate().scaleX(0.95f).scaleY(0.95f).setDuration(120).start()
        addLog("Mic: ON")
    }

    private fun stopRecording() {
        if (!isRecording) return
        isRecording = false
        micBtn.setIdleColors("#f1f5f9", "#334155")
        micBtn.elevation = 3.dp.toFloat()
        micBtn.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
        addLog("Mic: OFF")
    }

    // -------------------------------------------------------------------------
    // 2. LAYAR PENGATURAN & LOG (Masuk dari Kanan)
    // -------------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility")
    private fun buildSecondScreen() {
        secondScreenScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#f0f9ff"))
            isFillViewport = true
            elevation = 12.dp.toFloat()
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            // Cegah sentuhan tembus ke layar utama di belakangnya
            isClickable = true
            isFocusable = true
        }

        secondScreenContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(20.dp, 36.dp, 20.dp, 28.dp)
        }

        // --- KARTU PENGATURAN ---
        settingsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 14.dp, 16.dp, 14.dp)
            background = roundedBg("#ffffff", 18f, strokeColor = "#e0f2fe", strokeWidthDp = 1f)
            elevation = 4.dp.toFloat()
        }

        val settingsTitle = TextView(this).apply {
            text = "Pengaturan Video & Audio"
            setTextColor(Color.parseColor("#1e293b"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, 0, 0, 12.dp)
        }
        settingsCard.addView(settingsTitle)

        // Grup Resolusi Video
        settingsCard.addView(makeSettingLabel("Resolusi Video"))
        val resGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 6.dp, 0, 12.dp)
        }
        listOf("720p", "1080p").forEachIndexed { idx, value ->
            val pill = makeOptionPill(value, active = (value == state.videoResolution))
            pill.setOnClickListener {
                if (state.videoResolution == value) return@setOnClickListener
                state.videoResolution = value
                refreshResolutionPills()
                addLog("Resolusi Video: $value")
            }
            resPills.add(value to pill)
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) marginStart = 6.dp
            }
            resGroup.addView(pill, lp)
        }
        settingsCard.addView(resGroup)

        // Grup Bitrate Video (Custom Slider 1 - 20 Mbps)
        val bitrateHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 6.dp)
        }
        val bitrateLabel = makeSettingLabel("Bitrate Video").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        bitrateValueText = TextView(this).apply {
            text = "8 Mbps"
            setTextColor(Color.parseColor("#3b82f6"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        bitrateHeader.addView(bitrateLabel)
        bitrateHeader.addView(bitrateValueText)
        settingsCard.addView(bitrateHeader)

        bitrateSliderContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                22.dp
            )
        }

        val track = View(this).apply {
            background = roundedBg("#e0f2fe", 999f)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                5.dp,
                Gravity.CENTER_VERTICAL
            )
        }
        bitrateFill = View(this).apply {
            background = roundedBg("#60a5fa", 999f)
            layoutParams = FrameLayout.LayoutParams(0, 5.dp, Gravity.START or Gravity.CENTER_VERTICAL)
        }
        bitrateThumb = View(this).apply {
            background = roundedBg("#ffffff", 999f, strokeColor = "#60a5fa", strokeWidthDp = 2.5f)
            elevation = 2.dp.toFloat()
            layoutParams = FrameLayout.LayoutParams(16.dp, 16.dp, Gravity.START or Gravity.CENTER_VERTICAL)
        }

        bitrateSliderContainer.addView(track)
        bitrateSliderContainer.addView(bitrateFill)
        bitrateSliderContainer.addView(bitrateThumb)

        bitrateSliderContainer.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    setBitrateFromX(event.x)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (lastLoggedBitrate != currentBitrate) {
                        lastLoggedBitrate = currentBitrate
                        addLog("Bitrate Video: $currentBitrate Mbps")
                    }
                    true
                }
                else -> false
            }
        }
        settingsCard.addView(bitrateSliderContainer)

        val rangeLabels = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 4.dp, 0, 12.dp)
        }
        rangeLabels.addView(TextView(this).apply {
            text = "1 Mbps"
            setTextColor(Color.parseColor("#94a3b8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        rangeLabels.addView(TextView(this).apply {
            text = "20 Mbps"
            setTextColor(Color.parseColor("#94a3b8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        })
        settingsCard.addView(rangeLabels)

        // Grup Bitrate Audio (Grid 2x2)
        settingsCard.addView(makeSettingLabel("Bitrate Audio"))
        val audioRows = listOf(listOf(64, 128), listOf(192, 320))
        audioRows.forEach { rowValues ->
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 6.dp, 0, 0)
            }
            rowValues.forEachIndexed { colIdx, kbps ->
                val pill = makeOptionPill("$kbps kbps", active = (kbps == state.audioBitrateKbps))
                pill.setOnClickListener {
                    if (state.audioBitrateKbps == kbps) return@setOnClickListener
                    state.audioBitrateKbps = kbps
                    refreshAudioPills()
                    addLog("Bitrate Audio: $kbps kbps")
                }
                audioPills.add(kbps to pill)
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (colIdx > 0) marginStart = 6.dp
                }
                rowLayout.addView(pill, lp)
            }
            settingsCard.addView(rowLayout)
        }

        // --- KARTU LOG AKTIVITAS ---
        logCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 14.dp, 16.dp, 14.dp)
            background = roundedBg("#1e3a5f", 18f)
            elevation = 6.dp.toFloat()
        }

        val logHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 10.dp)
        }
        val logTitle = TextView(this).apply {
            text = "```log"
            setTextColor(Color.parseColor("#bfdbfe"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val clearBtn = TextView(this).apply {
            text = "Hapus"
            setTextColor(Color.parseColor("#e0f2fe"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(10.dp, 4.dp, 10.dp, 4.dp)
            background = roundedBg("#1fffffff", 8f)
            setOnClickListener { logListContainer.removeAllViews() }
        }
        logHeader.addView(logTitle)
        logHeader.addView(clearBtn)
        logCard.addView(logHeader)

        logListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        logScrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                220.dp
            )
            addView(logListContainer)
        }
        logCard.addView(logScrollView)

        secondScreenContent.addView(settingsCard)
        secondScreenContent.addView(logCard)
        secondScreenScroll.addView(secondScreenContent)
        rootLayout.addView(secondScreenScroll)
    }

    // -------------------------------------------------------------------------
    // 3. ADAPTASI ORIENTASI PORTRAIT <-> LANDSCAPE
    // -------------------------------------------------------------------------
    private fun applyOrientationLayout(orientation: Int) {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE

        // Posisi & arah kapsul mengambang
        val capsuleLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        if (isLandscape) {
            capsuleLayout.orientation = LinearLayout.VERTICAL
            capsuleLp.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            capsuleLp.marginStart = 20.dp
            (flashBtn.layoutParams as LinearLayout.LayoutParams).apply {
                marginStart = 0
                topMargin = 8.dp
            }
        } else {
            capsuleLayout.orientation = LinearLayout.HORIZONTAL
            capsuleLp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            capsuleLp.bottomMargin = 14.dp
            (flashBtn.layoutParams as LinearLayout.LayoutParams).apply {
                marginStart = 8.dp
                topMargin = 0
            }
        }
        capsuleLayout.layoutParams = capsuleLp
        flashBtn.requestLayout()

        // Susunan layar pengaturan
        if (isLandscape) {
            secondScreenContent.orientation = LinearLayout.HORIZONTAL
            secondScreenContent.gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            secondScreenContent.setPadding(20.dp, 20.dp, 20.dp, 20.dp)

            settingsCard.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 8.dp
            }
            logCard.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = 8.dp
            }
        } else {
            secondScreenContent.orientation = LinearLayout.VERTICAL
            secondScreenContent.gravity = Gravity.CENTER_HORIZONTAL
            secondScreenContent.setPadding(20.dp, 36.dp, 20.dp, 28.dp)

            val maxCardWidth = min(resources.displayMetrics.widthPixels - 40.dp, 360.dp)
            settingsCard.layoutParams = LinearLayout.LayoutParams(maxCardWidth, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 16.dp
            }
            logCard.layoutParams = LinearLayout.LayoutParams(maxCardWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
    }

    // -------------------------------------------------------------------------
    // 4. LOGIKA SLIDER, PILL, & LOG
    // -------------------------------------------------------------------------
    private fun setBitrateFromX(rawX: Float) {
        val width = bitrateSliderContainer.width
        if (width <= 0) return
        val ratio = max(0f, min(1f, rawX / width.toFloat()))
        val mbps = (sliderMin + ratio * (sliderMax - sliderMin)).roundToInt()
        updateBitrateUI(mbps)
    }

    private fun updateBitrateUI(mbps: Int) {
        val clamped = max(sliderMin, min(sliderMax, mbps))
        currentBitrate = clamped
        state.videoBitrateKbps = clamped * 1000
        bitrateValueText.text = "$clamped Mbps"

        val width = bitrateSliderContainer.width
        if (width > 0) {
            val ratio = (clamped - sliderMin).toFloat() / (sliderMax - sliderMin).toFloat()
            val fillWidth = (width * ratio).roundToInt()
            bitrateFill.layoutParams = (bitrateFill.layoutParams as FrameLayout.LayoutParams).apply {
                this.width = fillWidth
            }
            val thumbHalf = 8.dp
            val thumbMargin = max(0, min(width - 16.dp, fillWidth - thumbHalf))
            bitrateThumb.layoutParams = (bitrateThumb.layoutParams as FrameLayout.LayoutParams).apply {
                marginStart = thumbMargin
            }
        }
    }

    private fun refreshResolutionPills() {
        resPills.forEach { (value, view) ->
            styleOptionPill(view, value == state.videoResolution)
        }
    }

    private fun refreshAudioPills() {
        audioPills.forEach { (kbps, view) ->
            styleOptionPill(view, kbps == state.audioBitrateKbps)
        }
    }

    private fun addLog(message: String) {
        val timestamp = timeFormat.format(Date())
        val entry = TextView(this).apply {
            text = "- [$timestamp] $message"
            setTextColor(Color.parseColor("#e2e8f0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            setPadding(0, 1.dp, 0, 1.dp)
            setLineSpacing(2.dp.toFloat(), 1.15f)
        }
        logListContainer.addView(entry)
        logScrollView.post {
            logScrollView.fullScroll(View.FOCUS_DOWN)
        }
    }

    // -------------------------------------------------------------------------
    // 5. HELPER VIEW & STYLING
    // -------------------------------------------------------------------------
    private fun makeSettingLabel(textStr: String): TextView = TextView(this).apply {
        text = textStr
        setTextColor(Color.parseColor("#475569"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun makeOptionPill(textStr: String, active: Boolean): TextView = TextView(this).apply {
        text = textStr
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(10.dp, 7.dp, 10.dp, 7.dp)
        styleOptionPill(this, active)
    }

    private fun styleOptionPill(view: TextView, active: Boolean) {
        if (active) {
            view.setTextColor(Color.WHITE)
            view.background = roundedBg("#60a5fa", 10f, strokeColor = "#60a5fa", strokeWidthDp = 1f)
        } else {
            view.setTextColor(Color.parseColor("#475569"))
            view.background = roundedBg("#f8fafc", 10f, strokeColor = "#e0f2fe", strokeWidthDp = 1f)
        }
    }

    private fun roundedBg(
        fillHex: String,
        radiusDp: Float,
        strokeColor: String? = null,
        strokeWidthDp: Float = 0f
    ): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(fillHex))
        cornerRadius = radiusDp * resources.displayMetrics.density
        if (strokeColor != null && strokeWidthDp > 0f) {
            setStroke((strokeWidthDp * resources.displayMetrics.density).roundToInt(), Color.parseColor(strokeColor))
        }
    }

    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).roundToInt()

    // -------------------------------------------------------------------------
    // 6. CUSTOM VECTOR ICON VIEW (Tanpa perlu file XML res/drawable)
    // -------------------------------------------------------------------------
    private enum class IconType { MIC, FLASH, CHEVRON_LEFT }

    private class CircleIconButton(context: Context, iconType: IconType) : FrameLayout(context) {
        private val iconView = SimpleIconView(context, iconType, Color.parseColor("#334155"))
        private val bgDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#f1f5f9"))
        }

        init {
            background = bgDrawable
            val size = (17 * resources.displayMetrics.density).roundToInt()
            addView(iconView, LayoutParams(size, size, Gravity.CENTER))
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }

        fun setIdleColors(bgHex: String, iconHex: String) {
            bgDrawable.setColor(Color.parseColor(bgHex))
            iconView.setIconColor(Color.parseColor(iconHex))
        }
    }

    private class SimpleIconView(
        context: Context,
        private val type: IconType,
        initialColor: Int
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = initialColor
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        fun setIconColor(color: Int) {
            paint.color = color
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val s = min(width, height) / 24f
            paint.strokeWidth = (if (type == IconType.CHEVRON_LEFT) 2.5f else 2f) * s

            when (type) {
                IconType.MIC -> {
                    canvas.drawRoundRect(RectF(9 * s, 2 * s, 15 * s, 13 * s), 3 * s, 3 * s, paint)
                    val arc = RectF(5 * s, 3 * s, 19 * s, 17 * s)
                    canvas.drawArc(arc, 0f, 180f, false, paint)
                    canvas.drawLine(12 * s, 17 * s, 12 * s, 22 * s, paint)
                }
                IconType.FLASH -> {
                    val path = Path().apply {
                        moveTo(6 * s, 2 * s)
                        lineTo(18 * s, 2 * s)
                        lineTo(18 * s, 6 * s)
                        quadTo(16 * s, 8 * s, 16 * s, 10 * s)
                        lineTo(16 * s, 20 * s)
                        quadTo(16 * s, 22 * s, 14 * s, 22 * s)
                        lineTo(10 * s, 22 * s)
                        quadTo(8 * s, 22 * s, 8 * s, 20 * s)
                        lineTo(8 * s, 10 * s)
                        quadTo(8 * s, 8 * s, 6 * s, 6 * s)
                        close()
                    }
                    canvas.drawPath(path, paint)
                    canvas.drawLine(6 * s, 6 * s, 18 * s, 6 * s, paint)
                    canvas.drawPoint(12 * s, 12 * s, paint)
                }
                IconType.CHEVRON_LEFT -> {
                    val path = Path().apply {
                        moveTo(15 * s, 18 * s)
                        lineTo(9 * s, 12 * s)
                        lineTo(15 * s, 6 * s)
                    }
                    canvas.drawPath(path, paint)
                }
            }
        }
    }
}
