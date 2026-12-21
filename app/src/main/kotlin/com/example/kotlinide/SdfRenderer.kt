package com.example.kotlinide

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * OpenGL ES 3.0 Instanced SDF Ubershader Renderer
 * Direct 1:1 native Kotlin port of webgl-sdf.js
 */
class SdfRenderer(
    private val context: Context,
    private val state: IdeState
) : GLSurfaceView.Renderer {

    private var program = 0
    private var vao = 0
    private var instanceVbo = 0
    private var uResolution = 0
    private var uTex = 0

    private val maxInstances = 8192
    private val floatsPerInst = 20
    private val data = FloatArray(maxInstances * floatsPerInst)
    private val buffer: FloatBuffer = ByteBuffer
        .allocateDirect(data.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private var instanceCount = 0

    private lateinit var atlas: GlyphAtlas
    private var viewW = 1f
    private var viewH = 1f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = buildProgram(VERT_SRC, FRAG_SRC)
        uResolution = GLES30.glGetUniformLocation(program, "u_resolution")
        uTex = GLES30.glGetUniformLocation(program, "u_tex")

        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        vao = vaos[0]
        GLES30.glBindVertexArray(vao)

        val quadVerts = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
        val qBuf = ByteBuffer.allocateDirect(quadVerts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        qBuf.put(quadVerts).position(0)
        val vbos = IntArray(2)
        GLES30.glGenBuffers(2, vbos, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbos[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quadVerts.size * 4, qBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)

        instanceVbo = vbos[1]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        val stride = floatsPerInst * 4
        for (i in 0 until 5) {
            GLES30.glEnableVertexAttribArray(i + 1)
            GLES30.glVertexAttribPointer(i + 1, 4, GLES30.GL_FLOAT, false, stride, i * 16)
            GLES30.glVertexAttribDivisor(i + 1, 1)
        }
        GLES30.glBindVertexArray(0)

        atlas = GlyphAtlas(1024)
        atlas.uploadToGpu()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        val d = context.resources.displayMetrics.density
        viewW = (width / d).coerceAtLeast(1f)
        viewH = (height / d).coerceAtLeast(1f)
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val dark = state.isDark
        val bg = if (dark) intArrayOf(0x22, 0x27, 0x2e) else intArrayOf(0xf4, 0xf5, 0xf7)
        GLES30.glClearColor(bg[0] / 255f, bg[1] / 255f, bg[2] / 255f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(program)
        GLES30.glUniform2f(uResolution, viewW, viewH)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlas.textureId)
        GLES30.glUniform1i(uTex, 0)

        instanceCount = 0

        val surface = if (dark) 0xFF2D333B.toInt() else 0xFFFFFFFF.toInt()
        val border = if (dark) 0xFF444C56.toInt() else 0xFFDDE3EC.toInt()
        val textCol = if (dark) 0xFFCDD9E5.toInt() else 0xFF1E293B.toInt()
        val muted = if (dark) 0xFF768390.toInt() else 0xFF94A3B8.toInt()
        val accent = 0xFF2563EB.toInt()

        // Code Editor background & gutter
        drawRect(0f, 0f, 44f, viewH, if (dark) 0xFF22272E.toInt() else 0xFFF8FAFC.toInt(), 0f, 0, 0f)
        val lines = state.activeContent().split('\n')
        val lineH = 22f
        val startY = 72f - state.editorScrollY
        lines.forEachIndexed { idx, line ->
            val y = startY + idx * lineH
            if (y > -lineH && y < viewH + lineH) {
                drawText((idx + 1).toString(), 12f, y, muted)
                drawText(line, 54f, y, textCol)
            }
        }

        // Floating Menu Button '='
        drawRect(12f, 12f, 40f, 40f, surface, 20f, border, 1f)
        drawText("=", 28f, 24f, textCol)

        // Floating Tab Bar Capsule
        var tx = 66f
        drawRect(60f, 12f, viewW - 72f, 40f, surface, 20f, border, 1f)
        state.tabs.forEachIndexed { idx, tab ->
            val tw = (tab.name.length * 7.5f + 26f).coerceIn(76f, 160f)
            if (idx == state.activeTabIndex) {
                drawRect(tx, 17f, tw, 30f, if (dark) 0xFF373E47.toInt() else 0xFFEEF2F6.toInt(), 15f, border, 0.8f)
            }
            drawText(tab.name, tx + 11f, 24f, if (idx == state.activeTabIndex) textCol else muted)
            tx += tw + 4f
        }

        // Floating File Explorer (when open)
        if (state.explorerOpen) {
            drawRect(12f, 64f, 252f, viewH - 140f, surface, 16f, border, 1f)
            drawText("KOTLINIDE (GLES3)", 26f, 76f, accent)
            val files = state.files.keys.sorted()
            files.forEachIndexed { i, path ->
                val ry = 108f + i * 28f - state.treeScrollY
                if (ry > 90f && ry < viewH - 80f) {
                    if (path == state.activePath()) {
                        drawRect(18f, ry - 4f, 240f, 24f, if (dark) 0xFF1D3452.toInt() else 0xFFEFF6FF.toInt(), 7f, 0, 0f)
                    }
                    drawText(path, 28f, ry, if (path == state.activePath()) accent else textCol)
                }
            }
        }

        // Floating Bottom Toolbar Capsule
        val tbW = 240f
        val tbX = (viewW - tbW) * 0.5f
        val tbY = viewH - 54f
        drawRect(tbX, tbY, tbW, 40f, surface, 20f, border, 1f)
        drawText("GLES3 • ${if (dark) "DARK" else "LIGHT"}", tbX + 24f, tbY + 12f, accent)

        flush()
    }

    private fun drawRect(x: Float, y: Float, w: Float, h: Float, fill: Int, radius: Float, border: Int, borderW: Float) {
        push(x, y, w, h, fill, border, radius, borderW, 0f, 0f, 0f, 1f, 1f)
    }

    private fun drawText(text: String, x: Float, y: Float, color: Int) {
        var cx = x
        for (ch in text) {
            val g = atlas.get(ch)
            if (ch != ' ') {
                push(cx, y, g.w, g.h, color, 0, 0f, 0f, 2f, g.u0, g.v0, g.u1, g.v1)
            }
            cx += g.advance
        }
    }

    private fun push(
        x: Float, y: Float, w: Float, h: Float,
        col: Int, bCol: Int, r: Float, bw: Float, shape: Float,
        u0: Float, v0: Float, u1: Float, v1: Float
    ) {
        if (instanceCount >= maxInstances) flush()
        val o = instanceCount * floatsPerInst
        data[o] = x; data[o + 1] = y; data[o + 2] = w; data[o + 3] = h
        data[o + 4] = ((col ushr 16) and 0xFF) / 255f
        data[o + 5] = ((col ushr 8) and 0xFF) / 255f
        data[o + 6] = (col and 0xFF) / 255f
        data[o + 7] = ((col ushr 24) and 0xFF) / 255f
        data[o + 8] = ((bCol ushr 16) and 0xFF) / 255f
        data[o + 9] = ((bCol ushr 8) and 0xFF) / 255f
        data[o + 10] = (bCol and 0xFF) / 255f
        data[o + 11] = ((bCol ushr 24) and 0xFF) / 255f
        data[o + 12] = r; data[o + 13] = bw; data[o + 14] = shape; data[o + 15] = 0f
        data[o + 16] = u0; data[o + 17] = v0; data[o + 18] = u1; data[o + 19] = v1
        instanceCount++
    }

    private fun flush() {
        if (instanceCount == 0) return
        buffer.position(0)
        buffer.put(data, 0, instanceCount * floatsPerInst)
        buffer.position(0)
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, instanceCount * floatsPerInst * 4, buffer)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, instanceCount)
        GLES30.glBindVertexArray(0)
        instanceCount = 0
    }

    private fun buildProgram(vsSrc: String, fsSrc: String): Int {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, vs)
        GLES30.glAttachShader(p, fs)
        GLES30.glLinkProgram(p)
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        return s
    }

    companion object {
        private const val VERT_SRC = """#version 300 es
        precision highp float;
        layout(location = 0) in vec2 a_quad;
        layout(location = 1) in vec4 a_rect;
        layout(location = 2) in vec4 a_color;
        layout(location = 3) in vec4 a_border;
        layout(location = 4) in vec4 a_params;
        layout(location = 5) in vec4 a_uv;
        uniform vec2 u_resolution;
        out vec2 v_local;
        out vec2 v_size;
        out vec4 v_color;
        out vec4 v_border;
        out vec4 v_params;
        out vec2 v_uv;
        void main() {
            vec2 pos = a_rect.xy + a_quad * a_rect.zw;
            vec2 ndc = (pos / u_resolution) * 2.0 - 1.0;
            gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
            v_local = (a_quad - 0.5) * a_rect.zw;
            v_size = a_rect.zw;
            v_color = a_color;
            v_border = a_border;
            v_params = a_params;
            v_uv = mix(a_uv.xy, a_uv.zw, a_quad);
        }"""

        private const val FRAG_SRC = """#version 300 es
        precision highp float;
        in vec2 v_local;
        in vec2 v_size;
        in vec4 v_color;
        in vec4 v_border;
        in vec4 v_params;
        in vec2 v_uv;
        uniform sampler2D u_tex;
        out vec4 outColor;
        float sdRoundedBox(vec2 p, vec2 b, float r) {
            float rr = clamp(r, 0.0, min(b.x, b.y));
            vec2 q = abs(p) - b + rr;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rr;
        }
        void main() {
            int shape = int(v_params.z + 0.5);
            if (shape == 2) {
                float a = texture(u_tex, v_uv).a * v_color.a;
                if (a <= 0.002) discard;
                outColor = vec4(v_color.rgb * a, a);
                return;
            }
            float d = sdRoundedBox(v_local, v_size * 0.5, v_params.x);
            float fa = 1.0 - smoothstep(-0.85, 0.85, d);
            if (fa <= 0.001) discard;
            vec4 fc = vec4(v_color.rgb * v_color.a, v_color.a);
            if (v_params.y > 0.0 && v_border.a > 0.001) {
                float bm = smoothstep(-0.85, 0.85, d + v_params.y);
                vec4 bc = vec4(v_border.rgb * v_border.a, v_border.a);
                outColor = mix(fc, bc, bm) * fa;
            } else {
                outColor = fc * fa;
            }
        }"""
    }
}
