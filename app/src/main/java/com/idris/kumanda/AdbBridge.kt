package com.idris.kumanda

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Cihazın kendi adbd'sine (127.0.0.1:5555) bağlanıp gerçek tuş olayı gönderir. */
object AdbBridge {
    private val exec: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile private var dadb: Dadb? = null
    @Volatile private var failedAt = 0L

    @Synchronized
    private fun ensure(ctx: Context, progress: (String) -> Unit = {}): Dadb {
        dadb?.let { return it }

        // 1) Port açık mı?
        try {
            Socket().use { it.connect(InetSocketAddress("127.0.0.1", 5555), 2000) }
        } catch (e: Exception) {
            throw IOException("5555 portu kapalı. Mac'ten \"adb tcpip 5555\" komutunu tekrar çalıştır (cihaz yeniden başladıysa gerekir).")
        }

        // 2) Anahtar
        progress("Anahtar hazırlanıyor…")
        val dir = ctx.applicationContext.filesDir
        val priv = File(dir, "adbkey")
        val pub = File(dir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        val kp = AdbKeyPair.read(priv, pub)

        // 3) Bağlan (izin sonrası takılırsa zaman aşımı + yeniden deneme)
        var last: Exception? = null
        for (attempt in 1..2) {
            progress(
                if (attempt == 1) "Bağlanıyor… cihazda izin penceresi çıkarsa \"Her zaman izin ver\"i onayla (en fazla 20 sn)"
                else "Yeniden deneniyor…"
            )
            val d = Dadb.create("127.0.0.1", 5555, kp, 3000, if (attempt == 1) 20000 else 10000)
            try {
                d.shell("echo ok")
                dadb = d
                return d
            } catch (e: Exception) {
                last = e
                runCatching { d.close() }
            }
        }
        throw last ?: IOException("Bilinmeyen hata")
    }

    private fun reset() {
        runCatching { dadb?.close() }
        dadb = null
        failedAt = System.currentTimeMillis()
    }

    /** Bloklar; arka plan thread'inde çağır. */
    fun test(ctx: Context, progress: (String) -> Unit): String = try {
        ensure(ctx, progress)
        "Bağlandı ✓ (tuşlar gerçek tuş olarak gönderilecek)"
    } catch (e: Exception) {
        reset()
        "Bağlanamadı: ${e.message ?: e.javaClass.simpleName}"
    }

    /** Başarısızsa onDone(false) çağrılır (yedek moda geçmek için). */
    fun sendKey(ctx: Context, code: Int, long: Boolean, onDone: (Boolean) -> Unit) {
        exec.execute {
            if (dadb == null && System.currentTimeMillis() - failedAt < 5000) {
                onDone(false); return@execute
            }
            try {
                val d = ensure(ctx)
                val cmd = if (long) "input keyevent --longpress $code" else "input keyevent $code"
                val r = d.shell(cmd)
                onDone(r.exitCode == 0)
            } catch (e: Exception) {
                reset()
                onDone(false)
            }
        }
    }
}
