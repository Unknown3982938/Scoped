package com.scoped.app

import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val text = TextView(this).apply {
            text = "SCOPED - FOUNDATION OK"
            textSize = 24f
            gravity = android.view.Gravity.CENTER
        }

        setContentView(text)
    }
}
