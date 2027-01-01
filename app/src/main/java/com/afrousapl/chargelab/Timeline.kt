package com.afrousapl.chargelab

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * The last 24 hours of readings – charging and on battery – for the Live graph's 1h / 6h / 12h / 24h views.
 * One point every 30 s (≈2 900 points), kept in a small binary file. Values are positive (a, w = size of the
 * current/power, whichever way it flows); the battery % line shows charging or draining.
 */
object Timeline {
    const val KEEP_MS = 24 * 3_600_000L
    private const val STEP_MS = 30_000L
    val pts = ArrayList<Pt>()
    private var loaded = false
    private var lastSave = 0L

    @Synchronized
    fun add(ctx: Context, s: Sample) {
        load(ctx)
        val last = pts.lastOrNull()
        if (last != null && s.t - last.t < STEP_MS) return
        pts.add(
            Pt(
                s.t, s.pct, s.volt.toFloat(), Math.abs(s.amp).toFloat(), Math.abs(s.watt).toFloat(),
                s.battTemp.toFloat(), s.chgTemp.toFloat()
            )
        )
        trim(s.t)
        if (s.t - lastSave > 5 * 60_000) save(ctx)
    }

    /** Points from the last [ms] (copy, safe for the UI). */
    @Synchronized
    fun since(ctx: Context, ms: Long): List<Pt> {
        load(ctx)
        val from = System.currentTimeMillis() - ms
        return pts.filter { it.t >= from }
    }

    /** First run: fill from saved charges and the time on battery, so the views aren't empty. */
    @Synchronized
    fun seed(ctx: Context, extra: List<List<Pt>>) {
        load(ctx)
        if (pts.size >= 20) return
        val from = System.currentTimeMillis() - KEEP_MS
        val all = extra.flatten().filter { it.t >= from }.sortedBy { it.t }
        val out = ArrayList<Pt>()
        for (p in all) {
            if (out.isNotEmpty() && p.t - out.last().t < STEP_MS) continue
            out.add(Pt(p.t, p.pct, p.v, Math.abs(p.a), Math.abs(p.w), p.bt, p.ct))
        }
        val have = pts.toList()
        pts.clear()
        pts.addAll((out.filter { o -> have.none { Math.abs(it.t - o.t) < STEP_MS } } + have).sortedBy { it.t })
        save(ctx)
    }

    private fun trim(now: Long) {
        val from = now - KEEP_MS
        var k = 0
        while (k < pts.size && pts[k].t < from) k++
        if (k > 0) pts.subList(0, k).clear()
    }

    private fun file(ctx: Context) = File(ctx.filesDir, "timeline.bin")

    @Synchronized
    fun save(ctx: Context) {
        lastSave = System.currentTimeMillis()
        try {
            val tmp = File(ctx.filesDir, "timeline.tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { o ->
                o.writeInt(1)
                o.writeInt(pts.size)
                for (p in pts) {
                    o.writeLong(p.t); o.writeByte(p.pct)
                    o.writeFloat(p.v); o.writeFloat(p.a); o.writeFloat(p.w); o.writeFloat(p.bt); o.writeFloat(p.ct)
                }
            }
            tmp.renameTo(file(ctx))
        } catch (e: Exception) {
            AppLog.w("Timeline", "could not save: ${e.message}")
        }
    }

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = file(ctx)
            if (!f.exists()) return
            DataInputStream(f.inputStream().buffered()).use { i ->
                if (i.readInt() != 1) return
                val n = i.readInt().coerceIn(0, 10_000)
                repeat(n) {
                    pts.add(Pt(i.readLong(), i.readByte().toInt() and 0xFF, i.readFloat(), i.readFloat(), i.readFloat(), i.readFloat(), i.readFloat()))
                }
            }
            trim(System.currentTimeMillis())
        } catch (e: Exception) {
            pts.clear()
            AppLog.w("Timeline", "could not load: ${e.message}")
        }
    }
}
