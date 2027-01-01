package com.andro.cctv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private val CSS_EASE = PathInterpolator(0.25f, 0.1f, 0.25f, 1.0f)

internal fun dpToPx(context: Context, dp: Float): Float {
    return dp * context.resources.displayMetrics.density
}

internal fun spToPx(context: Context, sp: Float): Float {
    return TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        sp,
        context.resources.displayMetrics
    )
}

private fun argbLerp(from: Int, to: Int, tRaw: Float): Int {
    val t = tRaw.coerceIn(0f, 1f)
    val a = (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t).roundToInt()
    val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * t).roundToInt()
    val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * t).roundToInt()
    val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).roundToInt()
    return Color.argb(a, r, g, b)
}

private fun withAlpha(color: Int, factor: Float): Int {
    val a = (Color.alpha(color) * factor.coerceIn(0f, 1f)).roundToInt()
    return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
}

private fun drawOuterShadow(
    canvas: Canvas,
    rect: RectF,
    cornerRadius: Float,
    dx: Float,
    dy: Float,
    blurCssPx: Float,
    spreadPx: Float,
    color: Int
) {
    if (Color.alpha(color) <= 0) return
    val shadowRect = RectF(
        rect.left + dx - spreadPx,
        rect.top + dy - spreadPx,
        rect.right + dx + spreadPx,
        rect.bottom + dy + spreadPx
    )
    val shadowRadius = max(0f, cornerRadius + spreadPx)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
        if (blurCssPx > 0.25f) {
            maskFilter = BlurMaskFilter(blurCssPx * 0.5f, BlurMaskFilter.Blur.NORMAL)
        }
    }
    canvas.drawRoundRect(shadowRect, shadowRadius, shadowRadius, paint)
}

private fun drawInsetShadow(
    canvas: Canvas,
    rect: RectF,
    cornerRadius: Float,
    dx: Float,
    dy: Float,
    blurCssPx: Float,
    spreadPx: Float,
    color: Int
) {
    if (Color.alpha(color) <= 0) return
    val clipPath = Path().apply {
        addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
    }
    val expand = max(blurCssPx, abs(dx) + abs(dy)) + 16f
    val innerRect = RectF(
        rect.left + dx + spreadPx,
        rect.top + dy + spreadPx,
        rect.right + dx - spreadPx,
        rect.bottom + dy - spreadPx
    )
    val innerRadius = max(0f, cornerRadius - spreadPx)
    val shadowPath = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        addRect(
            rect.left - expand,
            rect.top - expand,
            rect.right + expand,
            rect.bottom + expand,
            Path.Direction.CW
        )
        addRoundRect(innerRect, innerRadius, innerRadius, Path.Direction.CCW)
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
        if (blurCssPx > 0.25f) {
            maskFilter = BlurMaskFilter(blurCssPx * 0.5f, BlurMaskFilter.Blur.NORMAL)
        }
    }
    canvas.save()
    canvas.clipPath(clipPath)
    canvas.drawPath(shadowPath, paint)
    canvas.restore()
}

internal enum class SvgIcon {
    MIC,
    FLASHLIGHT,
    VIDEO_CAM
}

private object CssIcons {
    private val path = Path()
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun draw(canvas: Canvas, icon: SvgIcon, left: Float, top: Float, size: Float, color: Int) {
        val scale = size / 24f
        strokePaint.color = color
        fillPaint.color = color

        canvas.save()
        canvas.translate(left, top)
        canvas.scale(scale, scale)

        when (icon) {
            SvgIcon.MIC -> {
                canvas.drawRoundRect(9f, 1f, 15f, 15f, 3f, 3f, strokePaint)
                path.reset()
                path.moveTo(19f, 10f)
                path.lineTo(19f, 12f)
                path.arcTo(5f, 5f, 19f, 19f, 0f, 180f, false)
                path.lineTo(5f, 10f)
                canvas.drawPath(path, strokePaint)
                canvas.drawLine(12f, 19f, 12f, 23f, strokePaint)
                canvas.drawLine(8f, 23f, 16f, 23f, strokePaint)
            }

            SvgIcon.FLASHLIGHT -> {
                path.reset()
                path.moveTo(18f, 6f)
                path.cubicTo(18f, 8f, 16f, 8f, 16f, 10f)
                path.lineTo(16f, 20f)
                path.arcTo(12f, 18f, 16f, 22f, 0f, 90f, false)
                path.lineTo(10f, 22f)
                path.arcTo(8f, 18f, 12f, 22f, 90f, 90f, false)
                path.lineTo(8f, 10f)
                path.cubicTo(8f, 8f, 6f, 8f, 6f, 6f)
                path.lineTo(6f, 2f)
                path.lineTo(18f, 2f)
                path.close()
                canvas.drawPath(path, strokePaint)
                canvas.drawLine(6f, 6f, 18f, 6f, strokePaint)
                canvas.drawCircle(12f, 12f, 1f, fillPaint)
            }

            SvgIcon.VIDEO_CAM -> {
                path.reset()
                path.moveTo(23f, 7f)
                path.lineTo(16f, 12f)
                path.lineTo(23f, 17f)
                path.close()
                canvas.drawPath(path, strokePaint)
                canvas.drawRoundRect(1f, 5f, 16f, 19f, 2f, 2f, strokePaint)
            }
        }

        canvas.restore()
    }
}

internal interface StyledCapsuleChild {
    fun drawExternalShadow(canvas: Canvas)
}

internal class CapsuleLayout(context: Context) : LinearLayout(context) {
    val shadowPadPx: Int = dpToPx(context, 24f).roundToInt()

    private val borderWidthPx = dpToPx(context, 1f)
    private val capsuleRect = RectF()
    private val borderRect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidthPx
        color = 0x5994A3B8 // rgba(148, 163, 184, 0.35)
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
        // Software layer on this compact pill ensures exact BlurMaskFilter + EVEN_ODD inset shadows
        setLayerType(LAYER_TYPE_SOFTWARE, null)

        val totalPad = shadowPadPx + dpToPx(context, 6f + 1f).roundToInt()
        setPadding(totalPad, totalPad, totalPad, totalPad)
    }

    fun addCapsuleButton(child: View, gapBeforeDp: Float = 0f) {
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        if (gapBeforeDp > 0f) {
            lp.leftMargin = dpToPx(context, gapBeforeDp).roundToInt()
        }
        addView(child, lp)
    }

    override fun onDraw(canvas: Canvas) {
        val sp = shadowPadPx.toFloat()
        capsuleRect.set(sp, sp, width - sp, height - sp)
        if (capsuleRect.width() <= 0f || capsuleRect.height() <= 0f) return

        val radius = capsuleRect.height() * 0.5f

        // Outer box-shadows matching CSS .capsule
        drawOuterShadow(
            canvas, capsuleRect, radius,
            dx = 0f,
            dy = dpToPx(context, -2f),
            blurCssPx = dpToPx(context, 8f),
            spreadPx = 0f,
            color = 0x0F0F172A // rgba(15, 23, 42, 0.06)
        )
        drawOuterShadow(
            canvas, capsuleRect, radius,
            dx = 0f,
            dy = dpToPx(context, 6f),
            blurCssPx = dpToPx(context, 16f),
            spreadPx = dpToPx(context, -4f),
            color = 0x240F172A // rgba(15, 23, 42, 0.14)
        )

        // linear-gradient(to bottom, #e2e8f0, rgba(203, 213, 225, 0.9))
        bgPaint.shader = LinearGradient(
            0f, capsuleRect.top, 0f, capsuleRect.bottom,
            0xFFE2E8F0.toInt(),
            0xE6CBD5E1.toInt(),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(capsuleRect, radius, radius, bgPaint)

        // Inset shadows matching CSS .capsule
        drawInsetShadow(
            canvas, capsuleRect, radius,
            dx = 0f,
            dy = dpToPx(context, 1f),
            blurCssPx = dpToPx(context, 2f),
            spreadPx = 0f,
            color = 0x0D0F172A // rgba(15, 23, 42, 0.05)
        )
        drawInsetShadow(
            canvas, capsuleRect, radius,
            dx = 0f,
            dy = dpToPx(context, 1f),
            blurCssPx = 0f,
            spreadPx = 0f,
            color = 0xA6FFFFFF.toInt() // rgba(255, 255, 255, 0.65)
        )

        val halfStroke = borderWidthPx * 0.5f
        borderRect.set(
            capsuleRect.left + halfStroke,
            capsuleRect.top + halfStroke,
            capsuleRect.right - halfStroke,
            capsuleRect.bottom - halfStroke
        )
        canvas.drawRoundRect(borderRect, max(0f, radius - halfStroke), max(0f, radius - halfStroke), borderPaint)
    }

    override fun dispatchDraw(canvas: Canvas) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child is StyledCapsuleChild && child.visibility == VISIBLE) {
                canvas.save()
                canvas.translate(child.left.toFloat(), child.top.toFloat())
                child.drawExternalShadow(canvas)
                canvas.restore()
            }
        }
        super.dispatchDraw(canvas)
    }
}

internal abstract class BaseCapsuleButton(
    context: Context,
    private val isMomentary: Boolean,
    private val activeBgColor: Int,
    private val activeOuterShadowColor: Int,
    private val activeInsetShadowColor: Int,
    private val activeInsetBlurDp: Float,
    private val onStateChanged: ((Boolean) -> Unit)?
) : View(context), StyledCapsuleChild {

    protected var isActiveState: Boolean = false
    private var isPressedState: Boolean = false
    private var isHoveredState: Boolean = false

    private var activeF: Float = 0f
    private var pressF: Float = 0f
    private var hoverF: Float = 0f

    private var activeAnim: ValueAnimator? = null
    private var pressAnim: ValueAnimator? = null
    private var hoverAnim: ValueAnimator? = null

    private val borderWidthPx = dpToPx(context, 1f)
    private val rect = RectF()
    private val borderRect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidthPx
    }

    private fun currentScale(): Float {
        val factor = if (isMomentary) max(pressF, activeF) else pressF
        return 1f - 0.06f * factor
    }

    protected fun currentContentColor(): Int {
        val idle = argbLerp(0xFF334155.toInt(), 0xFF0F172A.toInt(), hoverF)
        return argbLerp(idle, 0xFFFFFFFF.toInt(), activeF)
    }

    private fun animateValue(
        current: Float,
        target: Float,
        existing: ValueAnimator?,
        setter: (Float) -> Unit
    ): ValueAnimator {
        existing?.cancel()
        return ValueAnimator.ofFloat(current, target).apply {
            duration = 150L
            interpolator = CSS_EASE
            addUpdateListener {
                setter(it.animatedValue as Float)
                invalidate()
                (parent as? View)?.invalidate()
            }
            start()
        }
    }

    open fun setActiveState(active: Boolean, animate: Boolean = true) {
        if (isActiveState == active) return
        isActiveState = active
        isSelected = active
        if (animate) {
            activeAnim = animateValue(activeF, if (active) 1f else 0f, activeAnim) { activeF = it }
        } else {
            activeAnim?.cancel()
            activeF = if (active) 1f else 0f
            invalidate()
            (parent as? View)?.invalidate()
        }
        onStateChanged?.invoke(active)
    }

    private fun setPressedState(pressed: Boolean) {
        if (isPressedState == pressed) return
        isPressedState = pressed
        pressAnim = animateValue(pressF, if (pressed) 1f else 0f, pressAnim) { pressF = it }
    }

    private fun setHoveredState(hovered: Boolean) {
        if (isHoveredState == hovered) return
        isHoveredState = hovered
        hoverAnim = animateValue(hoverF, if (hovered) 1f else 0f, hoverAnim) { hoverF = it }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                setPressedState(true)
                if (isMomentary) {
                    setActiveState(true)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val inside = event.x >= 0f && event.x <= width && event.y >= 0f && event.y <= height
                if (!inside) {
                    setPressedState(false)
                    if (isMomentary) {
                        setActiveState(false)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                val inside = event.x >= 0f && event.x <= width && event.y >= 0f && event.y <= height
                if (isMomentary) {
                    setActiveState(false)
                } else if (isPressedState && inside) {
                    setActiveState(!isActiveState)
                }
                setPressedState(false)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                setPressedState(false)
                if (isMomentary) {
                    setActiveState(false)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER -> setHoveredState(true)
            MotionEvent.ACTION_HOVER_EXIT -> setHoveredState(false)
        }
        return super.onHoverEvent(event)
    }

    override fun drawExternalShadow(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        rect.set(0f, 0f, w, h)
        val radius = h * 0.5f
        val scale = currentScale()

        canvas.save()
        canvas.scale(scale, scale, w * 0.5f, h * 0.5f)

        val notPressed = 1f - pressF
        val idleWeight = (1f - activeF) * notPressed
        if (idleWeight > 0.01f) {
            val baseShadow = argbLerp(0x290F172A, 0x380F172A, hoverF) // 0.16 -> 0.22
            val dy = dpToPx(context, 2f + hoverF)
            val blur = dpToPx(context, 5f + 2f * hoverF)
            drawOuterShadow(
                canvas, rect, radius,
                dx = 0f,
                dy = dy,
                blurCssPx = blur,
                spreadPx = 0f,
                color = withAlpha(baseShadow, idleWeight)
            )
        }

        val activeOuterWeight = activeF * notPressed
        if (activeOuterWeight > 0.01f && Color.alpha(activeOuterShadowColor) > 0) {
            drawOuterShadow(
                canvas, rect, radius,
                dx = 0f,
                dy = dpToPx(context, 2f),
                blurCssPx = dpToPx(context, 6f),
                spreadPx = 0f,
                color = withAlpha(activeOuterShadowColor, activeOuterWeight)
            )
        }

        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        rect.set(0f, 0f, w, h)
        val radius = h * 0.5f
        val scale = currentScale()

        canvas.save()
        canvas.scale(scale, scale, w * 0.5f, h * 0.5f)

        val idleBottom = argbLerp(0xFFF8FAFC.toInt(), 0xFFF1F5F9.toInt(), hoverF)
        val topColor = argbLerp(0xFFFFFFFF.toInt(), activeBgColor, activeF)
        val bottomColor = argbLerp(idleBottom, activeBgColor, activeF)
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            topColor, bottomColor,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        // Inset top specular highlight in idle state: inset 0 1px 0 #ffffff
        val idleHighlight = (1f - activeF) * (1f - pressF)
        if (idleHighlight > 0.01f) {
            drawInsetShadow(
                canvas, rect, radius,
                dx = 0f,
                dy = dpToPx(context, 1f),
                blurCssPx = 0f,
                spreadPx = 0f,
                color = withAlpha(0xFFFFFFFF.toInt(), idleHighlight)
            )
        }

        // Pressed inset shadow: inset 0 1px 3px rgba(15, 23, 42, 0.12)
        if (pressF > 0.01f) {
            drawInsetShadow(
                canvas, rect, radius,
                dx = 0f,
                dy = dpToPx(context, 1f),
                blurCssPx = dpToPx(context, 3f),
                spreadPx = 0f,
                color = withAlpha(0x1F0F172A, pressF)
            )
        }

        // Active inset shadow (mic): inset 0 1px 2px rgba(0, 0, 0, 0.25)
        if (activeF > 0.01f && Color.alpha(activeInsetShadowColor) > 0) {
            drawInsetShadow(
                canvas, rect, radius,
                dx = 0f,
                dy = dpToPx(context, 1f),
                blurCssPx = dpToPx(context, activeInsetBlurDp),
                spreadPx = 0f,
                color = withAlpha(activeInsetShadowColor, activeF)
            )
        }

        val halfStroke = borderWidthPx * 0.5f
        borderRect.set(halfStroke, halfStroke, w - halfStroke, h - halfStroke)
        borderPaint.color = argbLerp(0xFFFFFFFF.toInt(), activeBgColor, activeF)
        canvas.drawRoundRect(
            borderRect,
            max(0f, radius - halfStroke),
            max(0f, radius - halfStroke),
            borderPaint
        )

        drawButtonContent(canvas, w, h, currentContentColor())

        canvas.restore()
    }

    protected abstract fun drawButtonContent(canvas: Canvas, w: Float, h: Float, color: Int)

    override fun onDetachedFromWindow() {
        activeAnim?.cancel()
        pressAnim?.cancel()
        hoverAnim?.cancel()
        super.onDetachedFromWindow()
    }
}

internal class CircleIconButton(
    context: Context,
    private val icon: SvgIcon,
    isMomentary: Boolean,
    activeBgColor: Int,
    activeOuterShadowColor: Int = 0,
    activeInsetShadowColor: Int = 0,
    activeInsetBlurDp: Float = 0f,
    description: String,
    onStateChanged: ((Boolean) -> Unit)? = null
) : BaseCapsuleButton(
    context = context,
    isMomentary = isMomentary,
    activeBgColor = activeBgColor,
    activeOuterShadowColor = activeOuterShadowColor,
    activeInsetShadowColor = activeInsetShadowColor,
    activeInsetBlurDp = activeInsetBlurDp,
    onStateChanged = onStateChanged
) {
    private val sizePx = dpToPx(context, 36f).roundToInt()
    private val iconSizePx = dpToPx(context, 18f)

    init {
        contentDescription = description
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(sizePx, sizePx)
    }

    override fun drawButtonContent(canvas: Canvas, w: Float, h: Float, color: Int) {
        val left = (w - iconSizePx) * 0.5f
        val top = (h - iconSizePx) * 0.5f
        CssIcons.draw(canvas, icon, left, top, iconSizePx, color)
    }
}

internal class SenderCapsuleButton(
    context: Context,
    onStreamingChanged: ((Boolean) -> Unit)? = null
) : BaseCapsuleButton(
    context = context,
    isMomentary = false,
    activeBgColor = 0xFF007AFF.toInt(),
    activeOuterShadowColor = 0x47007AFF, // rgba(0, 122, 255, 0.28)
    activeInsetShadowColor = 0,
    activeInsetBlurDp = 0f,
    onStateChanged = onStreamingChanged
) {
    private val heightPx = dpToPx(context, 44f).roundToInt()
    private val padH = dpToPx(context, 22f)
    private val gapPx = dpToPx(context, 10f)
    private val iconSizePx = dpToPx(context, 18f)

    private var label: String = LABEL_START
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = spToPx(context, 14f)
        typeface = Typeface.create("sans-serif", 600, false)
        letterSpacing = -0.01f
        textAlign = Paint.Align.LEFT
    }

    init {
        isClickable = true
        isFocusable = true
        contentDescription = LABEL_START
    }

    override fun setActiveState(active: Boolean, animate: Boolean) {
        val changed = (isActiveState != active)
        if (changed) {
            label = if (active) LABEL_STOP else LABEL_START
            contentDescription = label
            requestLayout()
        }
        super.setActiveState(active, animate)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val textWidth = ceil(textPaint.measureText(label))
        val widthPx = (padH * 2f + iconSizePx + gapPx + textWidth).roundToInt()
        setMeasuredDimension(widthPx, heightPx)
    }

    override fun drawButtonContent(canvas: Canvas, w: Float, h: Float, color: Int) {
        val iconTop = (h - iconSizePx) * 0.5f
        CssIcons.draw(canvas, SvgIcon.VIDEO_CAM, padH, iconTop, iconSizePx, color)

        textPaint.color = color
        val fm = textPaint.fontMetrics
        val textX = padH + iconSizePx + gapPx
        val textY = h * 0.5f - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(label, textX, textY, textPaint)
    }

    companion object {
        const val LABEL_START = "Mulai Kamera & Audio"
        const val LABEL_STOP = "Hentikan Kamera & Audio"
    }
}
