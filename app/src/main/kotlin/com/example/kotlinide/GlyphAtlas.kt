package com.example.kotlinide

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils

class GlyphInfo(
    val u0: Float, val v0: Float, val u1: Float, val v1: Float,
    val w: Float, val h: Float, val advance: Float
)

class GlyphAtlas(private val size: Int = 1024) {
    private val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.MONOSPACE
        textSize = 28f // 2x raster for crisp rendering
    }
    private val glyphs = HashMap<Char, GlyphInfo>()
    var textureId = 0
        private set

    init {
        canvas.drawColor(Color.TRANSPARENT)
        var cx = 2
        var cy = 2
        val fm = paint.fontMetrics
        val rowH = (fm.descent - fm.ascent + 6f).toInt()
        val ascent = -fm.ascent

        for (code in 32..126) {
            val ch = code.toChar()
            val s = ch.toString()
            val adv = paint.measureText(s)
            val gw = (adv + 4f).toInt().coerceAtLeast(6)
            if (cx + gw + 2 >= size) {
                cx = 2
                cy += rowH + 2
            }
            canvas.drawText(s, cx + 2f, cy + ascent, paint)
            glyphs[ch] = GlyphInfo(
                u0 = cx.toFloat() / size,
                v0 = cy.toFloat() / size,
                u1 = (cx + gw).toFloat() / size,
                v1 = (cy + rowH).toFloat() / size,
                w = gw / 2f,
                h = rowH / 2f,
                advance = adv / 2f
            )
            cx += gw + 2
        }
    }

    fun uploadToGpu() {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        textureId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
    }

    fun get(ch: Char): GlyphInfo = glyphs[ch] ?: glyphs[' ']!!
}
