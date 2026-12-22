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

    private enum class Mode {
        NONE, WATER, MATCH3, BLOCKS
    }

    private lateinit var wm: WindowManager
    private var controlBar: HorizontalScrollView? = null
    private var waterButton: Button? = null
    private var match3Button: Button? = null
    private var blocksButton: Button? = null
    private var markerView: View? = null
    private var labelsOverlay: View? = null

    private val empties = mutableListOf<PointF>()
    private val handler = Handler(Looper.getMainLooper())
    private var activeMode = Mode.NONE
    private var overlayHiddenByUser = false
    private var lastTapTime = 0L

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayHiddenByUser = false
        showControlBar()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || overlayHiddenByUser) return
        if (controlBar == null && activeMode == Mode.NONE) {
            showControlBar()
        }
    }

    override fun onInterrupt() {
        stopAllModes()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopAllModes()
        removeAllOverlays()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopAllModes()
        removeAllOverlays()
        super.onDestroy()
    }

    // ---------- Floating Control Bar (WATER + MATCH3 + BLOCKS + Hide "X") ----------

    private fun showControlBar() {
        if (overlayHiddenByUser) return
        removeControlBar()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 12, 8)
            setBackgroundColor(0xEE222222.toInt())
        }

        val wBtn = Button(this).apply {
            text = waterLabel()
            setOnClickListener {
                when {
                    activeMode == Mode.WATER -> stopAllModes()
                    markerView != null -> startWaterGo()
                    else -> {
                        stopAllModes()
                        startMarking()
                    }
                }
            }
        }

        val mBtn = Button(this).apply {
            text = if (activeMode == Mode.MATCH3) "STOP M3" else "MATCH3"
            setOnClickListener {
                if (activeMode == Mode.MATCH3) {
                    stopAllModes()
                } else {
                    stopAllModes()
                    activeMode = Mode.MATCH3
                    refreshButtonLabels()
                    toast("Match-3 solver started")
                    handler.postDelayed({ captureAndRunMatch3() }, 350)
                }
            }
        }

        val bBtn = Button(this).apply {
            text = if (activeMode == Mode.BLOCKS) "STOP BLK" else "BLOCKS"
            setOnClickListener {
                if (activeMode == Mode.BLOCKS) {
                    stopAllModes()
                } else {
                    stopAllModes()
                    activeMode = Mode.BLOCKS
                    refreshButtonLabels()
                    toast("Block puzzle solver started")
                    handler.postDelayed({ captureAndRunBlocks() }, 350)
                }
            }
        }

        val hideBtn = Button(this).apply {
            text = "✕"
            minWidth = 0
            minimumWidth = 0
            setOnClickListener {
                stopAllModes()
                overlayHiddenByUser = true
                removeAllOverlays()
                toast("Solver hidden")
            }
        }

        row.addView(wBtn)
        row.addView(mBtn)
        row.addView(bBtn)
        row.addView(hideBtn)

        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }

        waterButton = wBtn
        match3Button = mBtn
        blocksButton = bBtn
        controlBar = scroller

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
            wm.addView(scroller, params)
        } catch (_: Exception) {
        }
    }

    private fun waterLabel(): String = when {
        activeMode == Mode.WATER -> "STOP W"
        markerView != null -> if (empties.isEmpty()) "Tap empty" else "GO (${empties.size})"
        else -> "WATER"
    }

    private fun refreshButtonLabels() {
        handler.post {
            waterButton?.text = waterLabel()
            match3Button?.text = if (activeMode == Mode.MATCH3) "STOP M3" else "MATCH3"
            blocksButton?.text = if (activeMode == Mode.BLOCKS) "STOP BLK" else "BLOCKS"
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
        waterButton = null
        match3Button = null
        blocksButton = null
    }

    // ---------- Marking Empty Tubes (Water Sort) ----------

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
                        refreshButtonLabels()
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
        refreshButtonLabels()
        toast("Tap each EMPTY tube, then press GO")
    }

    // ---------- Numbered Labels Overlay ----------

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

    // ---------- Shared Gesture & Lifecycle Helpers ----------

    private fun stopAllModes() {
        activeMode = Mode.NONE
        handler.removeCallbacksAndMessages(null)
        removeMarkerAndLabels()
        if (!overlayHiddenByUser) {
            showControlBar()
            refreshButtonLabels()
        }
    }

    private fun toast(msg: String) {
        handler.post {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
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

    private fun drag(from: PointF, to: PointF, durationMs: Long = 200L) {
        val path = Path().apply {
            moveTo(from.x, from.y)
            lineTo(to.x, to.y)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            null,
            null
        )
    }

    // ---------- 1. WATER SORT SOLVER ----------

    private fun startWaterGo() {
        markerView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        markerView = null
        activeMode = Mode.WATER
        refreshButtonLabels()
        handler.postDelayed({ captureWater() }, 400)
    }

    private fun captureWater() {
        if (activeMode != Mode.WATER) return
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
                        stopAllModes()
                        return
                    }

                    Thread {
                        try {
                            val plan = solveWaterScreen(bmp)
                            handler.post {
                                if (activeMode == Mode.WATER) {
                                    showBottleNumbers(plan.allPoints, plan.tubeCount)
                                    playWaterMoves(plan.taps, 0)
                                }
                            }
                        } catch (e: Exception) {
                            toast(e.message ?: "Solve failed")
                            stopAllModes()
                        } finally {
                            bmp.recycle()
                        }
                    }.start()
                }

                override fun onFailure(code: Int) {
                    toast("Screenshot failed: $code")
                    stopAllModes()
                }
            }
        )
    }

    private fun playWaterMoves(taps: List<PointF>, index: Int) {
        if (activeMode != Mode.WATER) return
        if (index >= taps.size) {
            stopAllModes()
            return
        }
        tap(taps[index])
        val delay = if (index % 2 == 0) 500L else 1950L
        handler.postDelayed({ playWaterMoves(taps, index + 1) }, delay)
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

        return found.sortedWith(compareBy({ it.top / (b.height / 6) }, { it.left }))
    }

    private fun near(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) +
            abs(Color.green(a) - Color.green(b)) +
            abs(Color.blue(a) - Color.blue(b)) < 70

    private data class WaterPlan(
        val taps: List<PointF>,
        val allPoints: List<PointF>,
        val tubeCount: Int
    )

    private fun solveWaterScreen(b: Bitmap): WaterPlan {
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

        val taps = moves.flatMap { listOf(allPoints[it.first], allPoints[it.second]) }
        return WaterPlan(taps = taps, allPoints = allPoints, tubeCount = rects.size)
    }

    // ---------- 2. MATCH-3 GRID SWAP SOLVER ----------

    private fun captureAndRunMatch3() {
        if (activeMode != Mode.MATCH3) return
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
                        stopAllModes()
                        return
                    }

                    Thread {
                        try {
                            val swap = findBestMatch3Swap(bmp)
                            if (swap != null) {
                                handler.post {
                                    if (activeMode == Mode.MATCH3) {
                                        drag(swap.first, swap.second, 150L)
                                        handler.postDelayed({ captureAndRunMatch3() }, 950L)
                                    }
                                }
                            } else {
                                toast("No match-3 swap found")
                                stopAllModes()
                            }
                        } catch (e: Exception) {
                            toast(e.message ?: "Match-3 error")
                            stopAllModes()
                        } finally {
                            bmp.recycle()
                        }
                    }.start()
                }

                override fun onFailure(code: Int) {
                    toast("Screenshot failed: $code")
                    stopAllModes()
                }
            }
        )
    }

    private fun findBestMatch3Swap(b: Bitmap): Pair<PointF, PointF>? {
        val cols = 8
        val rows = 6
        val left = (b.width * 0.03f).toInt()
        val right = (b.width * 0.97f).toInt()
        val top = (b.height * 0.42f).toInt()
        val bottom = (b.height * 0.72f).toInt()

        val cellW = (right - left).toFloat() / cols
        val cellH = (bottom - top).toFloat() / rows

        val centers = Array(rows) { r ->
            Array(cols) { c ->
                PointF(left + (c + 0.5f) * cellW, top + (r + 0.5f) * cellH)
            }
        }

        val palette = mutableListOf<Int>()
        val grid = Array(rows) { r ->
            IntArray(cols) { c ->
                val pt = centers[r][c]
                val px = b.getPixel(pt.x.toInt().coerceIn(0, b.width - 1), pt.y.toInt().coerceIn(0, b.height - 1))
                var id = palette.indexOfFirst { near(it, px) }
                if (id < 0) {
                    palette.add(px)
                    id = palette.size - 1
                }
                id
            }
        }

        fun countMatchAt(g: Array<IntArray>, r: Int, c: Int): Int {
            val v = g[r][c]
            var hCount = 1
            var lc = c - 1
            while (lc >= 0 && g[r][lc] == v) { hCount++; lc-- }
            var rc = c + 1
            while (rc < cols && g[r][rc] == v) { hCount++; rc++ }

            var vCount = 1
            var ur = r - 1
            while (ur >= 0 && g[ur][c] == v) { vCount++; ur-- }
            var dr = r + 1
            while (dr < rows && g[dr][c] == v) { vCount++; dr++ }

            val hScore = if (hCount >= 3) hCount else 0
            val vScore = if (vCount >= 3) vCount else 0
            return hScore + vScore
        }

        var bestScore = 0
        var bestPair: Pair<PointF, PointF>? = null

        val dirs = listOf(0 to 1, 1 to 0)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                for ((dr, dc) in dirs) {
                    val nr = r + dr
                    val nc = c + dc
                    if (nr !in 0 until rows || nc !in 0 until cols) continue

                    val tmp = grid[r][c]
                    grid[r][c] = grid[nr][nc]
                    grid[nr][nc] = tmp

                    val score = countMatchAt(grid, r, c) + countMatchAt(grid, nr, nc)

                    // Swap back
                    grid[nr][nc] = grid[r][c]
                    grid[r][c] = tmp

                    if (score > bestScore) {
                        bestScore = score
                        bestPair = centers[r][c] to centers[nr][nc]
                    }
                }
            }
        }
        return bestPair
    }

    // ---------- 3. BLOCK PUZZLE (9x9 + 3 DOCK SLOTS) SOLVER ----------

    private fun captureAndRunBlocks() {
        if (activeMode != Mode.BLOCKS) return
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
                        stopAllModes()
                        return
                    }

                    Thread {
                        try {
                            val move = findBestBlockMove(bmp)
                            if (move != null) {
                                handler.post {
                                    if (activeMode == Mode.BLOCKS) {
                                        drag(move.first, move.second, 220L)
                                        handler.postDelayed({ captureAndRunBlocks() }, 650L)
                                    }
                                }
                            } else {
                                toast("No valid block placement found")
                                stopAllModes()
                            }
                        } catch (e: Exception) {
                            toast(e.message ?: "Block solver error")
                            stopAllModes()
                        } finally {
                            bmp.recycle()
                        }
                    }.start()
                }

                override fun onFailure(code: Int) {
                    toast("Screenshot failed: $code")
                    stopAllModes()
                }
            }
        )
    }

    private fun isLightBlock(c: Int): Boolean {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        return hsv[2] > 0.68f && hsv[1] < 0.45f
    }

    private fun findBestBlockMove(b: Bitmap): Pair<PointF, PointF>? {
        val size = 9
        val boardLeft = (b.width * 0.03f).toInt()
        val boardRight = (b.width * 0.97f).toInt()
        val boardTop = (b.height * 0.19f).toInt()
        val boardBottom = (b.height * 0.62f).toInt()

        val cellW = (boardRight - boardLeft).toFloat() / size
        val cellH = (boardBottom - boardTop).toFloat() / size

        val board = Array(size) { r ->
            BooleanArray(size) { c ->
                val x = (boardLeft + (c + 0.5f) * cellW).toInt().coerceIn(0, b.width - 1)
                val y = (boardTop + (r + 0.5f) * cellH).toInt().coerceIn(0, b.height - 1)
                isLightBlock(b.getPixel(x, y))
            }
        }

        // Scan 3 dock slots below the 9x9 grid using a 5x5 sub-sample grid per slot
        val dockTop = (b.height * 0.65f).toInt()
        val dockBottom = (b.height * 0.78f).toInt()
        val slotW = (b.width * 0.90f) / 3f
        val dockStartX = b.width * 0.05f

        data class CandidatePiece(
            val slotCenter: PointF,
            val cells: List<Pair<Int, Int>>
        )

        val pieces = mutableListOf<CandidatePiece>()
        for (s in 0 until 3) {
            val sLeft = dockStartX + s * slotW + slotW * 0.12f
            val sRight = dockStartX + (s + 1) * slotW - slotW * 0.12f
            val sTop = dockTop + (dockBottom - dockTop) * 0.12f
            val sBottom = dockBottom - (dockBottom - dockTop) * 0.12f

            val mini = 5
            val mw = (sRight - sLeft) / mini
            val mh = (sBottom - sTop) / mini
            val active = mutableListOf<Pair<Int, Int>>()

            for (mr in 0 until mini) {
                for (mc in 0 until mini) {
                    val px = (sLeft + (mc + 0.5f) * mw).toInt().coerceIn(0, b.width - 1)
                    val py = (sTop + (mr + 0.5f) * mh).toInt().coerceIn(0, b.height - 1)
                    if (isLightBlock(b.getPixel(px, py))) {
                        active.add(mr to mc)
                    }
                }
            }

            if (active.isNotEmpty()) {
                val minR = active.minOf { it.first }
                val minC = active.minOf { it.second }
                val norm = active.map { (it.first - minR) to (it.second - minC) }
                pieces.add(CandidatePiece(PointF((sLeft + sRight) * 0.5f, (sTop + sBottom) * 0.5f), norm))
            }
        }

        var bestScore = Int.MIN_VALUE
        var bestMove: Pair<PointF, PointF>? = null

        for (piece in pieces) {
            val pRows = piece.cells.maxOf { it.first } + 1
            val pCols = piece.cells.maxOf { it.second } + 1

            for (r in 0..size - pRows) {
                for (c in 0..size - pCols) {
                    if (piece.cells.any { (dr, dc) -> board[r + dr][c + dc] }) continue

                    // Simulate placement
                    val next = Array(size) { rr -> board[rr].copyOf() }
                    for ((dr, dc) in piece.cells) {
                        next[r + dr][c + dc] = true
                    }

                    var clearedLines = 0
                    for (rr in 0 until size) {
                        if ((0 until size).all { cc -> next[rr][cc] }) clearedLines++
                    }
                    for (cc in 0 until size) {
                        if ((0 until size).all { rr -> next[rr][cc] }) clearedLines++
                    }
                    for (br in 0 until size step 3) {
                        for (bc in 0 until size step 3) {
                            var full = true
                            for (dr in 0 until 3) {
                                for (dc in 0 until 3) {
                                    if (!next[br + dr][bc + dc]) full = false
                                }
                            }
                            if (full) clearedLines++
                        }
                    }

                    val filledCount = next.sumOf { row -> row.count { it } }
                    val score = clearedLines * 100 - filledCount + piece.cells.size

                    if (score > bestScore) {
                        bestScore = score
                        val targetX = boardLeft + (c + pCols * 0.5f) * cellW
                        val targetY = boardTop + (r + pRows * 0.5f) * cellH
                        bestMove = piece.slotCenter to PointF(targetX, targetY)
                    }
                }
            }
        }

        return bestMove
    }
}
