package app.cctv.hd

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Kumpulan builder tampilan, helper dp, animasi indikator fokus, dialog IP manual,
 * serta fungsi pembaruan tampilan tombol Viewer dan Sender.
 */
object UiComponents {

    fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    fun createAspectRatioTextureView(
        context: Context,
        targetRatio: Float = 16f / 9f
    ): TextureView {
        return object : TextureView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxWidth = MeasureSpec.getSize(widthMeasureSpec)
                val maxHeight = MeasureSpec.getSize(heightMeasureSpec)
                var width = maxWidth
                var height = (width / targetRatio).toInt()
                if (height > maxHeight) {
                    height = maxHeight
                    width = (height * targetRatio).toInt()
                }
                setMeasuredDimension(width, height)
            }
        }
    }

    fun createAspectRatioImageView(
        context: Context,
        targetRatio: Float = 16f / 9f
    ): ImageView {
        return object : ImageView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxWidth = MeasureSpec.getSize(widthMeasureSpec)
                val maxHeight = MeasureSpec.getSize(heightMeasureSpec)
                var width = maxWidth
                var height = (width / targetRatio).toInt()
                if (height > maxHeight) {
                    height = maxHeight
                    width = (height * targetRatio).toInt()
                }
                setMeasuredDimension(width, height)
            }
        }
    }

    fun createCapsuleContainer(context: Context): LinearLayout {
        val pad = dp(context, 6)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad, pad, pad)
            background = createPillBackground(
                context,
                Color.parseColor("#E2E8F0"),
                Color.parseColor("#CBD5E1"),
                Color.parseColor("#5994A3B8")
            )
        }
    }

    fun createCircleButton(context: Context, content: View): FrameLayout {
        return FrameLayout(context).apply {
            background = createPillBackground(
                context,
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            addView(
                content,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
            )
        }
    }

    fun createPillBackground(
        context: Context,
        topColor: Int,
        bottomColor: Int,
        strokeColor: Int
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(topColor, bottomColor)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, 999).toFloat()
            setStroke(dp(context, 1), strokeColor)
        }
    }

    fun updateMicButtonUi(
        context: Context,
        micButton: FrameLayout,
        micIcon: TextView,
        active: Boolean
    ) {
        if (active) {
            micButton.background = createPillBackground(
                context,
                Color.parseColor("#0F172A"),
                Color.parseColor("#0F172A"),
                Color.parseColor("#0F172A")
            )
            micIcon.alpha = 1f
        } else {
            micButton.background = createPillBackground(
                context,
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            micIcon.alpha = 0.85f
        }
    }

    fun updateFlashButtonUi(
        context: Context,
        flashButton: FrameLayout,
        on: Boolean
    ) {
        if (on) {
            flashButton.background = createPillBackground(
                context,
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF")
            )
        } else {
            flashButton.background = createPillBackground(
                context,
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
        }
    }

    fun updateCodecButtonUi(
        context: Context,
        codecButton: LinearLayout,
        codecLabel: TextView,
        mode: VideoCodecMode
    ) {
        when (mode) {
            VideoCodecMode.AVC -> {
                codecButton.background = createPillBackground(
                    context,
                    Color.WHITE,
                    Color.parseColor("#F8FAFC"),
                    Color.WHITE
                )
                codecLabel.setTextColor(Color.parseColor("#334155"))
                codecLabel.text = "H.264"
            }
            VideoCodecMode.HEVC -> {
                codecButton.background = createPillBackground(
                    context,
                    Color.parseColor("#FF9500"),
                    Color.parseColor("#FF9500"),
                    Color.parseColor("#FF9500")
                )
                codecLabel.setTextColor(Color.WHITE)
                codecLabel.text = "H.265"
            }
            VideoCodecMode.JPEG -> {
                codecButton.background = createPillBackground(
                    context,
                    Color.parseColor("#34C759"),
                    Color.parseColor("#34C759"),
                    Color.parseColor("#34C759")
                )
                codecLabel.setTextColor(Color.WHITE)
                codecLabel.text = "JPEG 80%"
            }
        }
    }

    fun updateIpButtonUi(
        context: Context,
        ipButton: LinearLayout,
        ipLabel: TextView,
        ip: String
    ) {
        if (ip.isEmpty()) {
            ipButton.background = createPillBackground(
                context,
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            ipLabel.setTextColor(Color.parseColor("#334155"))
            ipLabel.text = "IP"
        } else {
            ipButton.background = createPillBackground(
                context,
                Color.parseColor("#5856D6"),
                Color.parseColor("#5856D6"),
                Color.parseColor("#5856D6")
            )
            ipLabel.setTextColor(Color.WHITE)
            ipLabel.text = "VPN"
        }
    }

    fun updateSenderButtonUi(
        context: Context,
        button: LinearLayout,
        label: TextView,
        streaming: Boolean
    ) {
        if (streaming) {
            button.background = createPillBackground(
                context,
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF"),
                Color.parseColor("#007AFF")
            )
            label.setTextColor(Color.WHITE)
            label.text = "Hentikan Kamera & Audio"
        } else {
            button.background = createPillBackground(
                context,
                Color.WHITE,
                Color.parseColor("#F8FAFC"),
                Color.WHITE
            )
            label.setTextColor(Color.parseColor("#334155"))
            label.text = "Mulai Kamera & Audio"
        }
    }

    fun showFocusIndicator(
        context: Context,
        indicator: View,
        handler: Handler,
        x: Float,
        y: Float
    ) {
        // Batalkan animasi & timer sembunyi sebelumnya jika pengguna mengetuk berulang
        indicator.animate().cancel()
        (indicator.tag as? Runnable)?.let { handler.removeCallbacks(it) }

        val size = dp(context, 64)
        val lp = indicator.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = (x - size / 2f).toInt()
        lp.topMargin = (y - size / 2f).toInt()
        indicator.layoutParams = lp
        indicator.alpha = 1f
        indicator.scaleX = 1.25f
        indicator.scaleY = 1.25f
        indicator.visibility = View.VISIBLE

        val hideRunnable = Runnable {
            indicator.animate()
                .alpha(0f)
                .setDuration(250)
                .withEndAction { indicator.visibility = View.GONE }
                .start()
        }
        indicator.tag = hideRunnable

        indicator.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180)
            .withEndAction {
                handler.postDelayed(hideRunnable, 650)
            }
            .start()
    }

    fun showManualIpDialog(
        context: Context,
        currentIp: String,
        onConnect: (String) -> Unit,
        onResetLocal: () -> Unit
    ) {
        val input = EditText(context).apply {
            hint = "Contoh: 100.82.14.9 (kosongkan = Lokal)"
            setText(currentIp)
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }

        AlertDialog.Builder(context)
            .setTitle("IP Sender (Tailscale)")
            .setMessage("Masukkan IP Tailscale HP Sender (100.x.y.z) untuk akses beda jaringan / Symmetric NAT.")
            .setView(input)
            .setPositiveButton("Konek") { _, _ ->
                onConnect(input.text.toString().trim())
            }
            .setNeutralButton("Reset Lokal") { _, _ ->
                onResetLocal()
            }
            .setNegativeButton("Batal", null)
            .show()
    }
}