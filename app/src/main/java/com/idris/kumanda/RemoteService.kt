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
import kotlin.math.abs

class RemoteService : AccessibilityService() {

    private class Cand(val node: AccessibilityNodeInfo, val rect: Rect)

    private lateinit var wm: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var root: LinearLayout? = null
    private var highlight: View? = null
    private var hlParams: WindowManager.LayoutParams? = null
    private var curRect: Rect? = null
    private var collapsed = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        buildOverlay()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.packageName != packageName
        ) clearSelection()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        root?.let { runCatching { wm.removeView(it) } }
        highlight?.let { runCatching { wm.removeView(it) } }
        root = null
        highlight = null
        super.onDestroy()
    }

    // ---------- Arayüz (tüm tuşlar aynı boyutta) ----------

    private fun btn(label: String): TextView = TextView(this).apply {
        text = label
        textSize = 22f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#66000000"))
            setStroke(dp(2), Color.parseColor("#99FFFFFF"))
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
        val handle = btn("⠿")
        val up = btn("▲").apply { setOnClickListener { move(View.FOCUS_UP) } }
        val hide = btn("–")
        val left = btn("◀").apply { setOnClickListener { move(View.FOCUS_LEFT) } }
        val enter = btn("⏎").apply {
            setOnClickListener { enter(false) }
            setOnLongClickListener { enter(true); true }
        }
        val right = btn("▶").apply { setOnClickListener { move(View.FOCUS_RIGHT) } }
        val back = btn("⮌").apply { setOnClickListener { performGlobalAction(GLOBAL_ACTION_BACK) } }
        val down = btn("▼").apply { setOnClickListener { move(View.FOCUS_DOWN) } }
        val home = btn("⌂").apply { setOnClickListener { performGlobalAction(GLOBAL_ACTION_HOME) } }

        val rowTop = row(handle, up, hide)
        val rowMid = row(left, enter, right)
        val rowBot = row(back, down, home)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            alpha = 0.6f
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
            hide.text = if (collapsed) "+" else "–"
            if (collapsed) highlight?.visibility = View.GONE
            else curRect?.let { showHighlight(it) }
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

    // ---------- Seçim çerçevesi ----------

    private fun showHighlight(r: Rect) {
        if (r.width() <= 0 || r.height() <= 0) return
        val hv = highlight ?: View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke(dp(3), Color.parseColor("#FFC107"))
                cornerRadius = dp(6).toFloat()
            }
        }.also { highlight = it }
        val lp = hlParams ?: WindowManager.LayoutParams(
            0, 0,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }.also { hlParams = it }
        lp.x = r.left; lp.y = r.top; lp.width = r.width(); lp.height = r.height()
        hv.visibility = View.VISIBLE
        if (hv.parent == null) wm.addView(hv, lp) else wm.updateViewLayout(hv, lp)
    }

    private fun clearSelection() {
        curRect = null
        highlight?.visibility = View.GONE
    }

    private fun selectRect(r: Rect) {
        curRect = Rect(r)
        if (!collapsed) showHighlight(r)
    }

    // ---------- Gezinme (uygulama odağından bağımsız, ekran konumuna göre) ----------

    private fun candidates(rootNode: AccessibilityNodeInfo): List<Cand> {
        val dm = resources.displayMetrics
        val screenArea = dm.widthPixels.toLong() * dm.heightPixels
        val hard = ArrayList<Cand>()
        val soft = ArrayList<Cand>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || !n.isVisibleToUser) return
            val r = Rect()
            n.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0 && n.isEnabled &&
                r.width().toLong() * r.height() < screenArea * 0.85
            ) {
                if (n.isClickable || n.isLongClickable || n.isCheckable || n.isEditable) hard.add(Cand(n, r))
                else if (n.isFocusable && !n.isScrollable) soft.add(Cand(n, r))
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(rootNode)
        return (if (hard.isNotEmpty()) hard else soft).distinctBy { it.rect }
    }

    private fun move(dir: Int) {
        val rootNode = rootInActiveWindow ?: return
        val cands = candidates(rootNode)
        val cur = curRect
        if (cands.isEmpty()) {
            val dm = resources.displayMetrics
            scroll(rootNode, dm.widthPixels / 2, dm.heightPixels / 2, dir)
            return
        }
        if (cur == null) {
            val first = cands.minByOrNull { it.rect.top.toLong() * 100000 + it.rect.left } ?: return
            selectRect(first.rect)
            return
        }
        val cx = cur.exactCenterX()
        val cy = cur.exactCenterY()
        val eps = dp(4).toFloat()
        var best: Cand? = null
        var bestScore = Float.MAX_VALUE
        for (c in cands) {
            if (c.rect == cur) continue
            val dx = c.rect.exactCenterX() - cx
            val dy = c.rect.exactCenterY() - cy
            val p: Float
            val s: Float
            when (dir) {
                View.FOCUS_UP -> { p = -dy; s = abs(dx) }
                View.FOCUS_DOWN -> { p = dy; s = abs(dx) }
                View.FOCUS_LEFT -> { p = -dx; s = abs(dy) }
                else -> { p = dx; s = abs(dy) }
            }
            if (p <= eps) continue
            val score = p + 2f * s
            if (score < bestScore) { bestScore = score; best = c }
        }
        if (best != null) selectRect(best.rect)
        else scroll(rootNode, cx.toInt(), cy.toInt(), dir)
    }

    private fun scroll(rootNode: AccessibilityNodeInfo, x: Int, y: Int, dir: Int) {
        val found = ArrayList<Triple<AccessibilityNodeInfo, Boolean, Long>>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || !n.isVisibleToUser) return
            if (n.isScrollable) {
                val r = Rect()
                n.getBoundsInScreen(r)
                found.add(Triple(n, !r.contains(x, y), r.width().toLong() * r.height()))
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(rootNode)
        val act = when (dir) {
            View.FOCUS_UP -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
            View.FOCUS_DOWN -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
            View.FOCUS_LEFT -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
            else -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
        }
        for (t in found.sortedWith(compareBy({ it.second }, { it.third }))) {
            if (t.first.performAction(act.id)) return
        }
    }

    // ---------- Enter (seç) ----------

    private fun enter(long: Boolean) {
        val cur = curRect ?: return
        val rootNode = rootInActiveWindow
        if (rootNode != null) {
            val cands = candidates(rootNode)
            val target = cands.firstOrNull { it.rect == cur }
                ?: cands.filter { it.rect.contains(cur.centerX(), cur.centerY()) }
                    .minByOrNull { it.rect.width().toLong() * it.rect.height() }
            if (target != null) {
                val act = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
                var c: AccessibilityNodeInfo? = target.node
                while (c != null) {
                    val ok = if (long) c.isLongClickable else c.isClickable
                    if (ok && c.performAction(act)) return
                    c = c.parent
                }
            }
        }
        tap(cur.exactCenterX(), cur.exactCenterY(), if (long) 600 else 50)
    }

    private fun tap(x: Float, y: Float, duration: Long) {
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()
        dispatchGesture(g, null, null)
    }
}
