package com.afif.nativeshader

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.opengl.GLES31
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs

class ShaderPreviewActivity : Activity() {
    companion object {
        @Volatile
        var lastCompileLog: String = "Belum ada log compile."
        @Volatile
        var lastGpuInfo: String = "-"
    }

    private val uiHandler = Handler(Looper.getMainLooper())
    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: ComputeShaderRenderer
    private val logItems = mutableListOf<Pair<String, String>>()
    private var activeTab = "log"
    private var gpuRenderer = "-"
    private var gpuVersion = "-"
    private var texW = 512
    private var texH = 512
    private var workgroupX = 16
    private var workgroupY = 16
    private var lastFrameMs = 0.0
    private var currentFps = 0.0
    private var currentFrame = 0
    private var currentScale = 0.75f
    private var isPaused = false

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun roundedBox(fill: Int, stroke: Int, radiusDp: Int, strokeDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), stroke)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shaderSrc = intent.getStringExtra("shader_src") ?: ""
        val shaderName = intent.getStringExtra("shader_name") ?: "compute.glsl"
        val dm = resources.displayMetrics
        texW = (dm.widthPixels * currentScale).toInt().coerceIn(128, 2048)
        texH = (dm.heightPixels * currentScale).toInt().coerceIn(128, 2048)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        renderer = ComputeShaderRenderer(
            shaderSrc = shaderSrc,
            initialW = texW,
            initialH = texH,
            onLog = { lvl, msg ->
                lastCompileLog = "[$lvl] $msg"
                uiHandler.post {
                    if (logItems.size > 200) logItems.removeAt(0)
                    logItems.add(lvl to msg)
                    refreshPanel()
                }
            },
            onStats = { ren, ver, w, h, frame, ms, fps ->
                gpuRenderer = ren
                gpuVersion = ver
                texW = w
                texH = h
                currentFrame = frame
                lastFrameMs = ms
                currentFps = fps
                lastGpuInfo = "$ren | $ver | ${w}x${h}"
                uiHandler.post { if (activeTab == "info") refreshInfo() }
            }
        )

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setOnTouchListener { v, ev ->
                val vw = v.width.coerceAtLeast(1).toFloat()
                val vh = v.height.coerceAtLeast(1).toFloat()
                // Origin kiri-bawah agar sesuai konvensi GLSL / Shadertoy
                val nx = (ev.x / vw).coerceIn(0f, 1f)
                val ny = (1f - (ev.y / vh)).coerceIn(0f, 1f)
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        renderer.onTouchEvent(nx, ny, down = true, isStart = true)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        renderer.onTouchEvent(nx, ny, down = true, isStart = false)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        renderer.onTouchEvent(nx, ny, down = false, isStart = false)
                    }
                }
                true
            }
        }
        root.addView(glView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Always-visible top-left Back button
        val backBtn = FrameLayout(this).apply {
            background = roundedBox(Color.parseColor("#CC111318"), Color.parseColor("#33FFFFFF"), 999, 1)
            elevation = dp(12).toFloat()
            isClickable = true
            setOnClickListener { finish() }
        }
        backBtn.addView(object : View(this) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = dp(2).toFloat()
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            override fun onDraw(c: Canvas) {
                val cx = width / 2f; val cy = height / 2f; val s = dp(6).toFloat()
                c.drawLine(cx + s * 0.4f, cy - s, cx - s * 0.6f, cy, p)
                c.drawLine(cx - s * 0.6f, cy, cx + s * 0.4f, cy + s, p)
            }
        }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        root.addView(backBtn, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP or Gravity.START).apply {
            setMargins(dp(12), dp(14), 0, 0)
        })

        // Solid white Light-Mode Log | Info drawer
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.WHITE)
            elevation = dp(18).toFloat()
            isClickable = true
            setPadding(0, 0, 0, dp(10))
        }
        panel.addView(View(this).apply { setBackgroundColor(Color.parseColor("#D9D9D9")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#F3F3F3"))
        }
        fun makeTab(title: String): Triple<FrameLayout, TextView, View> {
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
        val (logTabBox, logTabTv, logTabInd) = makeTab("Log")
        val (infoTabBox, infoTabTv, infoTabInd) = makeTab("Info")
        tabBar.addView(logTabBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        tabBar.addView(infoTabBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        panel.addView(tabBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
        panel.addView(View(this).apply { setBackgroundColor(Color.parseColor("#DCDCDC")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        // Log tab body
        val logContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
        val logToolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F7F7F7"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        val clearIcon = object : View(this) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#444444")
                style = Paint.Style.STROKE
                strokeWidth = dp(1).coerceAtLeast(3).toFloat()
            }
            override fun onDraw(c: Canvas) {
                val cx = width / 2f; val cy = height / 2f; val r = minOf(width, height) * 0.34f
                c.drawCircle(cx, cy, r, p)
                val d = r * 0.707f
                c.drawLine(cx - d, cy - d, cx + d, cy + d, p)
            }
        }
        logToolbar.addView(clearIcon, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) })
        logToolbar.addView(TextView(this).apply {
            text = shaderName
            setTextColor(Color.parseColor("#5F6368"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        })
        logContainer.addView(logToolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
        logContainer.addView(View(this).apply { setBackgroundColor(Color.parseColor("#DCDCDC")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        val logList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
        val logScroll = ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(logList, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        logContainer.addView(logScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Info tab body (Stats + Resolution Scale + Reset + Pause/Resume)
        val infoContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.WHITE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val infoText = TextView(this).apply {
            setTextColor(Color.parseColor("#202124"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.MONOSPACE
        }

        // Resolution Scale selector: 0.5x | 0.75x | 1x
        val scaleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(8))
        }
        scaleRow.addView(TextView(this).apply {
            text = "Scale:"
            setTextColor(Color.parseColor("#5F6368"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(0, 0, dp(8), 0)
        })
        val scales = listOf(0.5f to "0.5×", 0.75f to "0.75×", 1.0f to "1×")
        val scaleBtns = mutableMapOf<Float, TextView>()
        fun refreshScalePills() {
            for ((sc, tv) in scaleBtns) {
                val active = abs(sc - currentScale) < 0.01f
                tv.background = roundedBox(
                    if (active) Color.parseColor("#1A73E8") else Color.parseColor("#E8EAED"),
                    Color.TRANSPARENT, 6, 0
                )
                tv.setTextColor(if (active) Color.WHITE else Color.parseColor("#202124"))
            }
        }
        for ((sc, lbl) in scales) {
            val pill = TextView(this).apply {
                text = lbl
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    if (abs(sc - currentScale) > 0.01f) {
                        currentScale = sc
                        val nw = (resources.displayMetrics.widthPixels * sc).toInt().coerceIn(128, 2048)
                        val nh = (resources.displayMetrics.heightPixels * sc).toInt().coerceIn(128, 2048)
                        texW = nw; texH = nh
                        renderer.requestResize(nw, nh)
                        refreshScalePills()
                        if (isPaused) glView.requestRender()
                    }
                }
            }
            scaleBtns[sc] = pill
            scaleRow.addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        refreshScalePills()

        val ctrlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val resetBtn = TextView(this).apply {
            text = "Reset"
            setTextColor(Color.parseColor("#202124"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBox(Color.parseColor("#E8EAED"), Color.TRANSPARENT, 8, 0)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener {
                renderer.requestReset()
                if (isPaused) glView.requestRender()
            }
        }
        val pauseBtn = TextView(this).apply {
            text = "Pause"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBox(Color.parseColor("#1A73E8"), Color.TRANSPARENT, 8, 0)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        ctrlRow.addView(resetBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        ctrlRow.addView(pauseBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        infoContainer.addView(infoText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        infoContainer.addView(scaleRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        infoContainer.addView(ctrlRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        panel.addView(logContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        panel.addView(infoContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun updateInfoText() {
            val gx = (texW + workgroupX - 1) / workgroupX
            val gy = (texH + workgroupY - 1) / workgroupY
            infoText.text = buildString {
                appendLine("API      : OpenGL ES 3.1 Compute (Ping-Pong)")
                appendLine("GPU      : $gpuRenderer")
                appendLine("Output   : ${texW} x ${texH} (RGBA8)")
                appendLine("Workgroup: ${gx} x ${gy} x 1 (${workgroupX}x${workgroupY})")
                appendLine("Frame    : #$currentFrame | ${String.format("%.2f ms", lastFrameMs)} (${String.format("%.1f FPS", currentFps)})")
                appendLine("Uniforms : uTime uResolution uFrame backBuffer")
                appendLine("Touch    : uTouch uTouchUV uTouchDelta uTouchDown")
            }
        }

        fun updateLogList() {
            logList.removeAllViews()
            for ((lvl, msg) in logItems) {
                val bg = if (lvl == "ERR") Color.parseColor("#FFF0F0") else Color.WHITE
                val fg = if (lvl == "ERR") Color.parseColor("#C5221F") else Color.parseColor("#202124")
                logList.addView(TextView(this).apply {
                    text = msg
                    setTextColor(fg)
                    setBackgroundColor(bg)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = Typeface.MONOSPACE
                    setPadding(dp(10), dp(7), dp(10), dp(7))
                })
                logList.addView(View(this).apply { setBackgroundColor(Color.parseColor("#ECEFF1")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            }
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }

        fun updateTabs() {
            val isLog = activeTab == "log"
            logContainer.visibility = if (isLog) View.VISIBLE else View.GONE
            infoContainer.visibility = if (isLog) View.GONE else View.VISIBLE
            logTabBox.setBackgroundColor(if (isLog) Color.parseColor("#E6E6E6") else Color.TRANSPARENT)
            infoTabBox.setBackgroundColor(if (!isLog) Color.parseColor("#E6E6E6") else Color.TRANSPARENT)
            logTabInd.visibility = if (isLog) View.VISIBLE else View.INVISIBLE
            infoTabInd.visibility = if (!isLog) View.VISIBLE else View.INVISIBLE
            logTabTv.typeface = if (isLog) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
            infoTabTv.typeface = if (!isLog) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
            if (isLog) updateLogList() else updateInfoText()
        }

        logTabBox.setOnClickListener { activeTab = "log"; updateTabs() }
        infoTabBox.setOnClickListener { activeTab = "info"; updateTabs() }
        clearIcon.setOnClickListener { logItems.clear(); updateLogList() }
        pauseBtn.setOnClickListener {
            isPaused = !isPaused
            glView.renderMode = if (isPaused) GLSurfaceView.RENDERMODE_WHEN_DIRTY else GLSurfaceView.RENDERMODE_CONTINUOUSLY
            pauseBtn.text = if (isPaused) "Resume" else "Pause"
            updateInfoText()
        }

        root.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(310), Gravity.BOTTOM))

        // Draggable orb toggles Log | Info drawer (always above panel)
        val orbSize = dp(44)
        val orb = FrameLayout(this).apply {
            background = roundedBox(Color.parseColor("#CC111318"), Color.parseColor("#55FFFFFF"), 999, 1)
            elevation = dp(24).toFloat()
            alpha = 0.72f
        }
        orb.addView(View(this).apply {
            background = roundedBox(Color.parseColor("#E6FFFFFF"), Color.TRANSPARENT, 999, 0)
        }, FrameLayout.LayoutParams(dp(10), dp(10), Gravity.CENTER))

        val dragSlop = dp(6).toFloat()
        var downX = 0f; var downY = 0f; var startX = 0f; var startY = 0f; var moved = false
        orb.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; startX = v.translationX; startY = v.translationY; moved = false
                    v.animate().alpha(1f).setDuration(100L).start(); true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX; val dy = ev.rawY - downY
                    if (!moved && (abs(dx) > dragSlop || abs(dy) > dragSlop)) moved = true
                    v.translationX = (startX + dx).coerceIn(dp(8).toFloat(), (root.width - v.width - dp(8)).coerceAtLeast(0).toFloat())
                    v.translationY = (startY + dy).coerceIn(dp(8).toFloat(), (root.height - v.height - dp(8)).coerceAtLeast(0).toFloat())
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().alpha(0.72f).setDuration(250L).start()
                    if (!moved) {
                        val show = panel.visibility != View.VISIBLE
                        panel.visibility = if (show) View.VISIBLE else View.GONE
                        if (show) { updateTabs(); orb.bringToFront() }
                    }
                    true
                }
                else -> false
            }
        }
        root.addView(orb, FrameLayout.LayoutParams(orbSize, orbSize, Gravity.TOP or Gravity.START))
        root.post {
            orb.translationX = (root.width - orbSize - dp(14)).coerceAtLeast(dp(8)).toFloat()
            orb.translationY = (root.height * 0.65f).coerceAtLeast(dp(64).toFloat())
        }

        refreshPanelCb = { if (activeTab == "log") updateLogList() else updateInfoText() }
        refreshInfoCb = { updateInfoText() }
        updateTabs()
        setContentView(root)
    }

    private var refreshPanelCb: (() -> Unit)? = null
    private var refreshInfoCb: (() -> Unit)? = null
    private fun refreshPanel() { refreshPanelCb?.invoke() }
    private fun refreshInfo() { refreshInfoCb?.invoke() }

    override fun onResume() { super.onResume(); if (::glView.isInitialized) glView.onResume() }
    override fun onPause() { if (::glView.isInitialized) glView.onPause(); super.onPause() }
}

private class ComputeShaderRenderer(
    private val shaderSrc: String,
    initialW: Int,
    initialH: Int,
    private val onLog: (String, String) -> Unit,
    private val onStats: (String, String, Int, Int, Int, Double, Double) -> Unit
) : GLSurfaceView.Renderer {
    private var computeProg = 0
    private var quadProg = 0
    private val pingPong = IntArray(2)
    private var writeIdx = 0
    private var texW = initialW
    private var texH = initialH
    private var frameCount = 0
    private var startNs = System.nanoTime()
    private var lastStatsNs = 0L
    private var gpuRen = "-"
    private var gpuVer = "-"

    // Uniform locations
    private var uTimeLoc = -1
    private var uResLoc = -1
    private var uFrameLoc = -1
    private var uTouchLoc = -1
    private var uTouchUvLoc = -1
    private var uTouchDeltaLoc = -1
    private var uTouchDownLoc = -1

    // Thread-safe touch state (normalized [0..1], origin bottom-left)
    private val touchLock = Any()
    private var curNx = 0.5f
    private var curNy = 0.5f
    private var startNx = 0.5f
    private var startNy = 0.5f
    private var prevNx = 0.5f
    private var prevNy = 0.5f
    private var touchDown = false

    private val pendingResize = AtomicReference<Pair<Int, Int>?>(null)
    private val pendingReset = AtomicInteger(0)

    fun onTouchEvent(nx: Float, ny: Float, down: Boolean, isStart: Boolean) {
        synchronized(touchLock) {
            if (isStart) {
                startNx = nx; startNy = ny
                prevNx = nx; prevNy = ny
            }
            curNx = nx
            curNy = ny
            touchDown = down
        }
    }

    fun requestResize(w: Int, h: Int) {
        pendingResize.set(w to h)
    }

    fun requestReset() {
        pendingReset.set(1)
    }

    private val quadBuf: FloatBuffer = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        ))
        position(0)
    }

    private fun compileShader(type: Int, src: String, label: String): Int {
        val sh = GLES31.glCreateShader(type)
        GLES31.glShaderSource(sh, src)
        GLES31.glCompileShader(sh)
        val ok = IntArray(1)
        GLES31.glGetShaderiv(sh, GLES31.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val err = GLES31.glGetShaderInfoLog(sh)
            onLog("ERR", "[$label compile error]\n$err")
            GLES31.glDeleteShader(sh)
            return 0
        }
        return sh
    }

    private fun allocPingPong(w: Int, h: Int) {
        if (pingPong[0] != 0 || pingPong[1] != 0) {
            GLES31.glDeleteTextures(2, pingPong, 0)
        }
        GLES31.glGenTextures(2, pingPong, 0)
        val zeroBuf = ByteBuffer.allocateDirect(w * h * 4)
        for (i in 0..1) {
            GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, pingPong[i])
            GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MIN_FILTER, GLES31.GL_LINEAR)
            GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_MAG_FILTER, GLES31.GL_LINEAR)
            GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_S, GLES31.GL_CLAMP_TO_EDGE)
            GLES31.glTexParameteri(GLES31.GL_TEXTURE_2D, GLES31.GL_TEXTURE_WRAP_T, GLES31.GL_CLAMP_TO_EDGE)
            GLES31.glTexStorage2D(GLES31.GL_TEXTURE_2D, 1, GLES31.GL_RGBA8, w, h)
            zeroBuf.position(0)
            GLES31.glTexSubImage2D(GLES31.GL_TEXTURE_2D, 0, 0, 0, w, h, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, zeroBuf)
        }
        texW = w; texH = h
        writeIdx = 0
        frameCount = 0
        startNs = System.nanoTime()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        gpuRen = GLES31.glGetString(GLES31.GL_RENDERER) ?: "-"
        gpuVer = GLES31.glGetString(GLES31.GL_VERSION) ?: "-"

        val cs = compileShader(GLES31.GL_COMPUTE_SHADER, shaderSrc, "compute.glsl")
        if (cs != 0) {
            val p = GLES31.glCreateProgram()
            GLES31.glAttachShader(p, cs)
            GLES31.glLinkProgram(p)
            val ok = IntArray(1)
            GLES31.glGetProgramiv(p, GLES31.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                onLog("ERR", "[compute link error]\n" + GLES31.glGetProgramInfoLog(p))
                GLES31.glDeleteProgram(p)
            } else {
                computeProg = p
                uTimeLoc = GLES31.glGetUniformLocation(p, "uTime")
                uResLoc = GLES31.glGetUniformLocation(p, "uResolution")
                uFrameLoc = GLES31.glGetUniformLocation(p, "uFrame")
                uTouchLoc = GLES31.glGetUniformLocation(p, "uTouch")
                uTouchUvLoc = GLES31.glGetUniformLocation(p, "uTouchUV")
                uTouchDeltaLoc = GLES31.glGetUniformLocation(p, "uTouchDelta")
                uTouchDownLoc = GLES31.glGetUniformLocation(p, "uTouchDown")
                onLog("LOG", "Compute shader OK (${texW}x${texH}, ping-pong ready).")
            }
            GLES31.glDeleteShader(cs)
        }

        val vSrc = """#version 310 es
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aUv;
            out vec2 vUv;
            void main() { vUv = aUv; gl_Position = vec4(aPos, 0.0, 1.0); }
        """.trimIndent()
        val fSrc = """#version 310 es
            precision mediump float;
            in vec2 vUv;
            uniform sampler2D uTex;
            out vec4 fragColor;
            void main() { fragColor = texture(uTex, vUv); }
        """.trimIndent()
        val vs = compileShader(GLES31.GL_VERTEX_SHADER, vSrc, "quad.vert")
        val fs = compileShader(GLES31.GL_FRAGMENT_SHADER, fSrc, "quad.frag")
        if (vs != 0 && fs != 0) {
            quadProg = GLES31.glCreateProgram()
            GLES31.glAttachShader(quadProg, vs)
            GLES31.glAttachShader(quadProg, fs)
            GLES31.glLinkProgram(quadProg)
            GLES31.glDeleteShader(vs)
            GLES31.glDeleteShader(fs)
        }

        allocPingPong(texW, texH)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES31.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val resize = pendingResize.getAndSet(null)
        if (resize != null) {
            allocPingPong(resize.first, resize.second)
            onLog("LOG", "Resolusi diubah ke ${texW}x${texH}.")
        } else if (pendingReset.getAndSet(0) == 1) {
            allocPingPong(texW, texH)
            onLog("LOG", "Backbuffer & uFrame di-reset.")
        }

        val t0 = System.nanoTime()
        val readIdx = 1 - writeIdx

        var tx: Float; var ty: Float; var tsx: Float; var tsy: Float; var dx: Float; var dy: Float; var down: Int
        synchronized(touchLock) {
            tx = curNx * texW
            ty = curNy * texH
            tsx = startNx * texW
            tsy = startNy * texH
            dx = (curNx - prevNx) * texW
            dy = (curNy - prevNy) * texH
            prevNx = curNx
            prevNy = curNy
            down = if (touchDown) 1 else 0
        }

        if (computeProg != 0) {
            val elapsedSec = ((t0 - startNs) / 1e9).toFloat()
            GLES31.glUseProgram(computeProg)
            if (uTimeLoc >= 0) GLES31.glUniform1f(uTimeLoc, elapsedSec)
            if (uResLoc >= 0) GLES31.glUniform2f(uResLoc, texW.toFloat(), texH.toFloat())
            if (uFrameLoc >= 0) GLES31.glUniform1i(uFrameLoc, frameCount)
            if (uTouchLoc >= 0) GLES31.glUniform4f(uTouchLoc, tx, ty, tsx, tsy)
            if (uTouchUvLoc >= 0) GLES31.glUniform2f(uTouchUvLoc, curNx, curNy)
            if (uTouchDeltaLoc >= 0) GLES31.glUniform2f(uTouchDeltaLoc, dx, dy)
            if (uTouchDownLoc >= 0) GLES31.glUniform1i(uTouchDownLoc, down)

            GLES31.glBindImageTexture(0, pingPong[writeIdx], 0, false, 0, GLES31.GL_WRITE_ONLY, GLES31.GL_RGBA8)
            GLES31.glBindImageTexture(1, pingPong[readIdx], 0, false, 0, GLES31.GL_READ_ONLY, GLES31.GL_RGBA8)
            GLES31.glDispatchCompute((texW + 15) / 16, (texH + 15) / 16, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT)
        }

        GLES31.glClear(GLES31.GL_COLOR_BUFFER_BIT)
        if (quadProg != 0) {
            GLES31.glUseProgram(quadProg)
            GLES31.glActiveTexture(GLES31.GL_TEXTURE0)
            GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, pingPong[writeIdx])
            quadBuf.position(0)
            GLES31.glVertexAttribPointer(0, 2, GLES31.GL_FLOAT, false, 16, quadBuf)
            GLES31.glEnableVertexAttribArray(0)
            quadBuf.position(2)
            GLES31.glVertexAttribPointer(1, 2, GLES31.GL_FLOAT, false, 16, quadBuf)
            GLES31.glEnableVertexAttribArray(1)
            GLES31.glDrawArrays(GLES31.GL_TRIANGLE_STRIP, 0, 4)
        }

        writeIdx = readIdx
        frameCount++
        val dtMs = (System.nanoTime() - t0) / 1e6
        if (t0 - lastStatsNs > 400_000_000L) {
            val fps = if (dtMs > 0.001) (1000.0 / dtMs).coerceAtMost(120.0) else 60.0
            onStats(gpuRen, gpuVer, texW, texH, frameCount, dtMs, fps)
            lastStatsNs = t0
        }
    }
}
