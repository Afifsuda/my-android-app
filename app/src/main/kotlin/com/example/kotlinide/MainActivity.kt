package com.example.kotlinide

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity

/**
 * KotlinIDE — Native Android OpenGL ES 3.0 SDF IDE Shell
 * 99% rendered via GLSurfaceView (GLES 3.0 Instanced SDF Ubershader).
 * Minimal native View hybrid: 1 hidden EditText strictly for IME / soft keyboard.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var glView: IdeGlSurfaceView
    private lateinit var imeInput: EditText
    private var syncingIme = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        val state = IdeState()

        // Minimal hidden EditText bridge for native Android soft keyboard / IME
        imeInput = EditText(this).apply {
            alpha = 0.01f
            background = null
            isSingleLine = false
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setText(state.activeContent())
            setSelection(text.length)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!syncingIme) {
                        state.updateActiveContent(s?.toString() ?: "")
                        glView.requestRender()
                    }
                }
            })
        }

        glView = IdeGlSurfaceView(this, state) { showKeyboard ->
            runOnUiThread {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                if (showKeyboard) {
                    syncingIme = true
                    val cur = state.activeContent()
                    if (imeInput.text.toString() != cur) {
                        imeInput.setText(cur)
                        imeInput.setSelection(cur.length.coerceAtLeast(0))
                    }
                    syncingIme = false
                    imeInput.requestFocus()
                    imm.showSoftInput(imeInput, InputMethodManager.SHOW_IMPLICIT)
                } else {
                    imm.hideSoftInputFromWindow(imeInput.windowToken, 0)
                }
            }
        }

        root.addView(
            glView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            imeInput,
            FrameLayout.LayoutParams(4, 4, Gravity.TOP or Gravity.START)
        )
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        glView.onResume()
    }

    override fun onPause() {
        glView.onPause()
        super.onPause()
    }
}
