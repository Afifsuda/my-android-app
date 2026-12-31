package com.afif.nativeide

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class DynamicPreview {
    fun build(context: Context): View {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        fun box(fill: Int, stroke: Int = Color.TRANSPARENT, radiusDp: Int = 14, strokeDp: Int = 0): GradientDrawable {
            return GradientDrawable().apply {
                setColor(fill)
                cornerRadius = dp(radiusDp).toFloat()
                if (strokeDp > 0) setStroke(dp(strokeDp), stroke)
            }
        }

        fun ripple(fill: Int, stroke: Int = Color.TRANSPARENT, radiusDp: Int = 12, strokeDp: Int = 0, rippleColor: Int = Color.parseColor("#33FFFFFF")): RippleDrawable {
            return RippleDrawable(
                ColorStateList.valueOf(rippleColor),
                box(fill, stroke, radiusDp, strokeDp),
                box(Color.WHITE, Color.TRANSPARENT, radiusDp, 0)
            )
        }

        fun pressAnim(v: View, scale: Float = 0.96f) {
            v.isClickable = true
            v.isFocusable = true
            v.setOnTouchListener { view, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> view.animate().scaleX(scale).scaleY(scale).alpha(0.88f).setDuration(80).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start()
                }
                false
            }
        }

        var dark = false
        var count = 0

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(20))
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            elevation = dp(2).toFloat()
        }

        val badge = TextView(context).apply {
            text = "DEX LIVE · InMemoryDexClassLoader"
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }

        val title = TextView(context).apply {
            text = "Halo dari DynamicPreview.kt"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        }

        val subtitle = TextView(context).apply {
            text = "Edit file ini lalu jalankan Build DEX untuk melihat UI native asli tanpa install ulang APK."
            textSize = 12.5f
            setLineSpacing(dp(2).toFloat(), 1f)
        }

        val counterDisplay = TextView(context).apply {
            text = "0"
            textSize = 36f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(14), dp(12), dp(14))
        }

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val minusBtn = Button(context).apply {
            text = "−"
            textSize = 18f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            pressAnim(this, 0.94f)
            setOnClickListener {
                count--
                counterDisplay.text = count.toString()
            }
        }

        val resetBtn = Button(context).apply {
            text = "Reset"
            textSize = 12.5f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            pressAnim(this, 0.95f)
            setOnClickListener {
                count = 0
                counterDisplay.text = "0"
                Toast.makeText(context, "Counter di-reset", Toast.LENGTH_SHORT).show()
            }
        }

        val plusBtn = Button(context).apply {
            text = "+ Tambah"
            textSize = 13f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            pressAnim(this, 0.95f)
            setOnClickListener {
                count++
                counterDisplay.text = count.toString()
            }
        }

        val input = EditText(context).apply {
            hint = "Ketik pesan live..."
            textSize = 13.5f
            isSingleLine = true
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        val mirror = TextView(context).apply {
            text = "Preview teks akan muncul di sini."
            textSize = 12.5f
            setPadding(dp(4), dp(6), dp(4), dp(2))
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val t = s?.toString().orEmpty()
                mirror.text = if (t.isBlank()) "Preview teks akan muncul di sini." else "Echo: $t"
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val themeSwitch = Switch(context).apply {
            text = "Mode Gelap"
            textSize = 13f
            setPadding(dp(2), dp(8), dp(2), dp(2))
        }

        fun applyTheme() {
            val bg = if (dark) Color.parseColor("#0F172A") else Color.parseColor("#F1F5F9")
            val cardBg = if (dark) Color.parseColor("#1E293B") else Color.WHITE
            val stroke = if (dark) Color.parseColor("#334155") else Color.parseColor("#E2E8F0")
            val textMain = if (dark) Color.parseColor("#F8FAFC") else Color.parseColor("#0F172A")
            val textSub = if (dark) Color.parseColor("#94A3B8") else Color.parseColor("#475569")
            val counterBg = if (dark) Color.parseColor("#0F172A") else Color.parseColor("#ECFDF5")
            val counterText = if (dark) Color.parseColor("#34D399") else Color.parseColor("#059669")
            val badgeBg = if (dark) Color.parseColor("#134E4A") else Color.parseColor("#D1FAE5")
            val badgeFg = if (dark) Color.parseColor("#5EEAD4") else Color.parseColor("#047857")
            val inputBg = if (dark) Color.parseColor("#0F172A") else Color.parseColor("#F8FAFC")

            root.setBackgroundColor(bg)
            card.background = box(cardBg, stroke, 18, 1)
            badge.background = box(badgeBg, Color.TRANSPARENT, 999, 0)
            badge.setTextColor(badgeFg)
            title.setTextColor(textMain)
            subtitle.setTextColor(textSub)
            counterDisplay.background = box(counterBg, stroke, 14, 1)
            counterDisplay.setTextColor(counterText)

            minusBtn.background = ripple(if (dark) Color.parseColor("#334155") else Color.parseColor("#E2E8F0"), Color.TRANSPARENT, 12, 0, Color.parseColor("#2A0F172A"))
            minusBtn.setTextColor(textMain)
            resetBtn.background = ripple(Color.TRANSPARENT, Color.parseColor("#059669"), 12, 1, Color.parseColor("#2A059669"))
            resetBtn.setTextColor(counterText)
            plusBtn.background = ripple(Color.parseColor("#059669"), Color.TRANSPARENT, 12, 0, Color.parseColor("#44FFFFFF"))
            plusBtn.setTextColor(Color.WHITE)

            input.background = box(inputBg, stroke, 12, 1)
            input.setTextColor(textMain)
            input.setHintTextColor(Color.parseColor("#64748B"))
            mirror.setTextColor(textSub)
            themeSwitch.setTextColor(textMain)
        }

        themeSwitch.setOnCheckedChangeListener { _, checked ->
            dark = checked
            applyTheme()
        }

        card.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        card.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        card.addView(subtitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14) })
        card.addView(counterDisplay, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })

        btnRow.addView(minusBtn, LinearLayout.LayoutParams(dp(52), dp(44)).apply { marginEnd = dp(8) })
        btnRow.addView(resetBtn, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) })
        btnRow.addView(plusBtn, LinearLayout.LayoutParams(0, dp(44), 1.4f))
        card.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14) })

        card.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(mirror, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        card.addView(themeSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        applyTheme()
        return root
    }
}
