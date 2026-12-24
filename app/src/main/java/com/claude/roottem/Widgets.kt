package com.claude.roottem

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** Formato de velocidad en B/s, KB/s o MB/s (base 1024, como el medidor del sistema). */
fun speedText(bps: Double): String = when {
    bps >= 1048576.0 -> String.format("%.2f MB/s", bps / 1048576.0)
    bps >= 1024.0 -> String.format("%.1f KB/s", bps / 1024.0)
    else -> String.format("%.0f B/s", bps)
}

/** Gráfica de velocidad: bajada en naranja, subida en azul, sobre fondo oscuro. */
class SpeedGraph(ctx: Context) : View(ctx) {
    private val n = 60
    private val down = DoubleArray(n)
    private val up = DoubleArray(n)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lineD = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lineU = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipD = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipU = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipT = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    init {
        bg.color = Color.parseColor("#1B1B1D")
        grid.color = Color.parseColor("#3A3A3E")
        grid.strokeWidth = d
        lineD.color = Color.parseColor("#FF8F00")
        lineD.style = Paint.Style.STROKE
        lineD.strokeWidth = 2f * d
        lineU.color = Color.parseColor("#42A5F5")
        lineU.style = Paint.Style.STROKE
        lineU.strokeWidth = 2f * d
        label.color = Color.parseColor("#B0B0B5")
        label.textSize = 10f * d
        chipD.color = Color.parseColor("#FF8F00")
        chipU.color = Color.parseColor("#1E88E5")
        chipT.color = Color.WHITE
        chipT.textSize = 12f * d
    }

    fun clear() {
        down.fill(0.0); up.fill(0.0); invalidate()
    }

    fun push(dn: Double, upv: Double) {
        for (i in 0 until n - 1) { down[i] = down[i + 1]; up[i] = up[i + 1] }
        down[n - 1] = dn
        up[n - 1] = upv
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (190 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        c.drawRoundRect(RectF(0f, 0f, w, h), 12f * d, 12f * d, bg)
        var mx = 1024.0
        for (i in 0 until n) { if (down[i] > mx) mx = down[i]; if (up[i] > mx) mx = up[i] }
        mx *= 1.15
        val left = 12f * d
        val right = w - 64f * d
        val top = 40f * d
        val bot = h - 14f * d
        for (k in 0..3) {
            val y = top + (bot - top) * k / 3f
            c.drawLine(left, y, right, y, grid)
            c.drawText(speedText(mx * (3 - k) / 3.0), right + 4f * d, y + 4f * d, label)
        }
        fun path(a: DoubleArray): Path {
            val p = Path()
            for (i in 0 until n) {
                val x = left + (right - left) * i / (n - 1f)
                val y = bot - ((bot - top) * (a[i] / mx)).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            return p
        }
        c.drawPath(path(down), lineD)
        c.drawPath(path(up), lineU)
        // etiquetas con la velocidad actual
        val td = "↓ " + speedText(down[n - 1])
        val tu = "↑ " + speedText(up[n - 1])
        var x = left
        for ((t, p) in listOf(Pair(td, chipD), Pair(tu, chipU))) {
            val tw = chipT.measureText(t)
            c.drawRoundRect(RectF(x, 8f * d, x + tw + 16f * d, 32f * d), 12f * d, 12f * d, p)
            c.drawText(t, x + 8f * d, 25f * d, chipT)
            x += tw + 28f * d
        }
    }
}

/** Icono de aparato dibujado por código: 0 móvil, 1 tablet, 2 TV, 3 PC, 4 otro. */
class DevIcon(ctx: Context, var kind: Int, var selected: Boolean = false) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(w: Int, h: Int) {
        val s = (44 * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val s = width.toFloat()
        fill.color = if (selected) Color.parseColor("#C8E6C9") else Color.parseColor("#ECEFEC")
        c.drawRoundRect(RectF(0f, 0f, s, s), s / 2.5f, s / 2.5f, fill)
        line.color = Color.parseColor("#1B5E20")
        line.style = Paint.Style.STROKE
        line.strokeWidth = 2f * d
        val g = Color.parseColor("#1B5E20")
        fun box(l: Float, t: Float, r: Float, b: Float, rad: Float) =
            c.drawRoundRect(RectF(s * l, s * t, s * r, s * b), rad * d, rad * d, line)
        when (kind) {
            0 -> { box(0.36f, 0.2f, 0.64f, 0.8f, 3f); c.drawLine(s * 0.45f, s * 0.7f, s * 0.55f, s * 0.7f, line) }
            1 -> { box(0.24f, 0.28f, 0.76f, 0.72f, 3f); c.drawCircle(s * 0.7f, s * 0.5f, 1.2f * d, line) }
            2 -> { box(0.18f, 0.26f, 0.82f, 0.62f, 3f); c.drawLine(s * 0.5f, s * 0.62f, s * 0.5f, s * 0.74f, line); c.drawLine(s * 0.36f, s * 0.74f, s * 0.64f, s * 0.74f, line) }
            3 -> { box(0.22f, 0.24f, 0.78f, 0.58f, 3f); c.drawLine(s * 0.5f, s * 0.58f, s * 0.5f, s * 0.68f, line); c.drawLine(s * 0.34f, s * 0.7f, s * 0.66f, s * 0.7f, line) }
            else -> {
                fill.color = g
                for (i in 0..2) c.drawCircle(s * (0.32f + 0.18f * i), s * 0.5f, 2.6f * d, fill)
            }
        }
    }

    companion object {
        val names = listOf("Móvil", "Tablet", "TV", "PC", "Otro")
    }
}
