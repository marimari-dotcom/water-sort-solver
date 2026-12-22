package com.example.watersort

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.*
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import kotlin.math.abs
import kotlin.math.roundToInt

class SolverService : AccessibilityService() {

    private lateinit var wm: WindowManager
    private var button: Button? = null
    private var marker: View? = null
    private var numberOverlay: View? = null
    private val empties = mutableListOf<PointF>()
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var lastTapTime = 0L

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        showMainButton()
    }

    // ---------- UI ----------

    private fun showMainButton() {
        removeAllOverlays()
        val btn = Button(this).apply {
            text = "TURN ON SOLVER"
            setOnClickListener { startMarking() }
        }
        button = btn
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        p.y = 80
        wm.addView(btn, p)
    }

    private fun startMarking() {
        empties.clear()
        removeAllOverlays()

        val v = object : View(this) {
            private val paint = Paint().apply {
                color = Color.argb(180, 0, 200, 255)
                style = Paint.Style.STROKE
                strokeWidth = 6f
                isAntiAlias = true
            }
            private val textPaint = Paint().apply {
                color = Color.WHITE
                textSize = 42f
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                empties.forEachIndexed { i, p ->
                    canvas.drawCircle(p.x, p.y, 45f, paint)
                    canvas.drawText("${i + 1}", p.x, p.y + 15f, textPaint)
                }
            }
        }.apply {
            setBackgroundColor(0x22000000)
            setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_DOWN) {
                    val now = System.currentTimeMillis()
                    if (now - lastTapTime > 280) {          // debounce double-tap
                        empties.add(PointF(e.rawX, e.rawY))
                        lastTapTime = now
                        button?.text = "GO (${empties.size} empty)"
                        invalidate()
                        toast("Empty ${empties.size} marked")
                    }
                }
                true
            }
        }
        marker = v

        val p = WindowManager.LayoutParams(
            -1, -1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        wm.addView(v, p)

        val btn = Button(this).apply {
            text = "Tap empty tubes then GO"
            setOnClickListener {
                if (empties.isEmpty()) toast("Tap the empty tubes first")
                else go()
            }
        }
        button = btn
        val bp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        bp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        bp.y = 80
        wm.addView(btn, bp)

        toast("Tap each EMPTY tube, then press GO")
    }

    private fun go() {
        marker?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        marker = null
        running = true
        button?.text = "STOP"
        button?.setOnClickListener { stop() }
        handler.postDelayed({ capture() }, 400)
    }

    private fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        showMainButton()
    }

    private fun removeAllOverlays() {
        listOf(button, marker, numberOverlay).forEach { view ->
            try { view?.let { wm.removeView(it) } } catch (_: Exception) {}
        }
        button = null
        marker = null
        numberOverlay = null
    }

    // Clean up when service is disabled / app is force-stopped
    override fun onDestroy() {
        removeAllOverlays()
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        removeAllOverlays()
        return super.onUnbind(intent)
    }

    // ---------- Numbers overlay (shown after detection) ----------

    private fun showNumbers(rects: List<Rect>) {
        try { numberOverlay?.let { wm.removeView(it) } } catch (_: Exception) {}

        val v = object : View(this) {
            private val bgPaint = Paint().apply {
                color = Color.argb(160, 0, 0, 0)
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            private val textPaint = Paint().apply {
                color = Color.YELLOW
                textSize = 48f
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                rects.forEachIndexed { i, r ->
                    val cx = r.exactCenterX()
                    val cy = r.top - 30f
                    canvas.drawCircle(cx, cy, 32f, bgPaint)
                    canvas.drawText("${i + 1}", cx, cy + 16f, textPaint)
                }
            }
        }

        numberOverlay = v
        val p = WindowManager.LayoutParams(
            -1, -1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        wm.addView(v, p)

        // Auto-hide numbers after 4 seconds
        handler.postDelayed({
            try { numberOverlay?.let { wm.removeView(it) } } catch (_: Exception) {}
            numberOverlay = null
        }, 4000)
    }

    // ---------- Core logic ----------

    private fun toast(s: String) =
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun capture() {
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    val bmp = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)!!
                        .copy(Bitmap.Config.ARGB_8888, false)
                    r.hardwareBuffer.close()
                    Thread {
                        try {
                            val (taps, rects) = solveScreen(bmp)
                            handler.post {
                                if (running) {
                                    showNumbers(rects)          // ← numbers appear here
                                    play(taps, 0)
                                }
                            }
                        } catch (e: Exception) {
                            handler.post {
                                toast(e.message ?: "Error")
                                stop()
                            }
                        }
                    }.start()
                }
                override fun onFailure(code: Int) {
                    toast("Screenshot failed: $code")
                    stop()
                }
            })
    }

    private fun tap(p: PointF) {
        val path = Path().apply { moveTo(p.x, p.y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 50)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun play(taps: List<PointF>, i: Int) {
        if (!running) return
        if (i >= taps.size) {
            stop()
            return
        }
        tap(taps[i])
        val wait = if (i % 2 == 0) 350L else 1600L
        handler.postDelayed({ play(taps, i + 1) }, wait)
    }

    private fun liquid(c: Int): Boolean {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        return hsv[1] > 0.65f && hsv[2] > 0.7f
    }

    private fun findTubes(b: Bitmap): List<Rect> {
        val s = 4
        val w = b.width / s
        val h = b.height / s
        val seen = BooleanArray(w * h)
        val found = mutableListOf<Rect>()
        val ys = h / 5 until h * 85 / 100
        for (y in ys) for (x in 0 until w) {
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
            if (r.width() > w * 0.07 && r.height() > h * 0.025)
                found.add(Rect(r.left * s, r.top * s, r.right * s, r.bottom * s))
        }
        return found
    }

    private fun near(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) +
                abs(Color.green(a) - Color.green(b)) +
                abs(Color.blue(a) - Color.blue(b)) < 70

    private fun solveScreen(b: Bitmap): Pair<List<PointF>, List<Rect>> {
        val rects = findTubes(b)
        if (rects.isEmpty()) error("No tubes found")
        val unit = rects.maxOf { it.height() } / 4.0
        val palette = mutableListOf<Int>()
        val tubes = rects.map { r ->
            val n = (r.height() / unit).roundToInt().coerceIn(1, 4)
            (0 until n).map { i ->
                val c = b.getPixel(
                    r.left + r.width() * 3 / 10,
                    (r.bottom - (i + 0.5) * unit).toInt()
                )
                var k = palette.indexOfFirst { near(it, c) }
                if (k < 0) {
                    palette.add(c)
                    k = palette.size - 1
                }
                'A' + k
            }.joinToString("")
        }
        if (tubes.joinToString("").groupingBy { it }.eachCount().values.any { it != 4 })
            error("Color reading failed. Restart the level first")

        val points = rects.map { PointF(it.exactCenterX(), it.exactCenterY()) } + empties
        val moves = mutableListOf<Pair<Int, Int>>()
        val visited = HashSet<String>()

        fun solve(t: MutableList<String>): Boolean {
            if (t.all { it.isEmpty() || (it.length == 4 && it.toSet().size == 1) })
                return true
            if (visited.size > 200000) return false
            if (!visited.add(t.sorted().joinToString(","))) return false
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

        if (!solve((tubes + List(empties.size) { "" }).toMutableList()))
            error("No solution. Did you mark all empty tubes?")
        return moves.flatMap { listOf(points[it.first], points[it.second]) } to rects
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
