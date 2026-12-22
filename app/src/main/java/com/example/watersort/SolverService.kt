package com.example.watersort

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.*
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import kotlin.math.abs
import kotlin.math.roundToInt

class SolverService : AccessibilityService() {

    private lateinit var wm: WindowManager
    private var controlBar: LinearLayout? = null
    private var actionButton: Button? = null
    private var markerView: View? = null
    private var labelsOverlay: View? = null

    private val empties = mutableListOf<PointF>()
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var overlayHiddenByUser = false
    private var lastTapTime = 0L

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayHiddenByUser = false
        showControlBar()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Optional: keep overlay available when service is active;
        // if the user hid it manually, respect their choice until re-enabled.
        if (event == null || overlayHiddenByUser) return
        if (controlBar == null && !running) {
            showControlBar()
        }
    }

    override fun onInterrupt() {
        stopSolving()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopSolving()
        removeAllOverlays()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopSolving()
        removeAllOverlays()
        super.onDestroy()
    }

    // ---------- Floating Control Bar (SOLVE + Hide "X") ----------

    private fun showControlBar() {
        if (overlayHiddenByUser) return
        removeControlBar()

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 10, 16, 10)
            setBackgroundColor(0xEE222222.toInt())
        }

        val btn = Button(this).apply {
            text = when {
                running -> "STOP"
                markerView != null -> if (empties.isEmpty()) "Tap empty tubes" else "GO (${empties.size} empty)"
                else -> "SOLVE"
            }
            setOnClickListener {
                when {
                    running -> stopSolving()
                    markerView != null -> {
                        if (empties.isEmpty()) {
                            toast("Tap empty tubes first, or press GO if none")
                            startGo()
                        } else {
                            startGo()
                        }
                    }
                    else -> startMarking()
                }
            }
        }

        val hideBtn = Button(this).apply {
            text = "✕"
            minWidth = 0
            minimumWidth = 0
            setOnClickListener {
                stopSolving()
                overlayHiddenByUser = true
                removeAllOverlays()
                toast("Solver hidden. Re-enable Accessibility to show again.")
            }
        }

        bar.addView(btn)
        bar.addView(hideBtn)

        actionButton = btn
        controlBar = bar

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 60
        }

        try {
            wm.addView(bar, params)
        } catch (_: Exception) {
        }
    }

    private fun updateActionButtonText(text: String) {
        handler.post {
            actionButton?.text = text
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
    }

    // ---------- Marking Empty Tubes ----------

    private fun startMarking() {
        empties.clear()
        removeMarkerAndLabels()

        val v = object : View(this) {
            private val circlePaint = Paint().apply {
                color = Color.argb(220, 0, 220, 255)
                style = Paint.Style.STROKE
                strokeWidth = 6f
                isAntiAlias = true
            }
            private val textPaint = Paint().apply {
                color = Color.WHITE
                textSize = 40f
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                empties.forEachIndexed { idx, pt ->
                    canvas.drawCircle(pt.x, pt.y, 44f, circlePaint)
                    canvas.drawText("E${idx + 1}", pt.x, pt.y + 14f, textPaint)
                }
            }
        }.apply {
            setBackgroundColor(0x22FFFFFF)
            setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_DOWN) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTapTime > 260) {
                        empties.add(PointF(e.rawX, e.rawY))
                        lastTapTime = now
                        updateActionButtonText("GO (${empties.size} empty)")
                        invalidate()
                        toast("Marked empty #${empties.size}")
                    }
                }
                true
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )

        try {
            wm.addView(v, params)
            markerView = v
        } catch (_: Exception) {
        }

        showControlBar()
        updateActionButtonText("Tap empty tubes")
        toast("Tap each EMPTY tube, then press the button")
    }

    // ---------- Numbered Labels Overlay on Every Bottle ----------

    private fun showBottleNumbers(points: List<PointF>, tubeCount: Int) {
        removeLabelsOverlay()

        val v = object : View(this) {
            private val badgeBg = Paint().apply {
                color = Color.argb(215, 20, 20, 20)
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            private val badgeBorder = Paint().apply {
                color = Color.YELLOW
                style = Paint.Style.STROKE
                strokeWidth = 4f
                isAntiAlias = true
            }
            private val numPaint = Paint().apply {
                color = Color.YELLOW
                textSize = 40f
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                points.forEachIndexed { idx, pt ->
                    val label = if (idx < tubeCount) "${idx + 1}" else "E${idx - tubeCount + 1}"
                    val yPos = (pt.y - 70f).coerceAtLeast(80f)
                    canvas.drawCircle(pt.x, yPos, 30f, badgeBg)
                    canvas.drawCircle(pt.x, yPos, 30f, badgeBorder)
                    canvas.drawText(label, pt.x, yPos + 14f, numPaint)
                }
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )

        try {
            wm.addView(v, params)
            labelsOverlay = v
        } catch (_: Exception) {
        }
    }

    private fun removeLabelsOverlay() {
        labelsOverlay?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        labelsOverlay = null
    }

    private fun removeMarkerAndLabels() {
        markerView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        markerView = null
        removeLabelsOverlay()
    }

    private fun removeAllOverlays() {
        removeMarkerAndLabels()
        removeControlBar()
    }

    // ---------- Solve & Playback ----------

    private fun startGo() {
        markerView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        markerView = null
        running = true
        updateActionButtonText("STOP")
        handler.postDelayed({ capture() }, 400)
    }

    private fun stopSolving() {
        running = false
        handler.removeCallbacksAndMessages(null)
        removeMarkerAndLabels()
        if (!overlayHiddenByUser) {
            showControlBar()
            updateActionButtonText("SOLVE")
        }
    }

    private fun toast(msg: String) {
        handler.post {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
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
                        stopSolving()
                        return
                    }

                    Thread {
                        try {
                            val plan = solveScreen(bmp)
                            handler.post {
                                if (running) {
                                    showBottleNumbers(plan.allPoints, plan.tubeCount)
                                    playMoves(plan.taps, 0)
                                }
                            }
                        } catch (e: Exception) {
                            toast(e.message ?: "Solve failed")
                            stopSolving()
                        } finally {
                            bmp.recycle()
                        }
                    }.start()
                }

                override fun onFailure(code: Int) {
                    toast("Screenshot failed: $code")
                    stopSolving()
                }
            }
        )
    }

    private fun tap(p: PointF) {
        val path = Path().apply { moveTo(p.x, p.y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 70)
        dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            null,
            null
        )
    }

    private fun playMoves(taps: List<PointF>, index: Int) {
        if (!running) return
        if (index >= taps.size) {
            stopSolving()
            return
        }
        tap(taps[index])
        // Even index = select source tube; odd index = select destination tube & pour
        val delay = if (index % 2 == 0) 450L else 1750L
        handler.postDelayed({ playMoves(taps, index + 1) }, delay)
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

                if (r.width() > w * 0.07 && r.height() > h * 0.025) {
                    found.add(Rect(r.left * s, r.top * s, r.right * s, r.bottom * s))
                }
            }
        }

        // Sort top-to-bottom (by row band), then left-to-right for predictable numbering
        return found.sortedWith(compareBy({ it.top / (b.height / 6) }, { it.left }))
    }

    private fun near(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) +
            abs(Color.green(a) - Color.green(b)) +
            abs(Color.blue(a) - Color.blue(b)) < 70

    private data class SolvePlan(
        val taps: List<PointF>,
        val allPoints: List<PointF>,
        val tubeCount: Int
    )

    private fun solveScreen(b: Bitmap): SolvePlan {
        val rects = findTubes(b)
        if (rects.isEmpty()) error("No tubes found")

        val unit = rects.maxOf { it.height() } / 4.0
        val palette = mutableListOf<Int>()

        val tubes = rects.map { r ->
            val n = (r.height() / unit).roundToInt().coerceIn(1, 4)
            (0 until n).map { i ->
                val sampleY = ((r.bottom - (i + 0.5) * unit).toInt())
                    .coerceIn(0, b.height - 1)
                val sampleX = (r.left + r.width() * 3 / 10)
                    .coerceIn(0, b.width - 1)
                val c = b.getPixel(sampleX, sampleY)
                var k = palette.indexOfFirst { near(it, c) }
                if (k < 0) {
                    palette.add(c)
                    k = palette.size - 1
                }
                'A' + k
            }.joinToString("")
        }

        if (tubes.joinToString("").groupingBy { it }.eachCount().values.any { it != 4 }) {
            error("Color reading failed. Restart the level first")
        }

        // Aim slightly above exactCenterY so short bottom-only fills still tap reliably on the bottle body
        val tubePoints = rects.map {
            PointF(it.exactCenterX(), (it.top + it.height() * 0.35f).coerceAtLeast(it.exactCenterY()))
        }
        val allPoints = tubePoints + empties

        val moves = mutableListOf<Pair<Int, Int>>()
        val visited = HashSet<String>()

        fun solve(t: MutableList<String>): Boolean {
            if (t.all { it.isEmpty() || (it.length == 4 && it.toSet().size == 1) }) {
                return true
            }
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

        if (!solve((tubes + List(empties.size) { "" }).toMutableList())) {
            error("No solution. Did you mark all empty tubes?")
        }

        val taps = moves.flatMap { listOf(allPoints[it.first], allPoints[it.second]) }
        return SolvePlan(taps = taps, allPoints = allPoints, tubeCount = rects.size)
    }
}
