package com.tapper.autoclicker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

/** Панель управления + цветные метки-точки поверх всех приложений. */
class OverlayController(private val svc: AutoClickService) {

    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val density = svc.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val markerSize get() = dp(44)

    private class Marker(
        val action: ClickAction,
        val start: TextView,
        val startParams: WindowManager.LayoutParams,
        val end: TextView?,
        val endParams: WindowManager.LayoutParams?
    )

    private var actions: MutableList<ClickAction> = mutableListOf()
    private val markers = mutableListOf<Marker>()

    private var panel: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var linesView: LinesView? = null
    private var playBtn: TextView? = null
    private var timerText: TextView? = null
    private var infoText: TextView? = null

    private var running = false
    private var step = 0
    private var cycle = 0
    private var startTime = 0L
    private var config = Config()

    val isShown get() = panel != null

    // ---------------------------------------------------------------- показ / скрытие

    fun show() {
        if (panel != null) return
        actions = Store.loadActions(svc)
        addLinesView()
        actions.forEachIndexed { i, a -> addMarker(a, i) }
        addPanel()
    }

    fun hide() {
        stop()
        markers.forEach { removeMarkerViews(it) }
        markers.clear()
        linesView?.let { safeRemove(it) }
        linesView = null
        panel?.let { safeRemove(it) }
        panel = null
        playBtn = null
        timerText = null
        infoText = null
    }

    /** Вызывается из приложения после изменения настроек. */
    fun reload() {
        if (panel == null) return
        val fresh = Store.loadActions(svc)
        if (fresh.size == actions.size) {
            fresh.forEachIndexed { i, f ->
                actions[i].delayMs = f.delayMs
                actions[i].durationMs = f.durationMs
            }
        } else {
            hide()
            show()
        }
    }

    // ---------------------------------------------------------------- окна

    private fun params(w: Int, h: Int, x: Int, y: Int, touchable: Boolean = true): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun safeAdd(v: View, p: WindowManager.LayoutParams) {
        try { wm.addView(v, p) } catch (_: Exception) {}
    }

    private fun safeUpdate(v: View, p: WindowManager.LayoutParams) {
        try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
    }

    private fun safeRemove(v: View) {
        try { wm.removeView(v) } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- метки

    private fun circle(label: String, color: Int, hollow: Boolean) = TextView(svc).apply {
        text = label
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(if (hollow) Color.WHITE else Color.BLACK)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (hollow) {
                setColor(0x66000000)
                setStroke(dp(3), color)
            } else {
                setColor(color)
                setStroke(dp(2), Color.WHITE)
            }
        }
    }

    private fun addMarker(a: ClickAction, index: Int) {
        val size = markerSize
        val half = size / 2
        val color = if (a.type == ClickAction.TAP) 0xFF2ECC71.toInt() else 0xFF3DA5F5.toInt()
        val label = (index + 1).toString()

        val s = circle(label, color, false)
        val sp = params(size, size, a.x1.toInt() - half, a.y1.toInt() - half)
        var e: TextView? = null
        var ep: WindowManager.LayoutParams? = null
        if (a.type == ClickAction.SWIPE) {
            e = circle(label, color, true)
            ep = params(size, size, a.x2.toInt() - half, a.y2.toInt() - half)
        }
        val m = Marker(a, s, sp, e, ep)
        markers.add(m)

        if (e != null && ep != null) {
            safeAdd(e, ep)
            makeDraggable(e, e, ep, { syncAndSave() })
        }
        safeAdd(s, sp)
        makeDraggable(s, s, sp, { syncAndSave() })
        linesView?.invalidate()
    }

    private fun removeMarkerViews(m: Marker) {
        safeRemove(m.start)
        m.end?.let { safeRemove(it) }
    }

    private fun syncAndSave() {
        val half = markerSize / 2f
        for (m in markers) {
            m.action.x1 = m.startParams.x + half
            m.action.y1 = m.startParams.y + half
            m.endParams?.let {
                m.action.x2 = it.x + half
                m.action.y2 = it.y + half
            }
        }
        Store.saveActions(svc, actions)
    }

    private fun setMarkersTouchable(touchable: Boolean) {
        for (m in markers) {
            setTouchable(m.start, m.startParams, touchable)
            if (m.end != null && m.endParams != null) setTouchable(m.end, m.endParams, touchable)
        }
    }

    private fun setTouchable(v: View, p: WindowManager.LayoutParams, touchable: Boolean) {
        p.flags = if (touchable) {
            p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        v.alpha = if (touchable) 1f else 0.55f
        safeUpdate(v, p)
    }

    /** handle — за что тянем, target — какое окно двигаем. */
    @SuppressLint("ClickableViewAccessibility")
    private fun makeDraggable(
        handle: View,
        target: View,
        p: WindowManager.LayoutParams,
        onDragEnd: () -> Unit,
        onClick: (() -> Unit)? = null
    ) {
        var sx = 0
        var sy = 0
        var rx = 0f
        var ry = 0f
        var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = p.x; sy = p.y; rx = e.rawX; ry = e.rawY; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - rx
                    val dy = e.rawY - ry
                    if (abs(dx) > dp(4) || abs(dy) > dp(4)) moved = true
                    if (moved) {
                        p.x = sx + dx.toInt()
                        p.y = sy + dy.toInt()
                        safeUpdate(target, p)
                        linesView?.invalidate()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) onDragEnd() else onClick?.invoke()
                    true
                }
                else -> false
            }
        }
    }

    // ---------------------------------------------------------------- линии свайпов

    private inner class LinesView : View(svc) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = dp(6).toFloat()
            strokeCap = Paint.Cap.ROUND
            color = 0x993DA5F5.toInt()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val half = markerSize / 2f
            for (m in markers) {
                val ep = m.endParams ?: continue
                canvas.drawLine(
                    m.startParams.x + half, m.startParams.y + half,
                    ep.x + half, ep.y + half, paint
                )
            }
        }
    }

    private fun addLinesView() {
        val v = LinesView()
        linesView = v
        safeAdd(v, params(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, 0, 0, touchable = false))
    }

    // ---------------------------------------------------------------- панель

    private fun panelButton(label: String, onClick: () -> Unit) = TextView(svc).apply {
        text = label
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x33FFFFFF)
        }
        setOnClickListener { onClick() }
    }

    private fun small(text: String) = TextView(svc).apply {
        this.text = text
        textSize = 11f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
    }

    private fun addPanel() {
        val root = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(6), dp(6), dp(6), dp(8))
            background = GradientDrawable().apply {
                setColor(0xE6202124.toInt())
                cornerRadius = dp(16).toFloat()
            }
        }
        val btnSize = dp(42)
        fun add(v: View, gapTop: Int = 6) {
            root.addView(v, LinearLayout.LayoutParams(btnSize, btnSize).apply { topMargin = dp(gapTop) })
        }

        val handle = small("⠿ ⠿").apply { textSize = 14f }
        root.addView(handle, LinearLayout.LayoutParams(btnSize, dp(24)))

        val play = panelButton("▶") { if (running) stop() else start() }.apply {
            (background as GradientDrawable).setColor(0xFF2ECC71.toInt())
        }
        playBtn = play
        add(play, 2)

        val timer = small("00:00:00")
        timerText = timer
        root.addView(timer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        val info = small("цикл 0")
        infoText = info
        root.addView(info)

        add(panelButton("+●") { addAction(ClickAction.TAP) })
        root.addView(small("тап"))
        add(panelButton("+↕") { addAction(ClickAction.SWIPE) })
        root.addView(small("свайп"))
        add(panelButton("−") { removeLast() })
        add(panelButton("⚙") { openApp() })
        add(panelButton("✕") { hide() })

        val p = params(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, dp(8), dp(140))
        panel = root
        panelParams = p
        safeAdd(root, p)
        makeDraggable(handle, root, p, {})
    }

    /** Поднять панель над метками (метки, добавленные позже, оказываются сверху). */
    private fun bringPanelToFront() {
        val root = panel ?: return
        val p = panelParams ?: return
        safeRemove(root)
        safeAdd(root, p)
    }

    private fun addAction(type: Int) {
        if (running) { toast("Сначала останови"); return }
        val a = ClickAction.create(svc, type, actions.size)
        actions.add(a)
        addMarker(a, actions.size - 1)
        bringPanelToFront()
        syncAndSave()
    }

    private fun removeLast() {
        if (running) { toast("Сначала останови"); return }
        if (markers.isEmpty()) return
        removeMarkerViews(markers.removeAt(markers.lastIndex))
        actions.removeAt(actions.lastIndex)
        linesView?.invalidate()
        syncAndSave()
    }

    private fun openApp() {
        stop()
        val i = Intent(svc, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        svc.startActivity(i)
    }

    private fun toast(s: String) = Toast.makeText(svc, s, Toast.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- выполнение

    fun start() {
        if (actions.isEmpty()) { toast("Добавь хотя бы одну точку"); return }
        syncAndSave()
        config = Store.loadConfig(svc)
        running = true
        step = 0
        cycle = 0
        startTime = SystemClock.elapsedRealtime()
        setMarkersTouchable(false)
        playBtn?.text = "❚❚"
        (playBtn?.background as? GradientDrawable)?.setColor(0xFFE74C3C.toInt())
        infoText?.text = "цикл 0"
        handler.post(tick)
        handler.postDelayed(runStep, 400)
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(runStep)
        handler.removeCallbacks(tick)
        setMarkersTouchable(true)
        playBtn?.text = "▶"
        (playBtn?.background as? GradientDrawable)?.setColor(0xFF2ECC71.toInt())
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val s = (SystemClock.elapsedRealtime() - startTime) / 1000
            timerText?.text = String.format("%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
            handler.postDelayed(this, 500)
        }
    }

    private val runStep = object : Runnable {
        override fun run() {
            if (!running) return
            val elapsed = SystemClock.elapsedRealtime() - startTime
            if (config.stopAfterMin > 0 && elapsed >= config.stopAfterMin * 60_000L) {
                stop(); toast("Время вышло — остановлено"); return
            }
            if (step >= actions.size) {
                step = 0
                cycle++
                infoText?.text = "цикл $cycle"
                if (config.cycles > 0 && cycle >= config.cycles) {
                    stop(); toast("Готово: $cycle циклов"); return
                }
                if (config.cycleDelayMs > 0) {
                    handler.postDelayed(this, config.cycleDelayMs)
                    return
                }
            }
            val idx = step
            step++
            val a = actions[idx]
            val m = markers.getOrNull(idx)
            val self = this
            perform(a, m) {
                if (running) handler.postDelayed(self, max(a.delayMs, 10L))
            }
        }
    }

    private fun centerOnScreen(v: View?): Pair<Float, Float>? {
        if (v == null || v.width == 0) return null
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return Pair(loc[0] + v.width / 2f, loc[1] + v.height / 2f)
    }

    private fun perform(a: ClickAction, m: Marker?, done: () -> Unit) {
        val r = config.randomPx
        fun jit(): Float = if (r > 0) Random.nextInt(-r, r + 1).toFloat() else 0f

        val (x1, y1) = centerOnScreen(m?.start) ?: Pair(a.x1, a.y1)
        val path = Path()
        path.moveTo(max(0f, x1 + jit()), max(0f, y1 + jit()))
        if (a.type == ClickAction.SWIPE) {
            val (x2, y2) = centerOnScreen(m?.end) ?: Pair(a.x2, a.y2)
            path.lineTo(max(0f, x2 + jit()), max(0f, y2 + jit()))
        }
        val dur = a.durationMs.coerceIn(1L, 59_000L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, dur))
            .build()

        val ok = try {
            svc.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) { done() }
                override fun onCancelled(gestureDescription: GestureDescription?) { done() }
            }, null)
        } catch (_: Exception) {
            false
        }
        if (!ok) handler.postDelayed({ done() }, 100)
    }
}
