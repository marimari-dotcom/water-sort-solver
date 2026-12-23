package com.example.watersort

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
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
    private var bar: LinearLayout? = null
    private var marker: View? = null
    private var numbersView: View? = null

    private val empties = mutableListOf<PointF>()
    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var running = false
    @Volatile private var closed = false
    private var lastTap = 0L

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        closed = false
        showBar("SOLVE")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() { stopRun() }
    override fun onDestroy() { closeAll(); super.onDestroy() }

    // ---------- Floating Bar (with Close ✕) ----------

    private fun showBar(state: String) {
        if (closed) return
        removeView(bar); bar = null

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 12, 8)
            setBackgroundColor(0xEE181818.toInt())
        }

        val mainBtn = Button(this).apply {
            text = when (state) {
                "MARK" -> if (empties.isEmpty()) "Tap empty" else "GO (${empties.size})"
                "RUN" -> "STOP"
                else -> "SOLVE"
            }
            setOnClickListener {
                when (state) {
                    "SOLVE" -> startMark()
                    "MARK" -> if (empties.isEmpty()) toast("Tap empty bottle first") else startRun()
                    "RUN" -> stopRun()
                }
            }
        }

        val clearBtn = Button(this).apply {
            text = "CLR"
            visibility = if (state == "MARK") View.VISIBLE else View.GONE
            setOnClickListener {
                empties.clear()
                marker?.invalidate()
                showBar("MARK")
            }
        }

        val closeBtn = Button(this).apply {
            text = "✕"
            setOnClickListener { closeAll() }
        }

        layout.addView(mainBtn)
        layout.addView(clearBtn)
        layout.addView(closeBtn)
        bar = layout

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 140
        }
        addView(layout, p)
    }

    private fun hitBar(x: Float, y: Float): Boolean {
        val b = bar ?: return false
        val loc = IntArray(2).also { b.getLocationOnScreen(it) }
        return x in (loc[0] - 24f)..(loc[0] + b.width + 24f) &&
            y in (loc[1] - 24f)..(loc[1] + b.height + 24f)
    }

    private fun startMark() {
        empties.clear()
        removeView(marker); marker = null
        removeView(numbersView); numbersView = null

        val v = object : View(this) {
            private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.CYAN; style = Paint.Style.STROKE; strokeWidth = 6f
            }
            private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textSize = 38f; textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            override fun onDraw(canvas: Canvas) {
                empties.forEachIndexed { i, pt ->
                    canvas.drawCircle(pt.x, pt.y, 42f, ring)
                    canvas.drawText("E${i + 1}", pt.x, pt.y + 13f, txt)
                }
            }
        }.apply {
            setBackgroundColor(0x22000000)
            setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_DOWN && !hitBar(e.rawX, e.rawY)) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTap > 260) {
                        empties.add(PointF(e.rawX, e.rawY))
                        lastTap = now
                        invalidate()
                        showBar("MARK")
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
        addView(v, p)
        showBar("MARK")
        toast("Tap empty bottles, then GO")
    }

    private fun startRun() {
        removeView(marker); marker = null
        running = true
        handler.removeCallbacksAndMessages(null)
        showBar("RUN")
        handler.postDelayed({ if (running && !closed) captureAndSolve() }, 350)
    }

    private fun stopRun() {
        running = false
        handler.removeCallbacksAndMessages(null)
        removeView(marker); marker = null
        removeView(numbersView); numbersView = null
        if (!closed) showBar("SOLVE")
    }

    private fun closeAll() {
        closed = true
        running = false
        handler.removeCallbacksAndMessages(null)
        empties.clear()
        removeView(marker); marker = null
        removeView(numbersView); numbersView = null
        removeView(bar); bar = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try { disableSelf() } catch (_: Exception) {}
        }
        toast("Solver closed")
    }

    // ---------- Numbers Overlay ----------

    private fun showNumbers(rects: List<Rect>) {
        removeView(numbersView); numbersView = null
        val v = object : View(this) {
            private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 0, 0, 0) }
            private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.YELLOW; textSize = 42f; textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            override fun onDraw(canvas: Canvas) {
                rects.forEachIndexed { i, r ->
                    val cx = r.exactCenterX()
                    val cy = (r.top - 30f).coerceAtLeast(60f)
                    canvas.drawCircle(cx, cy, 30f, bg)
                    canvas.drawText("${i + 1}", cx, cy + 14f, txt)
                }
            }
        }
        numbersView = v
        val p = WindowManager.LayoutParams(
            -1, -1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        addView(v, p)
    }

    // ---------- 1. Screenshot -> 2. Think/Plan -> 3. Execute ----------

    private fun captureAndSolve() {
        if (!running || closed) return
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(r: ScreenshotResult) {
                val bmp = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                    ?.copy(Bitmap.Config.ARGB_8888, false)
                r.hardwareBuffer.close()
                if (bmp == null) { toast("Screenshot bitmap null"); stopRun(); return }

                Thread {
                    try {
                        val rects = findTubes(bmp)
                        handler.post { if (running && !closed) showNumbers(rects) }

                        val plan = planMoves(bmp, rects)
                        bmp.recycle()

                        if (plan.moves.isEmpty()) {
                            toast(plan.note)
                            handler.post { stopRun() }
                            return@Thread
                        }

                        toast(plan.note)
                        handler.post { if (running && !closed) executeMoves(plan.moves, 0) }
                    } catch (e: Exception) {
                        Log.e(TAG, "Capture/solve failed", e)
                        bmp.recycle()
                        toast(e.message ?: "Error")
                        handler.post { stopRun() }
                    }
                }.start()
            }

            override fun onFailure(code: Int) {
                toast("Screenshot failed ($code)")
                stopRun()
            }
        })
    }

    private data class Plan(val moves: List<Pair<PointF, PointF>>, val note: String)

    private fun planMoves(b: Bitmap, rects: List<Rect>): Plan {
        if (rects.isEmpty()) return Plan(emptyList(), "No bottles detected")

        val unit = rects.maxOf { it.height() } / 4.0
        val palette = mutableListOf<Int>()

        val tubes = rects.map { r ->
            val n = (r.height() / unit).roundToInt().coerceIn(1, 4)
            (0 until n).map { i ->
                val sy = (r.bottom - (i + 0.45) * unit).toInt().coerceIn(0, b.height - 1)
                val sx = (r.left + r.width() * 0.5f).toInt().coerceIn(0, b.width - 1)
                val c = b.getPixel(sx, sy)
                var k = palette.indexOfFirst { near(it, c) }
                if (k < 0) { palette.add(c); k = palette.size - 1 }
                'A' + k
            }.joinToString("")
        }

        val pts = rects.map { PointF(it.exactCenterX(), it.top + it.height() * 0.35f) } + empties
        val state = (tubes + List(empties.size) { "" }).toMutableList()

        // Strategy A: Exact DFS search
        val dfsMoves = mutableListOf<Pair<Int, Int>>()
        val seen = HashSet<String>()

        fun dfs(t: MutableList<String>): Boolean {
            if (t.all { it.isEmpty() || (it.length == 4 && it.toSet().size == 1) }) return true
            if (seen.size > 150000 || !seen.add(t.joinToString("|"))) return false

            for (i in t.indices) {
                val from = t[i]; if (from.isEmpty()) continue
                val top = from.last()
                val cnt = from.length - from.trimEnd(top).length
                for (j in t.indices.sortedBy { t[it].isEmpty() }) {
                    val to = t[j]
                    if (i == j || to.length == 4) continue
                    if (to.isNotEmpty() && to.last() != top) continue
                    if (to.isEmpty() && cnt == from.length) continue
                    val k = minOf(cnt, 4 - to.length)
                    t[i] = from.dropLast(k); t[j] = to + top.toString().repeat(k)
                    dfsMoves.add(i to j)
                    if (dfs(t)) return true
                    dfsMoves.removeAt(dfsMoves.size - 1)
                    t[i] = from; t[j] = to
                }
            }
            return false
        }

        if (dfs(state.toMutableList())) {
            val taps = dfsMoves.map { (a, bIdx) -> pts[a] to pts[bIdx] }
            return Plan(taps, "Exact solution: ${taps.size} pours")
        }

        // Strategy B: Fallback legal-pour heuristic (when color counts aren't exact 4s)
        val fallback = greedyLegalMoves(state, maxMoves = 16)
        if (fallback.isNotEmpty()) {
            val taps = fallback.map { (a, bIdx) -> pts[a] to pts[bIdx] }
            return Plan(taps, "Approx plan: ${taps.size} pours")
        }

        return Plan(emptyList(), "No legal move found")
    }

    private fun greedyLegalMoves(start: MutableList<String>, maxMoves: Int): List<Pair<Int, Int>> {
        val t = start.toMutableList()
        val out = mutableListOf<Pair<Int, Int>>()
        repeat(maxMoves) {
            var best: Triple<Int, Int, Int>? = null // (score, from, to)
            for (i in t.indices) {
                val from = t[i]
                if (from.isEmpty() || (from.length == 4 && from.toSet().size == 1)) continue
                val top = from.last()
                val cnt = from.length - from.trimEnd(top).length
                for (j in t.indices) {
                    if (i == j) continue
                    val to = t[j]
                    if (to.length == 4) continue
                    if (to.isNotEmpty() && to.last() != top) continue
                    if (to.isEmpty() && cnt == from.length) continue
                    val k = minOf(cnt, 4 - to.length)
                    var score = k * 10
                    if (to.isNotEmpty()) score += 25
                    if (to.length + k == 4 && (to + top.toString().repeat(k)).toSet().size == 1) score += 50
                    if (best == null || score > best!!.first) best = Triple(score, i, j)
                }
            }
            val (_, i, j) = best ?: return out
            val from = t[i]; val to = t[j]; val top = from.last()
            val cnt = from.length - from.trimEnd(top).length
            val k = minOf(cnt, 4 - to.length)
            t[i] = from.dropLast(k); t[j] = to + top.toString().repeat(k)
            out.add(i to j)
        }
        return out
    }

    private fun executeMoves(moves: List<Pair<PointF, PointF>>, idx: Int) {
        if (!running || closed) return
        if (idx >= moves.size) { toast("Execution done"); stopRun(); return }
        val (fromPt, toPt) = moves[idx]
        tap(fromPt)
        handler.postDelayed({
            if (!running || closed) return@postDelayed
            tap(toPt)
            handler.postDelayed({ executeMoves(moves, idx + 1) }, 1750L)
        }, 420L)
    }

    private fun tap(p: PointF) {
        val path = Path().apply { moveTo(p.x, p.y) }
        dispatchGesture(
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
                .build(),
            null, null
        )
    }

    // ---------- Vision Helpers ----------

    private fun liquid(c: Int): Boolean {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        return hsv[1] > 0.45f && hsv[2] > 0.45f
    }

    private fun near(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) +
            abs(Color.green(a) - Color.green(b)) +
            abs(Color.blue(a) - Color.blue(b)) < 95

    private fun findTubes(b: Bitmap): List<Rect> {
        val s = 4
        val w = b.width / s; val h = b.height / s
        val seen = BooleanArray(w * h)
        val raw = mutableListOf<Rect>()
        val ys = h / 6 until h * 88 / 100

        for (y in ys) for (x in 0 until w) {
            if (seen[y * w + x] || !liquid(b.getPixel(x * s, y * s))) continue
            val r = Rect(x, y, x, y)
            val q = ArrayDeque<Int>().apply { add(y * w + x) }
            seen[y * w + x] = true
            while (q.isNotEmpty()) {
                val p = q.removeLast()
                r.union(p % w, p / w)
                for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                    val nx = p % w + dx; val ny = p / w + dy
                    if (nx in 0 until w && ny in ys) {
                        val n = ny * w + nx
                        if (!seen[n] && liquid(b.getPixel(nx * s, ny * s))) {
                            seen[n] = true; q.add(n)
                        }
                    }
                }
            }
            if (r.width() > w * 0.05f && r.height() > h * 0.02f) {
                raw.add(Rect(r.left * s, r.top * s, r.right * s, r.bottom * s))
            }
        }
        if (raw.isEmpty()) return emptyList()

        val maxH = raw.maxOf { it.height() }
        val merged = mutableListOf<Rect>()
        for (r in raw.filter { it.height() >= maxH * 0.2f }.sortedWith(compareBy({ it.left }, { it.top }))) {
            val idx = merged.indexOfFirst { m ->
                val ov = minOf(m.right, r.right) - maxOf(m.left, r.left)
                ov > minOf(m.width(), r.width()) * 0.5f && (r.top - m.bottom) in -maxH..(maxH / 2)
            }
            if (idx >= 0) merged[idx].union(r) else merged.add(Rect(r))
        }
        return merged.sortedWith(compareBy({ it.top / (b.height / 6).coerceAtLeast(1) }, { it.left }))
    }

    private fun toast(msg: String) = handler.post {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun addView(v: View?, p: WindowManager.LayoutParams) {
        if (v == null) return
        try { wm.addView(v, p) } catch (_: Exception) {}
    }

    private fun removeView(v: View?) {
        if (v == null) return
        try { wm.removeViewImmediate(v) } catch (_: Exception) {
            try { wm.removeView(v) } catch (_: Exception) {}
        }
    }
}
