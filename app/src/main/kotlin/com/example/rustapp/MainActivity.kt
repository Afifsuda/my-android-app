package com.example.rustapp

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    companion object {
        init {
            System.loadLibrary("my_rust_app")
        }
    }

    private external fun greetingFromRust(): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#22272E"))
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "MyRustApp"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#CDD9E5"))
            gravity = Gravity.CENTER
        }

        val msg = TextView(this).apply {
            text = greetingFromRust()
            textSize = 15f
            setTextColor(Color.parseColor("#909DAB"))
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 0)
        }

        root.addView(title)
        root.addView(msg)
        setContentView(root)
    }
}
