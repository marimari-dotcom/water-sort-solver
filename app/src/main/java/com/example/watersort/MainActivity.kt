package com.example.watersort

import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.widget.*
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private lateinit var out: TextView
    private lateinit var empties: EditText

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        empties = EditText(this).apply { setText("2"); inputType = 2 }
        out = TextView(this).apply { textSize = 18f }
        val button = Button(this).apply {
            text = "Pick screenshot"
            setOnClickListener {
                val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                startActivityForResult(i, 1)
            }
        }
        val label = TextView(this).apply { text = "Number of empty tubes:" }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 40)
            addView(label); addView(empties); addView(button); addView(out)
        }
        setContentView(ScrollView(this).apply { addView(box) })
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data ?: return
        val extra = empties.text.toString().toIntOrNull() ?: 2
        out.text = "Solving..."
        Thread {
            val result = try {
                val bmp = contentResolver.openInputStream(uri).use {
                    BitmapFactory.decodeStream(it)!!
                }
                run(bmp, extra)
            } catch (e: Throwable) { "Error: $e" }
            runOnUiThread { out.text = result }
        }.start()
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
        for (y in h / 5 until h * 85 / 100) for (x in 0 until w) {
            if (seen[y * w + x] || !liquid(b.getPixel(x * s, y * s))) continue
            val r = Rect(x, y, x, y)
            val stack = ArrayDeque<Int>()
            stack.add(y * w + x)
            seen[y * w + x] = true
            while (stack.isNotEmpty()) {
                val p = stack.removeLast()
                val px = p % w
                val py = p / w
                r.union(px, py)
                for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                    val nx = px + dx
                    val ny = py + dy
                    if (nx !in 0 until w || ny !in h / 5 until h * 85 / 100) continue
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
        // order: top row first, then left to right
        val rows = mutableListOf<MutableList<Rect>>()
        for (r in found.sortedBy { it.bottom }) {
            val last = rows.lastOrNull()
            if (last != null && r.bottom - last[0].bottom < b.height * 0.1) last.add(r)
            else rows.add(mutableListOf(r))
        }
        return rows.flatMap { row -> row.sortedBy { it.left } }
    }

    private fun near(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) +
        abs(Color.green(a) - Color.green(b)) +
        abs(Color.blue(a) - Color.blue(b)) < 70

    private fun run(b: Bitmap, extra: Int): String {
        val rects = findTubes(b)
        if (rects.isEmpty()) return "No tubes found."
        val unit = rects.maxOf { it.height() } / 4.0
        val palette = mutableListOf<Int>()
        val tubes = rects.map { r ->
            val n = (r.height() / unit).roundToInt().coerceIn(1, 4)
            (0 until n).map { i ->
                val c = b.getPixel(r.left + r.width() * 3 / 10,
                    (r.bottom - (i + 0.5) * unit).toInt())
                var k = palette.indexOfFirst { near(it, c) }
                if (k < 0) { palette.add(c); k = palette.size - 1 }
                'A' + k
            }.joinToString("")
        }
        val counts = tubes.joinToString("").groupingBy { it }.eachCount()
        if (counts.values.any { it != 4 })
            return "Color reading failed.\nTubes read: $tubes"

        val names = tubes.indices.map { "Tube ${it + 1}" } +
            (1..extra).map { "Empty $it" }
        val moves = mutableListOf<String>()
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
                    moves.add("${names[i]} → ${names[j]}")
                    if (solve(t)) return true
                    moves.removeAt(moves.size - 1)
                    t[i] = from
                    t[j] = to
                }
            }
            return false
        }

        val start = (tubes + List(extra) { "" }).toMutableList()
        if (!solve(start)) return "No solution found."
        return moves.mapIndexed { i, m -> "${i + 1}. $m" }.joinToString("\n")
    }
}
