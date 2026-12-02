package com.idris.kumanda

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView

class RemoteService : AccessibilityService() {

    private lateinit var wm: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var root: LinearLayout? = null
    private var panel: LinearLayout? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        buildOverlay()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        super.onDestroy()
    }

    // ---------- Arayüz ----------

    private fun circleButton(label: String, size: Int = 56): TextView = TextView(this).apply {
        text = label
        textSize = 22f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#66000000"))
            setStroke(dp(2), Color.parseColor("#99FFFFFF"))
        }
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
    }

    private fun spacer(size: Int = 56) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
    }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        v.forEach { addView(it) }
    }

    private fun buildOverlay() {
        val handle = circleButton("⠿", 40)
        val toggle = circleButton("–", 40)

        val up = circleButton("▲").apply { setOnClickListener { move(View.FOCUS_UP) } }
        val down = circleButton("▼").apply { setOnClickListener { move(View.FOCUS_DOWN) } }
        val left = circleButton("◀").apply { setOnClickListener { move(View.FOCUS_LEFT) } }
        val right = circleButton("▶").apply { setOnClickListener { move(View.FOCUS_RIGHT) } }
        val ok = circleButton("OK").apply {
            textSize = 18f
            setOnClickListener { select(false) }
            setOnLongClickListener { select(true); true }
        }
        val back = circleButton("⮌").apply { setOnClickListener { performGlobalAction(GLOBAL_ACTION_BACK) } }
        val home = circleButton("⌂").apply { setOnClickListener { performGlobalAction(GLOBAL_ACTION_HOME) } }

        val header = row(handle, toggle)
        val pnl = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(row(back, up, home))
            addView(row(left, ok, right))
            addView(row(spacer(), down, spacer()))
        }
        panel = pnl

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            alpha = 0.6f
            addView(header)
            addView(pnl)
        }
        root = container

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(200)
        }

        toggle.setOnClickListener {
            val open = pnl.visibility == View.VISIBLE
            pnl.visibility = if (open) View.GONE else View.VISIBLE
            toggle.text = if (open) "+" else "–"
        }

        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = params.x; sy = params.y; tx = e.rawX; ty = e.rawY }
                MotionEvent.ACTION_MOVE -> {
                    params.x = sx + (e.rawX - tx).toInt()
                    params.y = sy + (e.rawY - ty).toInt()
                    wm.updateViewLayout(container, params)
                }
            }
            true
        }

        wm.addView(container, params)
    }

    // ---------- Davranış ----------

    private fun currentFocus(rootNode: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: rootNode.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)

    private fun firstFocusable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isVisibleToUser && n.isFocusable && n.isClickable) return n
        for (i in 0 until n.childCount) firstFocusable(n.getChild(i))?.let { return it }
        return null
    }

    private fun focusNode(n: AccessibilityNodeInfo) {
        if (!n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
            n.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        }
    }

    private fun move(dir: Int) {
        val rootNode = rootInActiveWindow ?: return
        val cur = currentFocus(rootNode)
        if (cur == null) {
            firstFocusable(rootNode)?.let { focusNode(it) }
            return
        }
        val next = cur.focusSearch(dir)
        if (next != null && next != cur) {
            focusNode(next)
            return
        }
        // Odak bulunamadı: kaydırılabilir üst öğeyi kaydır
        var p: AccessibilityNodeInfo? = cur
        val action = when (dir) {
            View.FOCUS_UP -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
            View.FOCUS_DOWN -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
            View.FOCUS_LEFT -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
            else -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
        }
        while (p != null) {
            if (p.isScrollable && p.performAction(action.id)) return
            p = p.parent
        }
    }

    private fun select(long: Boolean) {
        val rootNode = rootInActiveWindow ?: return
        val node = currentFocus(rootNode) ?: return
        val act = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        var c: AccessibilityNodeInfo? = node
        while (c != null) {
            val ok = if (long) c.isLongClickable else c.isClickable
            if (ok && c.performAction(act)) return
            c = c.parent
        }
        val r = Rect()
        node.getBoundsInScreen(r)
        tap(r.centerX().toFloat(), r.centerY().toFloat(), if (long) 600 else 50)
    }

    private fun tap(x: Float, y: Float, duration: Long) {
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()
        dispatchGesture(g, null, null)
    }
}
