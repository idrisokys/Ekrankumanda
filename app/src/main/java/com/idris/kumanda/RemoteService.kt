package com.idris.kumanda

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.Toast

class RemoteService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var root: LinearLayout? = null
    private var collapsed = false
    private var lastToast = 0L

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        buildOverlay()
        // Hızlı modu önceden ısıt: ilk tuş gecikmesiz olsun
        AdbBridge.keyUp(-1)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        super.onDestroy()
    }

    // ---------- Tuş gönderme ----------

    private fun notConnected() {
        val now = System.currentTimeMillis()
        if (now - lastToast > 8000) {
            lastToast = now
            Toast.makeText(this, "ADB bağlı değil: uygulamadan \"ADB bağlantısını sına\" yap", Toast.LENGTH_LONG).show()
        }
    }

    /** Bas-tut-bırak: basınca gerçek tuş DOWN, tutunca tekrar (uzun basış), bırakınca UP. */
    private fun attachKey(v: View, code: Int) {
        var held = false
        val repeater = object : Runnable {
            override fun run() {
                if (!held) return
                AdbBridge.keyRepeat(code)
                handler.postDelayed(this, 90)
            }
        }
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    held = true
                    view.isPressed = true
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    AdbBridge.keyDown(applicationContext, code) { ok ->
                        if (!ok) AdbBridge.shellKey(applicationContext, code, false) { ok2 -> if (!ok2) handler.post { notConnected() } }
                    }
                    handler.removeCallbacks(repeater)
                    handler.postDelayed(repeater, 450)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    held = false
                    view.isPressed = false
                    handler.removeCallbacks(repeater)
                    AdbBridge.keyUp(code)
                }
            }
            true
        }
    }

    // ---------- Arayüz (tüm tuşlar aynı boyutta) ----------

    private fun circle(fill: String, stroke: String) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor(fill))
        setStroke(dp(1), Color.parseColor(stroke))
    }

    private fun btn(): View = View(this).apply {
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), circle("#66FFC107", "#99FFC107"))
            addState(intArrayOf(), circle("#0F000000", "#2EFFFFFF"))
        }
        layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
    }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        v.forEach { addView(it) }
    }

    private fun buildOverlay() {
        val handle = btn()
        val up = btn().also { attachKey(it, KeyEvent.KEYCODE_DPAD_UP) }
        val hide = btn()
        val left = btn().also { attachKey(it, KeyEvent.KEYCODE_DPAD_LEFT) }
        val enterBtn = btn().also { attachKey(it, KeyEvent.KEYCODE_ENTER) }
        val right = btn().also { attachKey(it, KeyEvent.KEYCODE_DPAD_RIGHT) }
        val back = btn().apply {
            setOnClickListener { performGlobalAction(GLOBAL_ACTION_BACK) }
        }
        val down = btn().also { attachKey(it, KeyEvent.KEYCODE_DPAD_DOWN) }
        val home = btn().apply { setOnClickListener { performGlobalAction(GLOBAL_ACTION_HOME) } }

        val rowTop = row(handle, up, hide)
        val rowMid = row(left, enterBtn, right)
        val rowBot = row(back, down, home)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            alpha = 1f
            addView(rowTop)
            addView(rowMid)
            addView(rowBot)
        }
        root = container

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(200)
        }

        hide.setOnClickListener {
            collapsed = !collapsed
            val vis = if (collapsed) View.GONE else View.VISIBLE
            up.visibility = vis
            rowMid.visibility = vis
            rowBot.visibility = vis
        }

        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
        handle.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    sx = params.x; sy = params.y; tx = e.rawX; ty = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = sx + (e.rawX - tx).toInt()
                    params.y = sy + (e.rawY - ty).toInt()
                    wm.updateViewLayout(container, params)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.isPressed = false
            }
            true
        }

        wm.addView(container, params)
    }
}
