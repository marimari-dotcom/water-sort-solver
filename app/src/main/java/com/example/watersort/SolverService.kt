Narito ang buong SolverService.kt na may:
 * Deduplicated empties + state mapping (buildPointsAndState) para hindi madoble ang tap points at hindi malito ang solver kapag napuno na ang empty tubes.
 * Anti-freeze DFS cap (seen.size > 25000) + mistouch/no-change recovery + toast feedback kapag nag-re-check.
 * Floating bar na may SOLVE / GO / STOP, CONT, CLR, at ✕ close button (nagdi-disable ng service).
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
import kotlin.math.hypot
import kotlin.math.roundToInt

class SolverService : AccessibilityService() {

    companion object {
        private const val TAG = "SolverService"
    }

    private lateinit var wm: WindowManager
    private var bar: LinearLayout? = null
    private var marker: View? = null

    private val empties = mutableListOf<PointF>()
    private val handler = Handler(Looper.getMainLooper())

    @Volatile private var running = false
    @Volatile private var closed = false
    private var lastTap = 0L
    private var stepCount = 0
    private var sameBoardCount = 0
    private var lastBoardSig: String? = null

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        closed = false
        showBar("SOLVE")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() { stopRun() }
    override fun onDestroy() { closeAll(); super.onDestroy() }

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
                    "MARK" -> if (empties.isEmpty()) toast("Tap empty bottle first") else startRun(clearEmpties = false)
                    "RUN" -> stopRun()
                }
            }
        }

        val contBtn = Button(this).apply {
            text = "CONT"
            visibility = if (state == "SOLVE" && empties.isNotEmpty()) View.VISIBLE else View.GONE
            setOnClickListener { continueFromCurrent() }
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
        layout.addView(contBtn)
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

    private fun startRun(clearEmpties: Boolean) {
        if (clearEmpties) empties.clear()
        removeView(marker); marker = null
        running = true
        stepCount = 0
        sameBoardCount = 0
        lastBoardSig = null
        handler.removeCallbacksAndMessages(null)
        showBar("RUN")
        handler.postDelayed({ if (running && !closed) loopStep() }, 500)
    }

    private fun continueFromCurrent() {
        if (closed) return
        removeView(marker); marker = null
        running = true
        stepCount = 0
        sameBoardCount = 0
        lastBoardSig = null
        handler.removeCallbacksAndMessages(null)
        showBar("RUN")
        toast("Continuing from current screen...")
        handler.postDelayed({ if (running && !closed) loopStep() }, 350)
    }

    private fun stopRun() {
        running = false
        handler.removeCallbacksAndMessages(null)
        removeView(marker); marker = null
        if (!closed) showBar("SOLVE")
    }

    private fun closeAll() {
        closed = true
        running = false
        handler.removeCallbacksAndMessages(null)
        empties.clear()
        removeView(marker); marker = null
        removeView(bar); bar = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try { disableSelf() } catch (_: Exception) {}
        }
        toast("Solver closed")
    }

    private fun loopStep() {
        if (!running || closed) return
        if (stepCount >= 50) {
            toast("Max steps reached — tap CONT to keep going")
            stopRun()
            return
        }
        stepCount++

        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(r: ScreenshotResult) {
                val bmp = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                    ?.copy(Bitmap.Config.ARGB_8888, false)
                r.hardwareBuffer.close()
                if (bmp == null) {
                    handler.postDelayed({ if (running && !closed) loopStep() }, 1000L)
                    return
                }

                Thread {
                    try {
                        val rects = findTubes(bmp)
                        val (state, pts) = buildPointsAndState(bmp, rects)
                        bmp.recycle()

                        val sig = state.joinToString("|")
                        if (sig == lastBoardSig) {
                            sameBoardCount++
                        } else {
                            sameBoardCount = 0
                            lastBoardSig = sig
                        }

                        if (sameBoardCount >= 2) {
                            toast("Re-checking...")
                        }

                        if (state.isNotEmpty() && state.all { it.isEmpty() || (it.length == 4 && it.toSet().size == 1) }) {
                            toast("Level solved!")
                            handler.post { stopRun() }
                            return@Thread
                        }

                        val nextMove = pickNextMove(state, avoidSameBoard = sameBoardCount >= 2)
                        if (nextMove == null) {
                            if (sameBoardCount >= 5) {
                                toast("Stuck — fix mistouch, then tap CONT")
                                handler.post { stopRun() }
                            } else {
                                handler.postDelayed({ if (running && !closed) loopStep() }, 1100L)
                            }
                            return@Thread
                        }

                        val (fromIdx, toIdx) = nextMove
                        val fromPt = pts.getOrNull(fromIdx)
                        val toPt = pts.getOrNull(toIdx)
                        if (fromPt == null || toPt == null) {
                            handler.postDelayed({ if (running && !closed) loopStep() }, 900L)
                            return@Thread
                        }

                        handler.post {
                            if (!running || closed) return@post
                            tap(fromPt)
                            handler.postDelayed({
                                if (!running || closed) return@postDelayed
                                tap(toPt)
                                handler.postDelayed({
                                    if (running && !closed) loopStep()
                                }, 1850L)
                            }, 450L)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Step failed", e)
                        bmp.recycle()
                        handler.postDelayed({ if (running && !closed) loopStep() }, 1100L)
                    }
                }.start()
            }

            override fun onFailure(code: Int) {
                toast("Screenshot err $code")
                handler.postDelayed({ if (running && !closed) loopStep() }, 1100L)
            }
        })
    }

    private fun buildPointsAndState(b: Bitmap, rects: List<Rect>): Pair<List<String>, List<PointF>> {
        if (rects.isEmpty()) return emptyList<String>() to empties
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

        val pts = rects.map { PointF(it.exactCenterX(), it.top + it.height() * 0.25f) }.toMutableList()
        val extraEmpties = empties.filter { e ->
            pts.none { p -> hypot(p.x - e.x, p.y - e.y) < 80f }
        }
        pts.addAll(extraEmpties)

        val state = tubes.toMutableList()
        repeat(extraEmpties.size) { state.add("") }
        return state to pts
    }

    private fun pickNextMove(state: List<String>, avoidSameBoard: Boolean): Pair<Int, Int>? {
        if (state.isEmpty()) return null

        if (!avoidSameBoard) {
            val dfsMoves = mutableListOf<Pair<Int, Int>>()
            val seen = HashSet<String>()
            fun dfs(t: MutableList<String>): Boolean {
                if (t.all { it.isEmpty() || (it.length == 4 && it.toSet().size == 1) }) return true
                if (seen.size > 25000 || !seen.add(t.joinToString("|"))) return false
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
            if (dfs(state.toMutableList()) && dfsMoves.isNotEmpty()) {
                return dfsMoves.first()
            }
        }

        var best: Triple<Int, Int, Int>? = null
        for (i in state.indices) {
            val from = state[i]
            if (from.isEmpty() || (from.length == 4 && from.toSet().size == 1)) continue
            val top = from.last()
            val cnt = from.length - from.trimEnd(top).length
            for (j in state.indices) {
                if (i == j) continue
                val to = state[j]
                if (to.length == 4) continue
                if (to.isNotEmpty() && to.last() != top) continue
                if (to.isEmpty() && cnt == from.length) continue
                val k = minOf(cnt, 4 - to.length)
                var score = k * 10
                if (to.isNotEmpty()) score += 25
                if (to.length + k == 4 && (to + top.toString().repeat(k)).toSet().size == 1) score += 50
                if (avoidSameBoard) score += (i * 7 + j * 13) % 19
                if (best == null || score > best!!.first) best = Triple(score, i, j)
            }
        }
        return best?.let { it.second to it.third }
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

    private fun liquid(c: Int): Boolean {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        return hsv[1] > 0.50f && hsv[2] > 0.50f
    }

    private fun near(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) +
            abs(Color.green(a) - Color.green(b)) +
            abs(Color.blue(a) - Color.blue(b)) < 90

    private fun findTubes(b: Bitmap): List<Rect> {
        val s = 4
        val w = b.width / s; val h = b.height / s
        val seen = BooleanArray(w * h)
        val raw = mutableListOf<Rect>()
        val ys = (h * 0.25f).toInt() until (h * 0.80f).toInt()

        for (y in ys) for (x in (w * 0.05f).toInt() until (w * 0.95f).toInt()) {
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
            val rectPx = Rect(r.left * s, r.top * s, r.right * s, r.bottom * s)
            if (rectPx.width() > b.width * 0.06f && rectPx.height() > rectPx.width() * 1.1f) {
                raw.add(rectPx)
            }
        }
        if (raw.isEmpty()) return emptyList()

        val maxH = raw.maxOf { it.height() }
        val merged = mutableListOf<Rect>()
        for (r in raw.filter { it.height() >= maxH * 0.35f }.sortedWith(compareBy({ it.left }, { it.top }))) {
            val idx = merged.indexOfFirst { m ->
                val ov = minOf(m.right, r.right) - maxOf(m.left, r.left)
                ov > minOf(m.width(), r.width()) * 0.55f && (r.top - m.bottom) in -maxH..(maxH / 2)
            }
            if (idx >= 0) merged[idx].union(r) else merged.add(Rect(r))
        }

        val validated = filterRealBottles(b, merged)
        val bandH = (b.height / 4).coerceAtLeast(1)
        return validated.sortedWith(compareBy({ it.top / bandH }, { it.left }))
    }

    private fun filterRealBottles(b: Bitmap, rects: List<Rect>): List<Rect> {
        if (rects.size <= 2) return rects
        val widths = rects.map { it.width() }.sorted()
        val heights = rects.map { it.height() }.sorted()
        val medW = widths[widths.size / 2].coerceAtLeast(1)
        val medH = heights[heights.size / 2].coerceAtLeast(1)

        return rects.filter { r ->
            val goodSize = r.width() in (medW * 0.65).toInt()..(medW * 1.45).toInt() &&
                r.height() in (medH * 0.60).toInt()..(medH * 1.45).toInt()
            val tallEnough = r.height() > r.width() * 1.30f && r.width() < b.width * 0.25f
            var liquidHits = 0
            for (yf in listOf(0.35f, 0.6f, 0.85f)) {
                val sy = (r.top + r.height() * yf).toInt().coerceIn(0, b.height - 1)
                for (xf in listOf(0.35f, 0.5f, 0.65f)) {
                    val sx = (r.left + r.width() * xf).toInt().coerceIn(0, b.width - 1)
                    if (liquid(b.getPixel(sx, sy))) liquidHits++
                }
            }
            goodSize && tallEnough && liquidHits >= 2
        }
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

