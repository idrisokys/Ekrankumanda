package com.idris.kumanda

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        layout.addView(TextView(this).apply {
            text = "Ekran Kumandası\n\n1. Aşağıdaki düğmeyle Erişilebilirlik ayarlarını aç.\n" +
                "2. \"Ekran Kumandası\" servisini aç.\n" +
                "3. Kumanda ekranda şeffaf belirir. ⠿ ile sürükle, – ile gizle. Yön tuşları sarı çerçeveyle seçimi gösterir, ⏎ seçer."
            textSize = 16f
        })
        layout.addView(Button(this).apply {
            text = "Erişilebilirlik ayarlarını aç"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        setContentView(layout)
    }
}
