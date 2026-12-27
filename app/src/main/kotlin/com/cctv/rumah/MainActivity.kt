package com.cctv.rumah

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.util.TypedValue

class MainActivity : Activity() {
    private lateinit var micButton: CircleButton
    private lateinit var flashButton: CircleButton
    private var isTalking = false
    private var isFlashOn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(219, 234, 254)
        window.navigationBarColor = Color.rgb(219, 234, 254)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(219, 234, 254))
        }

        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val status = TextView(this).apply {
            text = "Standby • Siap Memantau"
            setTextColor(Color.rgb(59, 130, 246))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val subtitle = TextView(this).apply {
            text = "Menunggu koneksi kamera"
            setTextColor(Color.rgb(100, 116, 139))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 8.dp, 0, 0)
        }
        center.addView(status)
        center.addView(subtitle)
        root.addView(center, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(14.dp, 14.dp, 14.dp, 14.dp)
            background = rounded("#ffffff", 999f)
            elevation = 8.dp.toFloat()
            clipChildren = false
            clipToPadding = false
        }
        micButton = CircleButton("MIC").apply {
            contentDescription = "Push to talk"
            setColors("#f1f5f9", "#334155")
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        isTalking = true
                        setColors("#ef4444", "#ffffff")
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isTalking = false
                        setColors("#f1f5f9", "#334155")
                        true
                    }
                    else -> false
                }
            }
        }
        flashButton = CircleButton("FLASH").apply {
            contentDescription = "Flash kamera"
            setColors("#f1f5f9", "#334155")
            setOnClickListener {
                isFlashOn = !isFlashOn
                setColors(
                    if (isFlashOn) "#60a5fa" else "#f1f5f9",
                    if (isFlashOn) "#ffffff" else "#334155"
                )
            }
        }
        controls.addView(micButton, LinearLayout.LayoutParams(44.dp, 44.dp))
        controls.addView(flashButton, LinearLayout.LayoutParams(44.dp, 44.dp).apply {
            marginStart = 10.dp
        })
        root.addView(controls, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = 22.dp })

        setContentView(root)
    }

    private fun rounded(color: String, radius: Float) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = radius * resources.displayMetrics.density
    }

    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).toInt()

    private inner class CircleButton(private val symbol: String) : TextView(this@MainActivity) {
        private val shape = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#f1f5f9"))
        }
        init {
            gravity = Gravity.CENTER
            text = if (symbol == "MIC") "●" else "ϟ"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            background = shape
            elevation = 2.dp.toFloat()
        }
        fun setColors(bg: String, fg: String) {
            shape.setColor(Color.parseColor(bg))
            setTextColor(Color.parseColor(fg))
        }
    }
}
