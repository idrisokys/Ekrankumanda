package com.idris.kumanda

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        layout.addView(TextView(this).apply {
            textSize = 15f
            text = "Ekran Kumandası\n\n" +
                "1) Erişilebilirlik ayarlarından \"Ekran Kumandası\" servisini aç (kumanda ekranda belirir).\n\n" +
                "2) D-pad/Enter tuşları için (bir kez): USB hata ayıklama açıkken bilgisayardan\n" +
                "   adb tcpip 5555\n" +
                "   komutunu çalıştır.\n\n" +
                "3) Aşağıdaki \"ADB bağlantısını sına\" düğmesine bas, çıkan \"USB hata ayıklamaya izin ver\" penceresinde \"Her zaman izin ver\"i onayla.\n\n" +
                "Bağlanınca \"Hızlı mod aktif\" yazar: tuşlar gerçek tuş olarak anında gider, basılı tutunca tekrar eder. Cihaz yeniden başlayınca 2. adım tekrar gerekir.  Kumanda yalnızca ADB ile çalışır; ADB bağlı değilse tuşlar çalışmaz ve uyarı çıkar. Geri ve Ana ekran düğmeleri erişilebilirlik servisiyle çalışır.\n\n" +
                "Root varsa: su -c \"setprop service.adb.tcp.port 5555; stop adbd; start adbd\""
        })
        val status = TextView(this).apply { textSize = 15f; setPadding(0, pad / 2, 0, pad / 2) }
        layout.addView(Button(this).apply {
            text = "Erişilebilirlik ayarlarını aç"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        layout.addView(Button(this).apply {
            text = "ADB bağlantısını sına"
            setOnClickListener {
                status.text = "Bağlanıyor…"
                thread {
                    val r = AdbBridge.test(applicationContext) { m -> runOnUiThread { status.text = m } }
                    runOnUiThread { status.text = r }
                }
            }
        })
        layout.addView(status)
        setContentView(ScrollView(this).apply { addView(layout) })
    }
}
