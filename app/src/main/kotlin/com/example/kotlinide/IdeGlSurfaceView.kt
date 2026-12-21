package com.example.kotlinide

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import kotlin.math.abs

@SuppressLint("ViewConstructor")
class IdeGlSurfaceView(
    context: Context,
    private val state: IdeState,
    private val onKeyboardToggle: (Boolean) -> Unit
) : GLSurfaceView(context) {

    private val renderer = SdfRenderer(context, state)
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var moved = false

    init {
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val d = resources.displayMetrics.density
        val x = event.x / d
        val y = event.y / d

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y; lastY = y; moved = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = lastY - y
                if (abs(y - downY) > 8f) moved = true
                if (moved) {
                    if (state.explorerOpen && x < 260f && y > 60f) {
                        state.treeScrollY = (state.treeScrollY + dy).coerceAtLeast(0f)
                    } else {
                        state.editorScrollY = (state.editorScrollY + dy).coerceAtLeast(0f)
                    }
                    requestRender()
                }
                lastY = y
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) {
                    handleTap(x, y)
                    requestRender()
                }
            }
        }
        return true
    }

    private fun handleTap(x: Float, y: Float) {
        val d = resources.displayMetrics.density
        val w = width / d
        val h = height / d

        // Top-left '=' menu button
        if (x in 12f..52f && y in 12f..52f) {
            state.explorerOpen = !state.explorerOpen
            onKeyboardToggle(false)
            return
        }

        // Floating Tab Bar switch
        if (x > 60f && y in 12f..52f) {
            var tx = 66f
            state.tabs.forEachIndexed { idx, tab ->
                val tw = (tab.name.length * 7.5f + 26f).coerceIn(76f, 160f)
                if (x in tx..(tx + tw)) {
                    state.activeTabIndex = idx
                    onKeyboardToggle(false)
                    return
                }
                tx += tw + 4f
            }
            return
        }

        // Inside open File Explorer
        if (state.explorerOpen && x in 12f..264f && y in 64f..(h - 76f)) {
            val row = ((y - 108f + state.treeScrollY) / 28f).toInt()
            val list = state.files.keys.sorted()
            if (row in list.indices) {
                state.openFile(list[row])
            }
            return
        }

        // Bottom Toolbar theme toggle shortcut (rightmost icon)
        if (y >= h - 60f && x >= w * 0.5f + 40f && x <= w * 0.5f + 110f) {
            state.isDark = !state.isDark
            return
        }

        // Tap code editor area -> open soft keyboard
        onKeyboardToggle(true)
    }
}
