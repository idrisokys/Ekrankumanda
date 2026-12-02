package com.idris.kumanda

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * ADB üzerinden (127.0.0.1:5555) cihaza bağlanır. Hızlı mod: shell yetkisiyle küçük bir tuş
 * sunucusu (KeyServer) başlatır ve tuşları soket üzerinden gönderir (gecikme çok düşük).
 * Sunucu başlamazsa yalnızca ADB'nin "input keyevent" komutuyla devam eder (erişilebilirlik tabanlı yedek yok).
 */
object AdbBridge {
    private val exec: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile private var dadb: Dadb? = null
    @Volatile private var failedAt = 0L

    // Hızlı mod durumu (yalnızca exec thread'inde kullanılır)
    private var srv: Socket? = null
    private var srvOut: OutputStream? = null
    private var srvIn: BufferedReader? = null
    @Volatile private var srvFailedAt = 0L
    @Volatile private var lastServerError = ""

    private const val LOG = "/data/local/tmp/kumanda_keyserver.log"

    // ---------- ADB bağlantısı ----------

    @Synchronized
    private fun ensure(ctx: Context, progress: (String) -> Unit = {}): Dadb {
        dadb?.let { return it }

        try {
            Socket().use { it.connect(InetSocketAddress("127.0.0.1", 5555), 2000) }
        } catch (e: Exception) {
            throw IOException("5555 portu kapalı. Mac'ten \"adb tcpip 5555\" komutunu tekrar çalıştır (cihaz yeniden başladıysa gerekir).")
        }

        progress("Anahtar hazırlanıyor…")
        val dir = ctx.applicationContext.filesDir
        val priv = File(dir, "adbkey")
        val pub = File(dir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        val kp = AdbKeyPair.read(priv, pub)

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

    // ---------- Hızlı mod: tuş sunucusu ----------

    private fun token(ctx: Context): String {
        val sp = ctx.applicationContext.getSharedPreferences("kumanda", Context.MODE_PRIVATE)
        return sp.getString("ktoken", null)
            ?: UUID.randomUUID().toString().replace("-", "").also { sp.edit().putString("ktoken", it).apply() }
    }

    private fun closeSrv() {
        runCatching { srv?.close() }
        srv = null; srvOut = null; srvIn = null
    }

    private fun connectServer(ctx: Context): Boolean {
        if (srv != null && srv?.isClosed == false) return true
        return try {
            val s = Socket()
            s.connect(InetSocketAddress("127.0.0.1", KeyServer.PORT), 300)
            s.soTimeout = 2000
            s.tcpNoDelay = true
            val out = s.getOutputStream()
            val inp = BufferedReader(InputStreamReader(s.getInputStream()))
            val tk = token(ctx)
            out.write("v $tk\n".toByteArray()); out.flush()
            val resp = inp.readLine()
            if (resp == KeyServer.VERSION.toString()) {
                srv = s; srvOut = out; srvIn = inp
                true
            } else {
                if (resp != null) runCatching { out.write("q $tk\n".toByteArray()); out.flush() }
                runCatching { s.close() }
                false
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun startServer(ctx: Context, d: Dadb): Boolean {
        if (connectServer(ctx)) return true
        val apk = ctx.applicationInfo.sourceDir
        val tk = token(ctx)
        // Eski/yanıt vermeyen sunucuyu kapat (ayrı komut: kendi kabuğunu eşleştirmesin diye [K] hilesi)
        runCatching { d.shell("pkill -f 'com.idris.kumanda.[K]eyServer'") }
        val cmd = "S=\$(command -v setsid); " +
            "CLASSPATH='$apk' \$S nohup app_process /system/bin com.idris.kumanda.KeyServer $tk " +
            "</dev/null >$LOG 2>&1 &"
        try {
            d.shell(cmd)
        } catch (e: Exception) {
            lastServerError = "komut: ${e.message}"
            return false
        }
        for (i in 1..20) {
            Thread.sleep(200)
            if (connectServer(ctx)) return true
        }
        lastServerError = try { d.shell("cat $LOG").allOutput.take(300) } catch (e: Exception) { "" }
        if (lastServerError.isBlank()) lastServerError = "sunucu yanıt vermedi"
        return false
    }

    private fun srvSendQuiet(line: String): Boolean {
        val out = srvOut ?: return false
        val inp = srvIn ?: return false
        return try {
            out.write("$line\n".toByteArray()); out.flush()
            inp.readLine() == "ok"
        } catch (e: Exception) {
            closeSrv()
            false
        }
    }

    private fun serverSend(ctx: Context, line: String): Boolean {
        if (srv == null || srv?.isClosed == true) {
            if (System.currentTimeMillis() - srvFailedAt < 30000) return false
            val d = try {
                ensure(ctx)
            } catch (e: Exception) {
                reset()
                srvFailedAt = System.currentTimeMillis()
                return false
            }
            if (!startServer(ctx, d)) {
                srvFailedAt = System.currentTimeMillis()
                return false
            }
        }
        return srvSendQuiet(line)
    }

    // ---------- Dış API ----------

    /** Bloklar; arka plan thread'inde çağır. */
    fun test(ctx: Context, progress: (String) -> Unit): String =
        exec.submit(Callable<String> {
            try {
                val d = ensure(ctx, progress)
                progress("Hızlı mod başlatılıyor…")
                srvFailedAt = 0L
                if (startServer(ctx, d)) "Bağlandı ✓ · Hızlı mod aktif"
                else "Bağlandı ✓ · Standart mod (hızlı mod başlatılamadı)\n$lastServerError"
            } catch (e: Exception) {
                reset()
                "Bağlanamadı: ${e.message ?: e.javaClass.simpleName}"
            }
        }).get()

    /** Tuşa basıldı. onResult(false): ADB/sunucu yok, kullanıcıya bildirilir. */
    fun keyDown(ctx: Context, code: Int, onResult: (Boolean) -> Unit) {
        exec.execute { onResult(serverSend(ctx, "d $code")) }
    }

    fun keyRepeat(code: Int) { exec.execute { srvSendQuiet("r $code") } }

    fun keyUp(code: Int) { exec.execute { srvSendQuiet("u $code") } }

    /** ADB ile "input keyevent" tek basış (sunucu yokken). */
    fun shellKey(ctx: Context, code: Int, long: Boolean, onDone: (Boolean) -> Unit) {
        exec.execute {
            if (dadb == null && System.currentTimeMillis() - failedAt < 5000) {
                onDone(false); return@execute
            }
            try {
                val d = ensure(ctx)
                val cmd = if (long) "input keyevent --longpress $code" else "input keyevent $code"
                onDone(d.shell(cmd).exitCode == 0)
            } catch (e: Exception) {
                reset()
                onDone(false)
            }
        }
    }
}
