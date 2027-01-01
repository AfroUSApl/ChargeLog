package com.afrousapl.chargelab

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object Pal {
    var BG = 0xFF000000.toInt()
    var CARD = 0xFF121216.toInt()
    var STROKE = 0xFF1F1F26.toInt()
    var TRACK = 0xFF1A1A20.toInt()
    var TEXT = 0xFFE8E8EE.toInt()
    var MUTED = 0xFF9AA0AA.toInt()
    var DIM = 0xFF6E6E7C.toInt()
    var GREEN = 0xFF3DDC97.toInt()
    var GREEN_DARK = 0xFF0F2A1F.toInt()
    var ON_ACCENT = 0xFF04150E.toInt()
    var BLUE = 0xFF2BB3FF.toInt()
    var AMBER = 0xFFFFB547.toInt()
    var AMBER_BG = 0xFF2A2010.toInt()
    var RED = 0xFFFF5D5D.toInt()
    var PURPLE = 0xFFB18CFF.toInt()
    var GRID = 0xFF1D1D24.toInt()
    var CHIP = 0xFF1C1C22.toInt()
    var DIVIDER = 0xFF1C1C22.toInt()
    var INNER = 0xFF16161C.toInt()
    var TIP = 0xF01C1C22.toInt()
    var CURSOR = 0xFF555560.toInt()
    var SWITCH_OFF = 0xFF2A2A32.toInt()
    var THUMB_OFF = 0xFF8A8A96.toInt()
    var GRAY_SERIES = 0xFFB8BCC6.toInt()
    var light = false
}

/** Big ring: arc = battery %, centre = power. */
class RingView(ctx: Context) : View(ctx) {
    var progress = 0f
    var label = "CHARGING POWER"
    var value = "—"
    var unit = "W"
    var sub = ""
    var arcColorA = Pal.GREEN
    var arcColorB = Pal.BLUE

    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 14 * d; color = Pal.TRACK
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 14 * d; strokeCap = Paint.Cap.ROUND
    }
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1 * d; color = Pal.INNER
    }
    private val pLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.DIM; textSize = 11 * d; textAlign = Paint.Align.CENTER; letterSpacing = 0.12f
    }
    private val pValue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.TEXT; textSize = 60 * d; textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val pUnit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.MUTED; textSize = 24 * d; textAlign = Paint.Align.LEFT
    }
    private val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.TEXT; textSize = 16 * d; textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (260 * d).toInt()
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), size)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - 12 * d
        rect.set(cx - r, cy - r, cx + r, cy + r)
        c.drawCircle(cx, cy, r, track)
        c.drawCircle(cx, cy, r - 20 * d, inner)
        val sweep = SweepGradient(cx, cy, intArrayOf(arcColorA, arcColorB, arcColorA), floatArrayOf(0f, 0.5f, 1f))
        val m = Matrix()
        m.setRotate(-90f, cx, cy)
        sweep.setLocalMatrix(m)
        arc.shader = sweep
        val p = progress.coerceIn(0f, 1f)
        if (p > 0.005f) c.drawArc(rect, -90f, 360f * p, false, arc)

        c.drawText(label, cx, cy - 42 * d, pLabel)
        val vw = pValue.measureText(value)
        val uw = pUnit.measureText(unit) + 4 * d
        val startX = cx - (vw + uw) / 2f
        c.drawText(value, startX, cy + 20 * d, pValue)
        c.drawText(unit, startX + vw + 4 * d, cy + 20 * d, pUnit)
        c.drawText(sub, cx, cy + 52 * d, pSub)
    }
}

/**
 * Session chart with a real time axis. Up to five series; the first two enabled ones get
 * the left/right axis labels. Pinch = zoom, drag = pan, tap = read values, double-tap = reset.
 */
class ChartView(ctx: Context) : View(ctx) {

    class Ser(
        val key: String, val label: String, val unit: String, val color: Int, val dec: Int,
        val get: (Pt) -> Float, val fixedMin: Float?, val fixedMax: Float?, val minSpan: Float,
    )

    val series = listOf(
        Ser("W", "Power", "W", Pal.GREEN, 1, { it.w }, 0f, null, 5f),
        Ser("A", "Current", "A", Pal.BLUE, 2, { it.a }, 0f, null, 1f),
        Ser("V", "Voltage", "V", Pal.PURPLE, 2, { it.v }, null, null, 0.3f),
        Ser("C", "Battery temp", "°C", Pal.AMBER, 1, { it.bt }, null, null, 6f),
        Ser("P", "Battery", "%", Pal.GRAY_SERIES, 0, { it.pct.toFloat() }, 0f, 100f, 100f),
    )

    /** Points actually drawn (raw, or averaged per % in pctMode). */
    var pts: List<Pt> = emptyList()
        private set
    private var raw: List<Pt> = emptyList()
    private var ghostRaw: List<Pt>? = null
    private var ghostPts: List<Pt> = emptyList()

    /** Fixed time window ending now (1h / 6h / …), 0 = fit the data. Labels then show clock times. */
    var window = 0L
        set(v) { field = v; zoomed = false; cursorT = -1 }

    /** X axis = battery % instead of time ("speed by %"). */
    var pctMode = false
        set(v) {
            field = v; zoomed = false; cursorT = -1; rebuild()
        }

    fun setData(list: List<Pt>, ghost: List<Pt>? = null) {
        raw = list
        ghostRaw = ghost
        rebuild()
        invalidate()
    }

    private fun rebuild() {
        pts = if (pctMode) byPct(raw) else raw
        ghostPts = if (pctMode && ghostRaw != null) byPct(ghostRaw!!) else emptyList()
    }

    /** Average every series per whole %, mapped to t = pct × 60 s so the time axis code can draw it. */
    private fun byPct(list: List<Pt>): List<Pt> {
        if (list.isEmpty()) return emptyList()
        val sums = HashMap<Int, DoubleArray>()   // v a w bt ct + counts
        for (p in list) {
            val acc = sums.getOrPut(p.pct) { DoubleArray(10) }
            val vals = floatArrayOf(p.v, p.a, p.w, p.bt, p.ct)
            for (k in 0..4) if (!vals[k].isNaN()) { acc[k] += vals[k].toDouble(); acc[k + 5] += 1.0 }
        }
        val out = ArrayList<Pt>()
        for (pct in sums.keys.sorted()) {
            val a = sums[pct]!!
            fun avg(k: Int): Float = if (a[k + 5] > 0) (a[k] / a[k + 5]).toFloat() else Float.NaN
            out.add(Pt(pct * 60_000L, pct, avg(0), avg(1), avg(2), avg(3), avg(4)))
        }
        return out
    }

    val enabled = LinkedHashSet<String>().apply { add("W"); add("C") }

    private var zoomed = false
    private var vStart = 0L
    private var vEnd = 0L
    private var cursorT = -1L

    private val d = resources.displayMetrics.density
    private val padL = 34 * d
    private val padR = 34 * d
    private val padT = 10 * d
    private val padB = 22 * d

    private val gridP = Paint().apply { color = Pal.GRID; strokeWidth = 1 * d }
    private val txtL = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10 * d; textAlign = Paint.Align.RIGHT }
    private val txtR = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10 * d; textAlign = Paint.Align.LEFT }
    private val txtX = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10 * d; textAlign = Paint.Align.CENTER; color = Pal.DIM
    }
    private val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * d; strokeJoin = Paint.Join.ROUND
    }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ghostP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * d
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(6 * d, 5 * d), 0f)
        alpha = 170
    }
    private val cursorP = Paint().apply { color = Pal.CURSOR; strokeWidth = 1 * d }
    private val dotP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tipBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.TIP }
    private val tipTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11 * d; color = Pal.TEXT }
    private val emptyP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13 * d; color = Pal.DIM; textAlign = Paint.Align.CENTER
    }
    private val path = Path()
    private val fillPath = Path()

    fun resetZoom() {
        zoomed = false
        cursorT = -1
        invalidate()
    }

    private fun fullRange(): Pair<Long, Long> {
        if (window > 0 && !pctMode) {
            val e = System.currentTimeMillis()
            return Pair(e - window, e)
        }
        if (pts.isEmpty()) return Pair(0L, 60_000L)
        val s = pts.first().t
        val e = max(pts.last().t, s + if (pctMode) 600_000L else 60_000L)
        return Pair(s, e)
    }

    private fun plotW() = width - padL - padR
    private fun plotH() = height - padT - padB
    private fun tx(t: Long): Float = padL + (t - vStart).toFloat() / max(1L, vEnd - vStart) * plotW()
    private fun xt(x: Float): Long = vStart + ((x - padL) / plotW() * (vEnd - vStart)).toLong()

    private fun range(s: Ser, i0: Int, i1: Int): FloatArray {
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (i in i0..i1) {
            val v = s.get(pts[i])
            if (v.isNaN()) continue
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        if (lo == Float.MAX_VALUE) {
            lo = 0f; hi = 1f
        }
        var mn = s.fixedMin ?: lo
        var mx = s.fixedMax ?: hi
        if (s.fixedMin == null && s.fixedMax == null) {
            val mid = (lo + hi) / 2f
            val span = max(hi - lo, s.minSpan) * 1.15f
            mn = mid - span / 2f
            mx = mid + span / 2f
        } else if (s.fixedMax == null) {
            mx = max(hi * 1.1f, mn + s.minSpan)
        }
        // nice rounding to 5 grid steps
        val step = nice((mx - mn) / 5f)
        mn = floor(mn / step) * step
        mx = mn + step * ceil((mx - mn) / step - 0.001f)
        if (mx - mn < step * 5) mx = mn + step * 5
        return floatArrayOf(mn, mx, step)
    }

    private fun nice(raw: Float): Float {
        if (raw <= 0f) return 1f
        val exp = Math.pow(10.0, floor(Math.log10(raw.toDouble()))).toFloat()
        val f = raw / exp
        val n = when {
            f <= 1f -> 1f
            f <= 2f -> 2f
            f <= 2.5f -> 2.5f
            f <= 5f -> 5f
            else -> 10f
        }
        return n * exp
    }

    private fun idxAtOrAfter(t: Long): Int {
        var lo = 0
        var hi = pts.size - 1
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (pts[mid].t < t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    override fun onDraw(c: Canvas) {
        val (fs, fe) = fullRange()
        if (!zoomed) {
            vStart = fs; vEnd = fe
        } else {
            vStart = vStart.coerceIn(fs, fe)
            vEnd = vEnd.coerceIn(vStart + 10_000L, max(fe, vStart + 10_000L))
        }
        val top = padT
        val bottom = height - padB
        val ph = plotH()
        if (pts.size < 2) {
            for (k in 0..5) {
                val y = top + ph * k / 5f
                c.drawLine(padL, y, width - padR, y, gridP)
            }
            emptyP.color = Pal.DIM
            c.drawText(if (pctMode) "Needs at least 2% of charging…" else "Waiting for data…", width / 2f, top + ph / 2f, emptyP)
            return
        }
        var i0 = max(0, idxAtOrAfter(vStart) - 1)
        var i1 = min(pts.size - 1, idxAtOrAfter(vEnd))
        if (i1 <= i0) {
            i0 = 0; i1 = pts.size - 1
        }
        val act = series.filter { enabled.contains(it.key) }

        // grid
        for (k in 0..5) {
            val y = top + ph * k / 5f
            c.drawLine(padL, y, width - padR, y, gridP)
        }
        // x labels
        val spanMin = (vEnd - vStart) / 60_000.0
        val stepMin = listOf(0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 180.0, 240.0, 360.0)
            .firstOrNull { spanMin / it <= 5.5 } ?: 480.0
        val stepMs = (stepMin * 60_000).toLong()
        val clock = window > 0 && !pctMode
        val tz = java.util.TimeZone.getDefault().getOffset(vStart).toLong()
        var tick = when {
            pctMode -> ((vStart + stepMs - 1) / stepMs) * stepMs - fs
            clock -> ((vStart + tz + stepMs - 1) / stepMs) * stepMs - tz - fs     // on whole clock times
            else -> ((vStart - fs) / stepMs) * stepMs
        }
        while (fs + tick <= vEnd) {
            val t = fs + tick
            if (t >= vStart) {
                val x = tx(t)
                c.drawLine(x, top, x, bottom, gridP)
                val mins = tick / 60_000.0
                val lbl = if (pctMode) "${t / 60_000}%"
                else if (clock) String.format("%02d:%02d", ((t + tz) / 3_600_000 % 24).toInt(), ((t + tz) / 60_000 % 60).toInt())
                else if (mins >= 60) String.format("%dh%02d", (mins / 60).toInt(), (mins % 60).toInt())
                else if (stepMin < 1) String.format("%.1fm", mins) else "${mins.toInt()}m"
                c.drawText(lbl, x, height - 6 * d, txtX)
            }
            tick += stepMs
        }

        val pxStep = max(1, (i1 - i0) / max(1, (plotW() / (1.5f * d)).toInt()))
        val ranges = HashMap<String, FloatArray>()
        for ((n, s) in act.withIndex()) {
            val r = range(s, i0, i1)
            ranges[s.key] = r
            // axis labels for first two series
            if (n < 2) {
                val p = if (n == 0) txtL else txtR
                p.color = s.color and 0x00FFFFFF or (0xB0 shl 24)
                var k = 0
                while (k <= 5) {
                    val v = r[0] + r[2] * k
                    val y = bottom - ph * k / 5f
                    val lbl = if (r[2] < 1f) fmt(v.toDouble(), if (r[2] < 0.1f) 2 else 1) else fmt(v.toDouble(), 0)
                    if (n == 0) c.drawText(lbl, padL - 5 * d, y + 3.5f * d, p)
                    else c.drawText(lbl, width - padR + 5 * d, y + 3.5f * d, p)
                    k++
                }
            }
        }
        // ghost: previous charge (pct mode), first series only, dashed
        if (ghostPts.size >= 2 && act.isNotEmpty()) {
            val s0 = act[0]
            val r = ranges[s0.key]
            if (r != null) {
                path.reset()
                var st = false
                for (g in ghostPts) {
                    val v = s0.get(g)
                    if (v.isNaN()) continue
                    val x = tx(g.t)
                    val y = (bottom - (v - r[0]) / (r[1] - r[0]) * ph).coerceIn(top, bottom)
                    if (!st) { path.moveTo(x, y); st = true } else path.lineTo(x, y)
                }
                c.save()
                c.clipRect(padL, top, width - padR, bottom)
                ghostP.color = Pal.GRAY_SERIES
                ghostP.alpha = 170
                c.drawPath(path, ghostP)
                c.restore()
            }
        }
        // series
        for ((n, s) in act.withIndex().reversed()) {
            val r = ranges[s.key] ?: continue
            path.reset()
            fillPath.reset()
            var started = false
            var firstX = 0f
            var lastX = 0f
            var i = i0
            var prevT = 0L
            while (i <= i1) {
                val v = s.get(pts[i])
                if (!v.isNaN()) {
                    val x = tx(pts[i].t)
                    val y = bottom - (v - r[0]) / (r[1] - r[0]) * ph
                    val yc = y.coerceIn(top, bottom)
                    val gap = started && pts[i].t - prevT > 10 * 60_000L     // no readings (monitor stopped): break the line
                    prevT = pts[i].t
                    if (gap) {
                        path.moveTo(x, yc); fillPath.lineTo(lastX, bottom); fillPath.lineTo(x, bottom); fillPath.lineTo(x, yc)
                    } else if (!started) {
                        path.moveTo(x, yc); fillPath.moveTo(x, bottom); fillPath.lineTo(x, yc)
                        firstX = x; started = true
                    } else {
                        path.lineTo(x, yc); fillPath.lineTo(x, yc)
                    }
                    lastX = x
                }
                i += if (i + pxStep > i1 && i != i1) (i1 - i) else pxStep
            }
            if (!started) continue
            c.save()
            c.clipRect(padL, top, width - padR, bottom)
            if (n == 0) {
                fillPath.lineTo(lastX, bottom)
                fillPath.lineTo(firstX, bottom)
                fillPath.close()
                fillP.shader = LinearGradient(
                    0f, top, 0f, bottom,
                    s.color and 0x00FFFFFF or (0x55 shl 24), s.color and 0x00FFFFFF, Shader.TileMode.CLAMP
                )
                c.drawPath(fillPath, fillP)
            }
            lineP.color = s.color
            lineP.strokeWidth = if (n == 0) 2 * d else 1.6f * d
            c.drawPath(path, lineP)
            c.restore()
        }

        // cursor + tooltip
        if (cursorT >= 0 && act.isNotEmpty()) {
            val idx = idxAtOrAfter(cursorT).coerceIn(0, pts.size - 1)
            val p = pts[idx]
            val x = tx(p.t)
            if (x >= padL && x <= width - padR) {
                c.drawLine(x, top, x, bottom, cursorP)
                val lines = ArrayList<Pair<String, Int>>()
                lines.add(Pair(if (pctMode) "at ${p.pct}%" else fmtDur(p.t - fs) + "  ·  " + p.pct + "%", Pal.TEXT))
                for (s in act) {
                    val v = s.get(p)
                    val r = ranges[s.key] ?: continue
                    if (!v.isNaN()) {
                        val y = (bottom - (v - r[0]) / (r[1] - r[0]) * ph).coerceIn(top, bottom)
                        dotP.color = s.color
                        c.drawCircle(x, y, 4 * d, dotP)
                    }
                    lines.add(Pair("${s.label}: ${fmt(v.toDouble(), s.dec)} ${s.unit}", s.color))
                }
                var tw = 0f
                for (l in lines) tw = max(tw, tipTxt.measureText(l.first))
                val bw = tw + 16 * d
                val bh = lines.size * 15 * d + 8 * d
                var bx = x + 8 * d
                if (bx + bw > width - padR) bx = x - 8 * d - bw
                if (bx < padL) bx = padL
                c.drawRoundRect(RectF(bx, top + 2 * d, bx + bw, top + 2 * d + bh), 6 * d, 6 * d, tipBg)
                for ((k, l) in lines.withIndex()) {
                    tipTxt.color = l.second
                    c.drawText(l.first, bx + 8 * d, top + 2 * d + 17 * d + k * 15 * d, tipTxt)
                }
            }
        }
    }

    // ---- gestures ----

    private val scaleDet = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (pts.size < 2) return true
            val (fs, fe) = fullRange()
            if (!zoomed) {
                vStart = fs; vEnd = fe; zoomed = true
            }
            val prev = detector.previousSpanX
            val cur = detector.currentSpanX
            val f = if (prev > 10f && cur > 10f) cur / prev else detector.scaleFactor
            val focusT = xt(detector.focusX)
            val span = ((vEnd - vStart) / f).toLong().coerceIn(20_000L, max(20_000L, fe - fs))
            val ratio = ((detector.focusX - padL) / plotW()).coerceIn(0f, 1f)
            var ns = focusT - (span * ratio).toLong()
            ns = ns.coerceIn(fs, max(fs, fe - span))
            vStart = ns
            vEnd = ns + span
            if (vEnd - vStart >= fe - fs - 1000) zoomed = false
            invalidate()
            return true
        }
    })

    private val gestDet = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (abs(dx) > abs(dy)) parent?.requestDisallowInterceptTouchEvent(true)
            if (!zoomed || pts.size < 2) return false
            val (fs, fe) = fullRange()
            val span = vEnd - vStart
            val shift = (dx / plotW() * span).toLong()
            var ns = (vStart + shift).coerceIn(fs, max(fs, fe - span))
            vStart = ns
            vEnd = ns + span
            invalidate()
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (pts.size < 2) return false
            cursorT = if (cursorT >= 0 && abs(tx(cursorT) - e.x) < 12 * d) -1 else xt(e.x)
            invalidate()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            resetZoom()
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDet.onTouchEvent(event)
        if (!scaleDet.isInProgress) gestDet.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
}

/** Capacity trend: measured mAh per charge over time, with the design capacity as a reference line. */
class TrendView(ctx: Context) : View(ctx) {
    /** (timestamp, mAh) */
    var points: List<Pair<Long, Double>> = emptyList()
    var design = Double.NaN

    private val d = resources.displayMetrics.density
    private val grid = Paint().apply { color = Pal.GRID; strokeWidth = 1 * d }
    private val ref = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.DIM; strokeWidth = 1.2f * d; style = Paint.Style.STROKE
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.GREEN; strokeWidth = 2 * d; style = Paint.Style.STROKE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.GREEN }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.DIM; textSize = 10 * d }
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.DIM; textSize = 13 * d; textAlign = Paint.Align.CENTER }

    override fun onDraw(c: Canvas) {
        val l = 44 * d; val r = width - 10 * d; val t = 10 * d; val b = height - 20 * d
        if (points.size < 2) {
            c.drawText("Needs 2+ charges of ≥20% to show a trend", width / 2f, height / 2f, empty)
            return
        }
        val vals = points.map { it.second } + (if (design.isNaN()) emptyList() else listOf(design))
        var lo = vals.min() * 0.95
        var hi = vals.max() * 1.03
        if (hi - lo < 200) { lo -= 100; hi += 100 }
        val t0 = points.first().first
        val t1 = max(points.last().first, t0 + 86_400_000L)
        fun x(tt: Long) = l + (tt - t0).toFloat() / (t1 - t0) * (r - l)
        fun y(v: Double) = (b - (v - lo) / (hi - lo) * (b - t)).toFloat()
        for (k in 0..4) {
            val v = lo + (hi - lo) * k / 4
            val yy = y(v)
            c.drawLine(l, yy, r, yy, grid)
            c.drawText(fmtInt(v), 2 * d, yy + 3.5f * d, txt)
        }
        if (!design.isNaN()) {
            val yy = y(design)
            c.drawLine(l, yy, r, yy, ref)
            c.drawText("design", r - 40 * d, yy - 4 * d, txt)
        }
        val df = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault())
        c.drawText(df.format(java.util.Date(t0)), l, height - 5 * d, txt)
        val endLbl = df.format(java.util.Date(points.last().first))
        c.drawText(endLbl, r - txt.measureText(endLbl), height - 5 * d, txt)
        val p = Path()
        for ((i, pt) in points.withIndex()) {
            val xx = x(pt.first); val yy = y(pt.second)
            if (i == 0) p.moveTo(xx, yy) else p.lineTo(xx, yy)
        }
        c.drawPath(p, line)
        for (pt in points) c.drawCircle(x(pt.first), y(pt.second), 3.5f * d, dot)
    }
}

/** Overnight plan bar: which charging mode applies at which battery %. */
class PlanBar(ctx: Context) : View(ctx) {
    var fastBelow = 30
    var slowFrom = 75
    var hold = 85
    var pct = -1

    private val d = resources.displayMetrics.density
    private val seg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f * d; color = Pal.MUTED }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.TEXT; strokeWidth = 2.5f * d }
    private val markTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f * d; color = Pal.TEXT; textAlign = Paint.Align.CENTER; typeface = MEDIUM
    }
    private val r = RectF()

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize((300 * d).toInt(), w), (100 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val l = 4 * d; val rr = width - 4 * d
        val top = 22 * d; val bot = top + 20 * d
        fun x(p: Int) = l + (rr - l) * p / 100f
        val sf = minOf(slowFrom, hold)
        val parts = listOf(
            Triple(0, sf, Pal.BLUE), Triple(sf, hold, Pal.GREEN), Triple(hold, 100, Pal.AMBER)
        )
        for ((i, p) in parts.withIndex()) {
            if (p.second <= p.first) continue
            seg.color = p.third
            seg.alpha = if (i == 0) 150 else 230
            r.set(x(p.first) + (if (i == 0) 0f else 1.5f * d), top, x(p.second) - (if (i == 2) 0f else 1.5f * d), bot)
            c.drawRoundRect(r, 5 * d, 5 * d, seg)
        }
        // fast-if-low marker
        seg.color = Pal.BLUE; seg.alpha = 255
        r.set(x(0), top, x(minOf(fastBelow, sf)), bot)
        c.drawRoundRect(r, 5 * d, 5 * d, seg)
        // labels
        txt.textAlign = Paint.Align.LEFT
        txt.color = Pal.BLUE
        c.drawText("Fast if plugged in below $fastBelow%", x(0), bot + 16 * d, txt)
        txt.color = Pal.GREEN
        txt.textAlign = Paint.Align.CENTER
        c.drawText("Slow", (x(sf) + x(hold)) / 2, bot + 32 * d, txt)
        txt.color = Pal.AMBER
        txt.textAlign = Paint.Align.RIGHT
        c.drawText("Pause $hold% → finish before alarm", x(100), bot + 46 * d, txt)
        if (pct in 0..100) {
            val px = x(pct)
            c.drawLine(px, top - 2 * d, px, bot + 2 * d, mark)
            markTxt.color = Pal.TEXT
            c.drawText("▼ $pct%", px.coerceIn(l + 18 * d, rr - 18 * d), top - 6 * d, markTxt)
        }
    }
}

/** Unused helper retained for colour maths. */
internal fun withAlpha(c: Int, a: Int): Int = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
