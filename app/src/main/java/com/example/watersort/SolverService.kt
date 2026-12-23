package com.example.watersort

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.*
import android.os.*
import android.util.Log
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import kotlin.math.abs
import kotlin.math.roundToInt

class SolverService : AccessibilityService() {

    companion object {
        private const val TAG = "SolverService"
    }

    private lateinit var wm: WindowManager
    private var controlBar: LinearLayout? = null
    private var actionButton: Button? = null
    private var clearButton: Button? = null
    private var marker: View? = null
    private var numberOverlay: View? = null

    private val empties = mutableListOf<PointF>()
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var hiddenByUser = false
    private var lastTapTime = 0L

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        hiddenByUser = false
        showControlBar(mode = Mode.IDLE)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || hiddenByUser) return
        if (controlBar == null && !running && marker == null) {
            showControlBar(mode = Mode.IDLE)
        }
    }

    override fun onInterrupt() {
        stop()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stop()
        removeAllOverlays()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stop()
        removeAllOverlays()
        super.onDestroy()
    }

    private enum class Mode { IDLE, MARKING, RUNNING }

    // ---------- UI ----------

    private fun showControlBar(mode: Mode) {
        removeControlBar()

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(14, 8, 14, 8)
            setBackgroundColor(0xEE222222.toInt())
        }

        val actionBtn = Button(this).apply {
            text = when (mode) {
                Mode.IDLE -> "TURN ON SOLVER"
                Mode.MARKING -> if (empties.isEmpty()) "Tap empties" else "GO (${empties.size})"
                Mode.RUNNING -> "STOP"
            }
            setOnClickListener {
                when (mode) {
                    Mode.IDLE -> startMarking()
                    Mode.MARKING -> {
                        if (empties.isEmpty()) toast("Tap the empty tubes first")
                        else go()
                    }
                    Mode.RUNNING -> stop()
                }
            }
        }

        val clrBtn = Button(this).apply {
            text = "CLEAR"
            visibility = if (mode == Mode.MARKING) View.VISIBLE else View.GONE
            setOnClickListener {
                empties.clear()
                marker?.invalidate()
                refreshActionText(Mode.MARKING)
                toast("Cleared empty markers")
            }
        }

        val closeBtn = Button(this).apply {
            text = "✕"
            minWidth = 0
            minimumWidth = 0
            setOnClickListener {
                stop()
                hiddenByUser = true
                removeAllOverlays()
                toast("Solver closed")
            }
        }

        bar.addView(actionBtn)
        bar.addView(clrBtn)
        bar.addView(closeBtn)

        actionButton = actionBtn
        clearButton = clrBtn
        controlBar = bar

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 120
        }

        try {
            wm.addView(bar, p)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to show controlBar", e)
        }
    }

    private fun refreshActionText(mode: Mode) {
        handler.post {
            actionButton?.text = when (mode) {
                Mode.IDLE -> "TURN ON SOLVER"
                Mode.MARKING -> if (empties.isEmpty()) "Tap empties" else "GO (${empties.size})"
                Mode.RUNNING -> "STOP"
            }
        }
    }

    private fun removeControlBar() {
        controlBar?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        controlBar = null
        actionButton = null
        clearButton = null
    }

    private fun startMarking() {
        hiddenByUser = false
        empties.clear()
        removeMarkerAndNumbers()

        val v = object : View(this) {
            private val paint = Paint().apply {
                color = Color.argb(200, 0, 200, 255)
                style = Paint.Style.STROKE
                strokeWidth = 6f
                isAntiAlias = true
            }
            private val textPaint = Paint().apply {
                color = Color.WHITE
                textSize = 42f
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                empties.forEachIndexed { i, p ->
                    canvas.drawCircle(p.x, p.y, 45f, paint)
                    canvas.drawText("E${i + 1}", p.x, p.y + 15f, textPaint)
                }
            }
        }.apply {
            setBackgroundColor(0x22000000)
            setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_DOWN) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTapTime > 280) {
                        empties.add(PointF(e.rawX, e.rawY))
                        lastTapTime = now
                        refreshActionText(Mode.MARKING)
                        invalidate()
                        toast("Empty ${empties.size} marked")
                    }
                }
                true
            }
        }

        marker = v
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )

        try {
            wm.addView(v, p)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to show marker", e)
        }

        showControlBar(mode = Mode.MARKING)
        toast("Tap empty tubes, then GO (or ✕ to close)")
    }

    private fun go() {
        marker?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        marker = null
        running = true
        showControlBar(mode = Mode.RUNNING)
        handler.postDelayed({ capture() }, 450)
    }

    private fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        removeMarkerAndNumbers()
        if (!hiddenByUser) {
            showControlBar(mode = Mode.IDLE)
        }
    }

    private fun removeMarkerAndNumbers() {
        listOf(marker, numberOverlay).forEach { view ->
            try {
                view?.let { wm.removeView(it) }
            } catch (_: Exception) {
            }
        }
        marker = null
        numberOverlay = null
    }

    private fun removeAllOverlays() {
        removeMarkerAndNumbers()
        removeControlBar()
    }

    // ---------- Numbers overlay (shown after detection) ----------

    private fun showNumbers(rects: List<Rect>) {
        try {
            numberOverlay?.let { wm.removeView(it) }
        } catch (_: Exception) {
        }

        val v = object : View(this) {
            private val bgPaint = Paint().apply {
                color = Color.argb(180, 0, 0, 0)
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            private val textPaint = Paint().apply {
                color = Color.YELLOW
                textSize = 44f
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                rects.forEachIndexed { i, r ->
                    val cx = r.exactCenterX()
                    val cy = (r.top - 32f).coerceAtLeast(60f)
                    canvas.drawCircle(cx, cy, 32f, bgPaint)
                    canvas.drawText("${i + 1}", cx, cy + 15f, textPaint)
                }
            }
        }

        numberOverlay = v
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        try {
            wm.addView(v, p)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to show numbers", e)
        }

        handler.postDelayed({
            try {
                numberOverlay?.let { wm.removeView(it) }
            } catch (_: Exception) {
            }
            numberOverlay = null
        }, 4000)
    }

    // ---------- Core logic ----------

    private fun toast(s: String) {
        handler.post {
            Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
        }
    }

    private fun capture() {
        if (!running) return
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    val bmp = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                        ?.copy(Bitmap.Config.ARGB_8888, false)
                    r.hardwareBuffer.close()

                    if (bmp == null) {
                        toast("Bitmap conversion failed")
                        stop()
                        return
                    }

                    Thread {
                        try {
                            val (taps, rects) = solveScreen(bmp)
                            handler.post {
                                if (running) {
                                    showNumbers(rects)
                                    play(taps, 0)
                                }
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Solve error", e)
                            toast(e.message ?: "Error")
                            stop()
                        } finally {
                            bmp.recycle()
                        }
                    }.start()
                }

                override fun onFailure(code: Int) {
                    toast("Screenshot failed: $code")
                    stop()
                }
            }
        )
    }

    private fun tap(p: PointF) {
        val path = Path().apply { moveTo(p.x, p.y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun play(taps: List<PointF>, i: Int) {
        if (!running) return
        if (i >= taps.size) {
            stop()
            return
        }
        tap(taps[i])
        val wait = if (i % 2 == 0) 450L else 1850L
        handler.postDelayed({ play(taps, i + 1) }, wait)
    }

    private fun liquid(c: Int): Boolean {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        return hsv[1] > 0.52f && hsv[2] > 0.55f
    }

    private fun mergeSplitTubes(rects: List<Rect>, fallbackHeight: Int, screenHeight: Int): List<Rect> {
        val sorted = rects.sortedWith(compareBy({ it.left }, { it.top }))
        val merged = mutableListOf<Rect>()

        for (r in sorted) {
            val idx = merged.indexOfFirst { m ->
                val overlapX = minOf(m.right, r.right) - maxOf(m.left, r.left)
                val minW = minOf(m.width(), r.width()).coerceAtLeast(1)
                val sameColumn = overlapX > minW * 0.55f
                val closeY = (r.top - m.bottom) in -fallbackHeight..(fallbackHeight / 2)
                sameColumn && closeY
            }
            if (idx >= 0) merged[idx].union(r) else merged.add(Rect(r))
        }

        val bandH = (screenHeight / 6).coerceAtLeast(1)
        return merged.sortedWith(compareBy({ it.top / bandH }, { it.left }))
    }

    private fun findTubes(b: Bitmap): List<Rect> {
        val s = 4
        val w = b.width / s
        val h = b.height / s
        val seen = BooleanArray(w * h)
        val found = mutableListOf<Rect>()
        val ys = h / 6 until h * 88 / 100

        for (y in ys) {
            for (x in 0 until w) {
                if (seen[y * w + x] || !liquid(b.getPixel(x * s, y * s))) continue
                val r = Rect(x, y, x, y)
                val stack = ArrayDeque<Int>()
                stack.add(y * w + x)
                seen[y * w + x] = true

                while (stack.isNotEmpty()) {
                    val p = stack.removeLast()
                    r.union(p % w, p / w)
                    for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                        val nx = p % w + dx
                        val ny = p / w + dy
                        if (nx !in 0 until w || ny !in ys) continue
                        val n = ny * w + nx
                        if (!seen[n] && liquid(b.getPixel(nx * s, ny * s))) {
                            seen[n] = true
                            stack.add(n)
                        }
                    }
                }

                if (r.width() > w * 0.055f && r.height() > h * 0.022f) {
                    found.add(Rect(r.left * s, r.top * s, r.right * s, r.bottom * s))
                }
            }
        }

        if (found.isEmpty()) return emptyList()
        val maxH = found.maxOf { it.height() }
        val filtered = found.filter { it.height() >= maxH * 0.22f }.ifEmpty { found }
        return mergeSplitTubes(filtered, maxH, b.height)
    }

    private fun near(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) +
            abs(Color.green(a) - Color.green(b)) +
            abs(Color.blue(a) - Color.blue(b)) < 75

    private fun sampleColor(b: Bitmap, r: Rect, segIndex: Int, unit: Double): Int {
        val sy = ((r.bottom - (segIndex + 0.45) * unit).toInt()).coerceIn(0, b.height - 1)
        for (xf in listOf(0.3f, 0.5f, 0.7f)) {
            val sx = (r.left + r.width() * xf).toInt().coerceIn(0, b.width - 1)
            val c = b.getPixel(sx, sy)
            if (liquid(c)) return c
        }
        return b.getPixel((r.left + r.width() * 0.5f).toInt().coerceIn(0, b.width - 1), sy)
    }

    private fun solveScreen(b: Bitmap): Pair<List<PointF>, List<Rect>> {
        val rects = findTubes(b)
        if (rects.isEmpty()) error("No tubes found")

        val unit = rects.maxOf { it.height() } / 4.0
        val palette = mutableListOf<Int>()

        val tubes = rects.map { r ->
            val n = (r.height() / unit).roundToInt().coerceIn(1, 4)
            (0 until n).map { i ->
                val c = sampleColor(b, r, i, unit)
                var k = palette.indexOfFirst { near(it, c) }
                if (k < 0) {
                    palette.add(c)
                    k = palette.size - 1
                }
                'A' + k
            }.joinToString("")
        }

        val counts = tubes.joinToString("").groupingBy { it }.eachCount()
        if (counts.values.any { it != 4 }) {
            Log.w(TAG, "Color count mismatch: $counts | tubes=$tubes")
            error("Color reading failed. Restart the level first")
        }

        val tubePoints = rects.map {
            PointF(it.exactCenterX(), (it.top + it.height() * 0.35f).coerceAtLeast(it.exactCenterY()))
        }
        val points = tubePoints + empties

        val moves = mutableListOf<Pair<Int, Int>>()
        val visited = HashSet<String>()

        fun solve(t: MutableList<String>): Boolean {
            if (t.all { it.isEmpty() || (it.length == 4 && it.toSet().size == 1) }) return true
            if (visited.size > 200000) return false
            if (!visited.add(t.joinToString("|"))) return false

            for (i in t.indices) {
                val from = t[i]
                if (from.isEmpty()) continue
                val top = from.last()
                val count = from.length - from.trimEnd(top).length

                for (j in t.indices.sortedBy { t[it].isEmpty() }) {
                    val to = t[j]
                    if (i == j || to.length == 4) continue
                    if (to.isNotEmpty() && to.last() != top) continue
                    if (to.isEmpty() && count == from.length) continue

                    val k = minOf(count, 4 - to.length)
                    t[i] = from.dropLast(k)
                    t[j] = to + top.toString().repeat(k)
                    moves.add(i to j)

                    if (solve(t)) return true

                    moves.removeAt(moves.size - 1)
                    t[i] = from
                    t[j] = to
                }
            }
            return false
        }

        if (!solve((tubes + List(empties.size) { "" }).toMutableList())) {
            error("No solution. Did you mark all empty tubes?")
        }

        return moves.flatMap { listOf(points[it.first], points[it.second]) } to rects
    }
}
