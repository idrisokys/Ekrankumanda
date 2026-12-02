package com.idris.kumanda

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Cihazın kendi adbd'sine (127.0.0.1:5555) bağlanıp gerçek tuş olayı gönderir. */
object AdbBridge {
    private val exec: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile private var dadb: Dadb? = null
    @Volatile private var failedAt = 0L

    @Synchronized
    private fun ensure(ctx: Context): Dadb {
        dadb?.let { return it }
        val dir = ctx.applicationContext.filesDir
        val priv = File(dir, "adbkey")
        val pub = File(dir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        val d = Dadb.create("127.0.0.1", 5555, AdbKeyPair.read(priv, pub), 3000, 0)
        d.shell("echo ok")
        dadb = d
        return d
    }

    private fun reset() {
        runCatching { dadb?.close() }
        dadb = null
        failedAt = System.currentTimeMillis()
    }

    /** Bloklar; arka plan thread'inde çağır. */
    fun test(ctx: Context): String = try {
        ensure(ctx)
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
