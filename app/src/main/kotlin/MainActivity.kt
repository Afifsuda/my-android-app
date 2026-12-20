package com.example.app

import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = TextView(this).apply {
            text = "Halo dari Kotlin!"
            textSize = 22f
            setPadding(48, 96, 48, 48)
        }
        setContentView(tv)
    }
}
