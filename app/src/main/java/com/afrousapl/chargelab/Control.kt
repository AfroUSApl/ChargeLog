package com.afrousapl.chargelab

import android.app.AlarmManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Root charge control: custom charge limit and smart overnight charging.
 * Works by pausing/resuming charging through a kernel switch while the charger stays connected.
 * Runs on the sampler thread (root calls must not block the UI).
 */
object ChargeControl {
    class Method(val label: String, val path: String, val stop: String, val resume: String)

    private val candidates = listOf(
        Method("Samsung slate mode", "/sys/class/power_supply/battery/batt_slate_mode", "1", "0"),
        Method("Input suspend", "/sys/class/power_supply/battery/input_suspend", "1", "0"),
        Method("Charging enabled", "/sys/class/power_supply/battery/charging_enabled", "0", "1"),
        Method("Battery charging enabled", "/sys/class/power_supply/battery/battery_charging_enabled", "0", "1"),
    )

    @Volatile var method: Method? = null
    @Volatile private var detected = false
    /** true while ChargeLog is holding charging off */
    @Volatile var paused = false
    /** Human-readable state for the Live tab, e.g. "Holding at 80% · full by 06:40". */
    @Volatile var reason = ""
    /** Minutes per % above the hold level, learned from your charges (default 1.3). */
    @Volatile var minPerPctHigh = 1.3
    @Volatile private var pausedAt = 0L
    /** Set when the switch makes the charger look unplugged – charge control is then disabled. */
    @Volatile var unsafe = false

    fun detect(): Method? {
        if (detected) return method
        if (Root.available == false) return null
        val sb = StringBuilder()
        for ((i, m) in candidates.withIndex()) sb.append("[ -w ${m.path} ] && echo ok$i; ")
        val out = Root.exec(sb.toString()) ?: return null
        detected = true
        for ((i, m) in candidates.withIndex()) if (out.any { it.trim() == "ok$i" }) {
            method = m; return m
        }
        return null
    }

    private fun write(v: (Method) -> String): Boolean {
        val m = detect() ?: return false
        return Root.exec("echo ${v(m)} > ${m.path}") != null
    }

    fun stop(): Boolean = write { it.stop }
    fun resume(): Boolean = write { it.resume }

    /** Always leave charging enabled (service start/stop, feature switched off, unplug). */
    fun release() {
        SlowMode.restore()
        if (detected && method == null) return
        if (Root.available != true) return
        resume()
        paused = false
    }

    private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())

    /** The last bedtime at or before [t]. */
    fun bedtimeBefore(prefs: Prefs, t: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = t
        c.set(Calendar.HOUR_OF_DAY, prefs.nightBedMin / 60)
        c.set(Calendar.MINUTE, prefs.nightBedMin % 60)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis > t) c.add(Calendar.DAY_OF_YEAR, -1)
        return c.timeInMillis
    }

    /** Next fixed ready-by time after [now]. */
    fun fixedReady(prefs: Prefs, now: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, prefs.nightReadyMin / 60)
        c.set(Calendar.MINUTE, prefs.nightReadyMin % 60)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    /** A ready-by time [t] fits the night when it is 1–14 h away and (with bedtime on) we're past bedtime. */
    private fun fits(prefs: Prefs, t: Long, now: Long, ignoreBedtime: Boolean): Boolean {
        val dt = t - now
        if (dt !in 3_600_000L..14 * 3_600_000L) return false
        if (!prefs.nightBedOn || ignoreBedtime) return true
        val bed = bedtimeBefore(prefs, t)
        return t - bed <= 14 * 3_600_000L && now >= bed
    }

    /**
     * Next "ready by" time for tonight's plan, or null outside the night window.
     * With bedtime on, the plan only runs between bedtime and the alarm / ready-by time,
     * so daytime charging (and daytime alarms) stay normal.
     */
    fun readyTime(ctx: Context, prefs: Prefs, now: Long, ignoreBedtime: Boolean = false): Long? {
        if (prefs.nightUseAlarm) {
            val a = try { ctx.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime } catch (_: Exception) { null }
            if (a != null && fits(prefs, a, now, ignoreBedtime)) return a
        }
        val t = fixedReady(prefs, now)
        return if (fits(prefs, t, now, ignoreBedtime)) t else null
    }

    /** Tonight's plan, for the Night tab (null when no overnight plan is active). */
    class Plan(
        val ready: Long, val resumeAt: Long, val phase: String, val slow: Boolean,
        val lowStart: Boolean, val viaAlarm: Boolean,
    )

    @Volatile var plan: Plan? = null
    /** Battery % when the charger was connected (-1 = not plugged). */
    @Volatile var startPct = -1
    /** Learned charging current in slow mode (A), NaN until measured. */
    @Volatile var slowAmps = Double.NaN
    /** Battery capacity used for time estimates (mAh). */
    @Volatile var capacityMah = 4500.0

    /** Minutes needed to go from the pause level to 100 %. */
    fun finishMinutes(prefs: Prefs): Double {
        val need = (100 - prefs.nightHold).coerceAtLeast(1)
        if (prefs.nightFinishSlow && SlowMode.known() && !slowAmps.isNaN() && slowAmps > 0.1) {
            val mah = need / 100.0 * capacityMah
            return mah / (slowAmps * 1000.0) * 60.0 * 1.35   // 1.35 = taper near 100 %
        }
        return need * minPerPctHigh * (if (prefs.nightFinishSlow && SlowMode.known()) 1.8 else 1.0)
    }

    /** Called on the sampler thread after every reading. */
    fun evaluate(ctx: Context, s: Sample, prefs: Prefs) {
        val wanted = prefs.limitOn || prefs.nightOn
        if (unsafe) {
            if (paused) release()
            SlowMode.restore()
            plan = null
            reason = "Charge control disabled: this phone reports the charger as unplugged while paused"
            return
        }
        if (!wanted || Root.available != true) {
            if (paused) release()
            SlowMode.restore()
            plan = null
            startPct = -1
            reason = if (wanted && Root.available != true) "Charge control needs root" else ""
            return
        }
        if (s.plugged == 0) {
            if (paused) {
                // unplugged within seconds of pausing = the switch hides the charger → never use it again this run
                if (System.currentTimeMillis() - pausedAt < 15_000) unsafe = true
                release()
            }
            SlowMode.restore()
            startPct = -1
            plan = null
            reason = ""
            return
        }
        if (startPct < 0) startPct = s.pct
        val now = System.currentTimeMillis()
        var target = if (prefs.limitOn) prefs.limitPct else 100
        var resumeAt = if (prefs.limitOn) prefs.limitPct - prefs.limitGap else 99
        var why = if (prefs.limitOn) "Charge limit ${prefs.limitPct}%" else ""
        var slow = false
        var newPlan: Plan? = null
        if (prefs.nightOn) {
            val ready = readyTime(ctx, prefs, now)
            if (ready != null) {
                SlowMode.detect()   // sampler thread: find the slow switch before estimating times
                val hold = prefs.nightHold
                val slowFrom = minOf(prefs.nightSlowFrom, hold)
                val lowStart = startPct < prefs.nightFastBelow
                val resumeTime = ready - ((finishMinutes(prefs) + 20) * 60_000).toLong()
                val viaAlarm = prefs.nightUseAlarm && try {
                    ctx.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime == ready
                } catch (_: Exception) { false }
                val phase: String
                if (now < resumeTime) {
                    target = minOf(target, hold)
                    resumeAt = target - 2
                    // fast only when the charge started really low, and only until "slow from"
                    slow = !(lowStart && s.pct < slowFrom)
                    phase = when {
                        paused || s.pct >= target -> "Paused at $target% until ${hm.format(Date(resumeTime))}"
                        !slow -> "Fast charging (battery was low) until $slowFrom%"
                        else -> "Slow charging to $target%"
                    }
                } else {
                    target = 100; resumeAt = 99
                    slow = prefs.nightFinishSlow
                    phase = if (s.pct >= 100 || s.full) "Full – ready" else
                        (if (slow) "Finishing to 100% (slow)" else "Finishing to 100%")
                }
                why = "🌙 $phase · full by ${hm.format(Date(ready))}"
                newPlan = Plan(ready, resumeTime, phase, slow, lowStart, viaAlarm)
            }
        }
        plan = newPlan
        // slow / fast mode
        if (slow) SlowMode.enable() else SlowMode.restore()
        if (SlowMode.active && !paused && !s.amp.isNaN() && s.amp > 0.05 && s.pct < 95) {
            slowAmps = if (slowAmps.isNaN()) s.amp else slowAmps * 0.95 + s.amp * 0.05
        }
        if (target >= 100) {
            if (paused) release()
            reason = why
            return
        }
        if (detect() == null) {
            reason = "No charge-control switch found on this device"
            return
        }
        if (!paused && s.pct >= target) {
            if (stop()) {
                paused = true; pausedAt = now
            }
        } else if (paused && s.pct <= resumeAt) {
            if (resume()) paused = false
        }
        reason = if (paused && newPlan == null) "⏸ Paused at ${s.pct}% – $why" else why
    }

    /** How many saved charges the "minutes per %" figure was learned from (0 = default used). */
    @Volatile var learnedFrom = 0
    /** true when capacityMah was measured from your charges (false = design capacity). */
    @Volatile var capacityMeasured = false

    /**
     * Learn how long the stretch from the pause level to 100 % takes, from saved charges.
     * Counts only minutes when charging was actually happening (current > 0.05 A), so overnight
     * pauses don't inflate it, and stops at the moment the battery first reaches 100 %.
     */
    fun learn(sessions: List<Session>, hold: Int) {
        val rates = ArrayList<Double>()
        for (ses in sessions.take(10)) {
            val pts = ses.pts
            val ia = pts.indexOfFirst { it.pct >= hold }
            if (ia < 0) continue
            var ib = -1
            for (k in ia until pts.size) if (pts[k].pct >= 100) { ib = k; break }
            if (ib <= ia) continue
            var activeMs = 0L
            for (k in ia + 1..ib) {
                val dt = pts[k].t - pts[k - 1].t
                val a = pts[k].a
                if (dt in 1..60_000 && !a.isNaN() && a > 0.05f) activeMs += dt
            }
            val pcts = pts[ib].pct - pts[ia].pct
            if (pcts < 5 || activeMs < 60_000) continue
            rates.add(activeMs / 60_000.0 / pcts)
        }
        learnedFrom = rates.size
        if (rates.isNotEmpty()) minPerPctHigh = rates.average().coerceIn(0.4, 6.0)
    }

    /** Pauses charging for a few seconds and reports whether the current really dropped. */
    fun test(reader: BatteryReader): String {
        if (Root.available != true) return "Root is needed for charge control."
        val m = detect() ?: return "No supported charge-control switch was found on this kernel."
        val before = reader.read()
        if (before.plugged == 0) return "Plug in a charger first, then run the test."
        if (!stop()) return "Could not write to ${m.path}."
        Thread.sleep(6000)
        val during = reader.read()
        resume()
        paused = false
        if (during.plugged == 0) {
            unsafe = true
            return "✗ This switch makes the charger look unplugged, so ChargeLog won't use it.\nMethod: ${m.label}\nCharging has been resumed."
        }
        val ok = !during.amp.isNaN() && (during.amp < 0.15 || during.amp < before.amp * 0.3)
        return (if (ok) "✓ Works. " else "✗ Charging did not stop. ") +
            "Method: ${m.label}\nCurrent: ${fmt(before.amp)} A → ${fmt(during.amp)} A while paused.\nCharging has been resumed."
    }
}

/** Typical charging power per 10 % band for each named charger, and slow-charge explanations. */
object Insights {
    /** name → avg W for bands 0-9, 10-19 … 90-99 (NaN if unknown) */
    @Volatile var typical: Map<String, DoubleArray> = emptyMap()

    fun learn(sessions: List<Session>) {
        val out = HashMap<String, DoubleArray>()
        for ((name, list) in sessions.filter { it.name.isNotBlank() }.groupBy { it.name }) {
            val sum = DoubleArray(10); val n = IntArray(10)
            for (ses in list.take(8)) for (p in ses.pts) {
                if (p.w.isNaN() || p.w <= 0f || (!p.bt.isNaN() && p.bt >= 40f)) continue
                val b = (p.pct / 10).coerceIn(0, 9)
                sum[b] += p.w.toDouble(); n[b]++
            }
            out[name] = DoubleArray(10) { if (n[it] >= 20) sum[it] / n[it] else Double.NaN }
        }
        typical = out
    }

    fun typicalW(name: String, pct: Int): Double {
        if (name.isBlank()) return Double.NaN
        return typical[name]?.get((pct / 10).coerceIn(0, 9)) ?: Double.NaN
    }

    /** One short explanation of the current charging speed, plus a colour (0 ok, 1 info, 2 warn). */
    fun explain(s: Sample, ses: Session?, w: Double): Pair<String, Int> {
        if (s.plugged == 0) return Pair("", 0)
        if (ChargeControl.paused) return Pair(ChargeControl.reason, 1)
        if (SlowMode.active) return Pair("🌙 Slow mode on (overnight plan) – gentler on the battery", 1)
        if (s.full) return Pair("✓ Battery full", 0)
        if (!s.charging) return Pair("Charger connected but not charging – a charge limit or battery protection is active", 1)
        if (!s.battTemp.isNaN() && s.battTemp >= 40.0)
            return Pair("🌡 Slowed: battery is ${fmt(s.battTemp, 1)} °C – Samsung reduces power above ~40 °C", 2)
        val typ = if (ses != null) typicalW(ses.name, s.pct) else Double.NaN
        if (!typ.isNaN() && !w.isNaN() && s.pct < 80 && w < typ * 0.65)
            return Pair("🔌 Slower than usual for ${ses!!.name}: ${fmt(w, 1)} W vs ${fmt(typ, 1)} W – try another cable or clean the port", 2)
        if (s.pct >= 80 || (!s.volt.isNaN() && s.volt >= 4.30))
            return Pair("Normal taper: above ~80% the battery accepts less power (CV phase)", 1)
        if (!s.cpuTemp.isNaN() && s.cpuTemp >= 50.0)
            return Pair("📱 Phone is busy (CPU ${fmt(s.cpuTemp, 0)} °C) – part of the power runs the phone", 1)
        if (!s.chargerMaxW.isNaN() && s.chargerMaxW < 12)
            return Pair("Charger offers only ≈ ${fmt(s.chargerMaxW, 0)} W (normal charging)", 1)
        if (s.charger.startsWith("USB") || s.charger.startsWith("Normal"))
            return Pair("Normal (non-fast) charging – use a fast charger for more power", 1)
        if (ses != null && ses.peakW > 0 && !w.isNaN() && w >= ses.peakW * 0.7)
            return Pair("⚡ Charging at full speed", 0)
        return Pair("Power is below this charge's peak – the phone is managing heat or load", 1)
    }
}

/** Electricity cost of charging (battery energy ÷ charger efficiency × price). */
object Cost {
    fun wallKwh(wh: Double, prefs: Prefs): Double = wh / (prefs.chargerEff / 100.0) / 1000.0
    fun money(kwh: Double, prefs: Prefs): String {
        val v = kwh * prefs.pricePerKwh
        val dec = if (v < 0.1) 3 else 2
        return prefs.currency + String.format(Locale.US, "%.${dec}f", v)
    }

    fun summary(sessions: List<Session>, prefs: Prefs, from: Long): Triple<Int, Double, String> {
        val list = sessions.filter { it.start >= from }
        val kwh = list.sumOf { wallKwh(it.wh, prefs) }
        return Triple(list.size, kwh, money(kwh, prefs))
    }

    fun monthStart(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
}

/** Weekly report text (last 7 days). */
object Report {
    fun build(sessions: List<Session>, prefs: Prefs): String {
        val from = System.currentTimeMillis() - 7 * 86_400_000L
        val week = sessions.filter { it.start >= from }
        if (week.isEmpty()) return "No charges recorded in the last 7 days."
        val wh = week.sumOf { it.wh }
        val kwh = Cost.wallKwh(wh, prefs)
        val temps = week.map { it.maxTemp }.filter { !it.isNaN() }
        val hours = week.sumOf { it.durationMs } / 3_600_000.0
        val sb = StringBuilder()
        sb.append("${week.size} charges · ${fmtDur(week.sumOf { it.durationMs })} plugged in\n")
        sb.append("Energy: ${fmt(wh, 1)} Wh into the battery · ${fmt(kwh, 3)} kWh from the wall · ${Cost.money(kwh, prefs)}\n")
        if (hours > 0) sb.append("Average power: ${fmt(wh / hours, 1)} W · peak ${fmt(week.maxOf { it.peakW }, 1)} W\n")
        if (temps.isNotEmpty()) sb.append("Temperature: max ${fmt(temps.max(), 1)} °C · avg max ${fmt(temps.average(), 1)} °C\n")
        History.chargerStats(week).firstOrNull()?.let { sb.append("Fastest charger: ${it.name} (${fmt(it.avgW, 1)} W avg)\n") }
        val design = (if (prefs.designMah > 0) prefs.designMah else modelDesignMah()).toDouble().takeIf { it > 0 } ?: Double.NaN
        val caps = week.filter { it.start >= prefs.battReplaced }.map { Capacity.of(it, design) }.filter { !it.isNaN() }
        if (caps.isNotEmpty()) sb.append("Measured capacity: ≈ ${fmtInt(caps.average())} mAh\n")
        if (Drain.active && !Drain.avgMa.isNaN()) sb.append("Current drain: ${fmt(Drain.avgMa, 0)} mA average")
        return sb.toString().trim()
    }

    /** Week id like 202651 */
    fun weekId(now: Long): Int {
        val c = Calendar.getInstance(); c.timeInMillis = now
        return c.get(Calendar.YEAR) * 100 + c.get(Calendar.WEEK_OF_YEAR)
    }
}


/**
 * Slow-charging switch (root). Prefers Samsung's kernel switch hv_disable (turns off fast /
 * super-fast charging live); falls back to One UI's own "Fast charging" settings.
 */
object SlowMode {
    private const val HV = "/sys/class/power_supply/battery/hv_disable"
    /** 0 = none, 1 = hv_disable, 2 = One UI settings */
    @Volatile private var kind = -1
    @Volatile var active = false
    private var savedFast = "1"
    private var savedSuper = "1"

    val label: String
        get() = when (kind) { 1 -> "kernel hv_disable"; 2 -> "One UI fast-charging setting"; 0 -> "not available"; else -> "not checked yet" }

    fun available(): Boolean = detect() > 0
    /** Non-blocking: true if a slow switch has already been found. */
    fun known(): Boolean = kind > 0

    fun detect(): Int {
        if (kind >= 0) return kind
        if (Root.available != true) return 0
        val out = Root.exec("[ -w $HV ] && echo hv; echo \"afc=\$(settings get system adaptive_fast_charging)\"") ?: return 0
        kind = when {
            out.any { it.trim() == "hv" } -> 1
            out.any { it.startsWith("afc=") && it.substringAfter("=").trim().let { v -> v == "0" || v == "1" } } -> 2
            else -> 0
        }
        return kind
    }

    fun enable() {
        if (active) return
        when (detect()) {
            1 -> if (Root.exec("echo 1 > $HV") != null) active = true
            2 -> {
                val out = Root.exec(
                    "echo \"f=\$(settings get system adaptive_fast_charging)\"; echo \"s=\$(settings get system super_fast_charging)\""
                ) ?: return
                savedFast = out.firstOrNull { it.startsWith("f=") }?.substringAfter("=")?.trim()?.takeIf { it == "0" || it == "1" } ?: "1"
                savedSuper = out.firstOrNull { it.startsWith("s=") }?.substringAfter("=")?.trim()?.takeIf { it == "0" || it == "1" } ?: "1"
                if (Root.exec("settings put system adaptive_fast_charging 0; settings put system super_fast_charging 0") != null) active = true
            }
        }
    }

    fun restore() {
        if (!active) return
        when (kind) {
            1 -> Root.exec("echo 0 > $HV")
            2 -> Root.exec("settings put system adaptive_fast_charging $savedFast; settings put system super_fast_charging $savedSuper")
        }
        active = false
    }

    /** Switches slow mode on for a moment and reports the power before / during. */
    fun test(reader: BatteryReader): String {
        if (Root.available != true) return "Root is needed for slow mode."
        if (detect() == 0) return "No slow-charging switch was found on this phone."
        val before = reader.read()
        if (before.plugged == 0) return "Plug in a fast charger first, then run the test."
        enable()
        Thread.sleep(15000)
        val during = reader.read()
        restore()
        if (during.plugged == 0) return "✗ The charger disconnected during the test – slow mode can't be used safely on this phone. Fast charging has been restored."
        val ok = !before.watt.isNaN() && !during.watt.isNaN() && during.watt < before.watt * 0.75
        return (if (ok) "✓ Slow mode works. " else "✗ Power didn't drop much. ") +
            "Method: $label\nPower: ${fmt(before.watt, 1)} W → ${fmt(during.watt, 1)} W\n" +
            (if (!ok && kind == 2) "This method may only apply after you unplug and reconnect the charger.\n" else "") +
            "Fast charging has been restored."
    }
}
