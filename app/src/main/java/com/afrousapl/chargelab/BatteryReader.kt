package com.afrousapl.chargelab

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.File

/**
 * Reads live battery values. With root it batch-reads Samsung's sysfs nodes in one shell
 * call (the same nodes the old app used, plus a few more). Without root it falls back to
 * the public BatteryManager API.
 */
class BatteryReader(private val ctx: Context, private val prefs: Prefs) {
    private val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private var cpuZones: List<String>? = null

    private val keys = listOf(
        "capacity", "voltage_now", "current_now", "batt_current_ua_now", "temp", "batt_temp",
        "chg_temp", "usb_temp", "wpc_temp", "status", "charge_type", "direct_charging_iin",
        "direct_charging_step", "time_to_full_now", "hv_charger_status", "current_avg"
    )

    /** Some older kernels (e.g. Galaxy S5) report 0 mA on battery in current_now; the real value is in another node. */
    @Volatile private var altPath: String? = null
    /** true once the current has ever been negative (the kernel reports a direction) */
    private var sawNegative = false
    private var zeroCount = 0
    private var lastAltSearch = 0L

    private fun findAltCurrent(): String? {
        val lines = Root.exec(
            "for f in /sys/class/power_supply/*/current_now /sys/class/power_supply/*/current_avg; do echo \"\$f=\$(cat \$f 2>/dev/null)\"; done"
        ) ?: return null
        val pick = lines.mapNotNull { l ->
            val i = l.indexOf('='); if (i <= 0) return@mapNotNull null
            val path = l.substring(0, i); val v = l.substring(i + 1).trim().toDoubleOrNull() ?: return@mapNotNull null
            if (path == "$BAT/current_now" || Math.abs(v) < 1) null else path to v
        }.sortedBy { if (it.first.startsWith("$BAT/")) 0 else 1 }   // prefer the battery's own current_avg
        val p = pick.firstOrNull()?.first
        AppLog.i("Reader", if (p != null) "current_now reads 0 on battery – using $p instead" else "current_now reads 0 on battery and no other current source was found (${lines.size} nodes checked)")
        return p
    }

    private fun liveCmd(zones: List<String>): String {
        val sb = StringBuilder()
        sb.append("cd $BAT 2>/dev/null; for f in ").append(keys.joinToString(" "))
            .append("; do echo \"\$f=\$(cat \$f 2>/dev/null)\"; done")
        for (z in zones) sb.append("; echo \"tz=\$(cat ").append(z).append("/temp 2>/dev/null)\"")
        altPath?.let { sb.append("; echo \"alt_current=\$(cat ").append(it).append(" 2>/dev/null)\"") }
        return sb.toString()
    }

    private fun findCpuZones(): List<String> {
        val m = Root.exec(
            "for z in /sys/class/thermal/thermal_zone*; do echo \"\$z=\$(cat \$z/type 2>/dev/null)\"; done"
        ) ?: return emptyList()
        val out = ArrayList<String>()
        for (l in m) {
            val i = l.indexOf('=')
            if (i <= 0) continue
            val type = l.substring(i + 1).lowercase()
            if ((type.startsWith("cpu") || type.contains("cpuss") || type.startsWith("ap_therm"))
                && !type.contains("freq") && !type.contains("isolate")
            ) out.add(l.substring(0, i))
        }
        if (out.isEmpty()) out.add("/sys/class/thermal/thermal_zone0")
        return out.take(24)
    }

    fun read(): Sample {
        val now = System.currentTimeMillis()
        val st: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = st?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val level = st?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = st?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val stPct = if (level >= 0 && scale > 0) level * 100 / scale else 0
        val stVolt = (st?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000.0
        val stTemp = (st?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val status = st?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) ?: 0
        val full = status == BatteryManager.BATTERY_STATUS_FULL
        val charging = plugged > 0 && (status == BatteryManager.BATTERY_STATUS_CHARGING || full)
        // Extras every app can read (no root): charger capability and, on Android 14+, cycle count.
        val maxI = st?.getIntExtra("max_charging_current", 0) ?: 0
        val maxV = st?.getIntExtra("max_charging_voltage", 0) ?: 0
        val chargerMaxW = if (plugged > 0 && maxI > 0 && maxV > 0) {
            val a = if (maxI > 20000) maxI / 1e6 else maxI / 1000.0
            val v = if (maxV > 100000) maxV / 1e6 else maxV / 1000.0
            (a * v).takeIf { it in 0.5..200.0 } ?: Double.NaN
        } else Double.NaN
        val cycles = st?.getIntExtra("android.os.extra.CYCLE_COUNT", -1) ?: -1
        val counterRaw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val counterMah = if (counterRaw > 0 && counterRaw != Int.MAX_VALUE)
            (if (counterRaw > 100000) counterRaw / 1000.0 else counterRaw.toDouble()) else Double.NaN

        var m: Map<String, String>? = null
        var temps: List<Double> = emptyList()
        if (Root.available != false) {
            if (cpuZones == null) cpuZones = findCpuZones()
            val lines = Root.exec(liveCmd(cpuZones ?: emptyList()))
            if (lines != null) {
                val map = HashMap<String, String>()
                val tz = ArrayList<Double>()
                for (l in lines) {
                    val i = l.indexOf('=')
                    if (i <= 0) continue
                    val k = l.substring(0, i)
                    val v = l.substring(i + 1).trim()
                    if (k == "tz") {
                        v.toDoubleOrNull()?.let { tz.add(if (it > 1000) it / 1000.0 else it) }
                    } else map[k] = v
                }
                m = map
                temps = tz.filter { it in 5.0..130.0 }
            }
        }
        val root = m != null
        fun num(k: String): Double? = m?.get(k)?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()

        val pct = num("capacity")?.toInt() ?: stPct

        val volt = num("voltage_now")?.let { if (it > 100000) it / 1e6 else if (it > 100) it / 1000.0 else it }
            ?: if (stVolt > 0) stVolt else Double.NaN

        // batt_current_ua_now is µA on newer Samsungs, but the Galaxy S5 fills it with the same mA number as
        // current_now – when the two are equal, current_now (with its unit detection) is used instead.
        val uaNow = num("batt_current_ua_now")
        val cNow = num("current_now")
        val uaIsMa = uaNow != null && cNow != null && Math.abs(uaNow) >= 1 && Math.abs(uaNow - cNow) <= Math.abs(cNow) * 0.1 + 1
        var amp = (if (uaIsMa) null else uaNow?.let { it / 1e6 })
            ?: cNow?.let { toAmp(it) }
            ?: run {
                // Android's own value: its unit can differ from the kernel file's, so it's detected on its own
                val raw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                if (raw == Int.MIN_VALUE || raw == Int.MAX_VALUE) Double.NaN else toAmp(raw.toDouble(), "android")
            }
        // Some kernels (Galaxy S5) give the size of the current but never a minus sign: then the direction
        // comes from the charging state.
        if (!amp.isNaN()) {
            if (amp < -0.001) sawNegative = true
            if (!sawNegative && !prefs.invertCurrent && amp > 0.001 && !charging) amp = -amp
        }
        // current_now stuck at 0 while on battery: use another source (found once, then read every time)
        if (plugged == 0 && (amp.isNaN() || Math.abs(amp) < 0.001)) {
            val alt = num("alt_current")?.let { toAmp(it, "alt") }?.takeIf { Math.abs(it) >= 0.001 }
                ?: num("current_avg")?.let { toAmp(it, "current_avg") }?.takeIf { Math.abs(it) >= 0.001 }
                ?: run {
                    val raw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
                    if (raw == Int.MIN_VALUE || raw == Int.MAX_VALUE || raw == 0) null else toAmp(raw.toDouble(), "average")
                }
            if (alt != null) amp = if (alt > 0) -alt else alt   // on battery the current flows out
            else if (root && altPath == null && ++zeroCount >= 3 && now - lastAltSearch > 10 * 60_000L) {
                lastAltSearch = now
                altPath = findAltCurrent()
            }
        } else if (plugged == 0) zeroCount = 0
        if (prefs.invertCurrent && !amp.isNaN()) amp = -amp

        val watt = if (volt.isNaN() || amp.isNaN()) Double.NaN else volt * amp

        val battTemp = (num("temp") ?: num("batt_temp"))?.let { it / 10.0 } ?: stTemp
        val chgTemp = (num("chg_temp") ?: num("usb_temp"))?.let { it / 10.0 } ?: Double.NaN
        val cpuTemp = if (temps.isNotEmpty()) temps.max() else readCpuNoRoot()

        val inputAmp = num("direct_charging_iin")?.let { if (it > 20000) it / 1e6 else it / 1000.0 }
            ?.takeIf { it > 0.01 } ?: Double.NaN
        val step = num("direct_charging_step")?.toInt() ?: -1

        var ttf = num("time_to_full_now")?.toLong() ?: -1L
        if (ttf <= 0 && charging) {
            val r = bm.computeChargeTimeRemaining()
            if (r > 0) ttf = r / 1000
        }
        if (!charging) ttf = -1

        val charger = chargerLabel(plugged, num("hv_charger_status")?.toInt() ?: -1, m?.get("charge_type"), chargerMaxW)

        return Sample(
            now, pct, volt, amp, watt, battTemp, chgTemp, cpuTemp, inputAmp, step, ttf,
            plugged, charging, full, charger, root, chargerMaxW, cycles, counterMah
        )
    }

    /**
     * Samsung phones report current in mA, many tablets/kernels in µA. Auto mode switches to µA
     * for good once it sees a value no phone could draw in mA (> 10 000 mA).
     */
    /** µA detection is kept per source: one kernel can report current_now in mA and current_avg in µA (Galaxy S5). */
    private val microAmps = HashSet<String>()

    private fun toAmp(raw: Double, src: String = "main"): Double {
        val forced = if (src == "main") prefs.currentUnit else 0
        return when (forced) {
            1 -> raw / 1000.0
            2 -> raw / 1e6
            else -> {
                if (Math.abs(raw) > 10000 && microAmps.add(src)) AppLog.i("Reader", "current from '$src' is in µA")
                if (src in microAmps) raw / 1e6 else raw / 1000.0
            }
        }
    }


    private fun readCpuNoRoot(): Double = try {
        val v = File("/sys/class/thermal/thermal_zone0/temp").readText().trim().toDouble()
        if (v > 1000) v / 1000.0 else v
    } catch (_: Exception) {
        Double.NaN
    }

    private fun chargerLabel(plugged: Int, hv: Int, chargeType: String?, maxW: Double): String {
        if (plugged == 0) return ""
        if (plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS) return "Wireless charging"
        return when (hv) {
            3 -> "Super Fast Charging 2.0 · 45W"
            2 -> "Super Fast Charging · 25W"
            1 -> "Fast Charging · 15W"
            else -> when {
                !maxW.isNaN() && maxW >= 20 -> "Super Fast Charging · charger ≈ ${Math.round(maxW)} W"
                !maxW.isNaN() && maxW >= 12 -> "Fast Charging · charger ≈ ${Math.round(maxW)} W"
                !maxW.isNaN() && plugged != BatteryManager.BATTERY_PLUGGED_USB ->
                    "Normal charging · charger ≈ ${Math.round(maxW)} W"
                !chargeType.isNullOrBlank() && !chargeType.equals("N/A", true) &&
                    !chargeType.equals("Unknown", true) -> "$chargeType charging"
                plugged == BatteryManager.BATTERY_PLUGGED_USB -> "USB charging"
                else -> "Normal charging"
            }
        }
    }

    /** Static battery info for the Health page. */
    fun readHealth(): Map<String, String> {
        val out = HashMap<String, String>()
        val m = Root.execMap(
            "cd $BAT 2>/dev/null; for f in battery_cycle fg_asoc charge_full charge_full_design " +
                "batt_full_capacity fg_full_voltage batt_type; do echo \"\$f=\$(cat \$f 2>/dev/null)\"; done; " +
                "echo \"protect=\$(settings get global protect_battery 2>/dev/null)\""
        )
        if (m != null) out.putAll(m)
        val st = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        out["technology"] = st?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: ""
        val cyc = st?.getIntExtra("android.os.extra.CYCLE_COUNT", -1) ?: -1
        if (cyc >= 0) out["androidCycles"] = cyc.toString()
        val cr = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        if (cr > 0 && cr != Int.MAX_VALUE) out["chargeCounter"] = cr.toString()
        val lvl = st?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val sc = st?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        if (lvl >= 0 && sc > 0) out["pct"] = (lvl * 100 / sc).toString()
        out["androidHealth"] = when (st?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0) ?: 0) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            else -> "Unknown"
        }
        return out
    }

    /** All readable files in the battery sysfs folder, for diagnostics. */
    fun rawDump(): String {
        val lines = Root.exec(
            "cd $BAT 2>/dev/null && for f in *; do [ -f \"\$f\" ] && [ -r \"\$f\" ] && " +
                "echo \"\$f = \$(head -c 120 \"\$f\" 2>/dev/null | tr '\\n' ' ')\"; done"
        ) ?: return noRootDump()
        val sb = StringBuilder(lines.joinToString("\n"))
        // every power supply's current / voltage / status, to find the right node on unusual phones
        Root.exec(
            "for d in /sys/class/power_supply/*; do for f in type online status current_now current_avg current_max " +
                "input_current_now voltage_now; do [ -r \"\$d/\$f\" ] && echo \"\$d/\$f = \$(cat \"\$d/\$f\" 2>/dev/null)\"; done; done"
        )?.let { sb.append("\n\n--- all power supplies ---\n").append(it.joinToString("\n")) }
        // five quick samples one second apart: shows which nodes really move
        Root.exec(
            "for i in 1 2 3 4 5; do echo \"now=\$(cat $BAT/current_now 2>/dev/null) avg=\$(cat $BAT/current_avg 2>/dev/null)\"; sleep 1; done"
        )?.let { sb.append("\n\n--- 5 samples (current_now / current_avg) ---\n").append(it.joinToString("\n")) }
        val sm = try { read() } catch (_: Exception) { null }
        if (sm != null) sb.append("\n\n--- ChargeLog reads ---\n${"%.3f".format(sm.amp)} A · ${"%.2f".format(sm.volt)} V · ${"%.2f".format(sm.watt)} W · plugged=${sm.plugged} · unit setting=${prefs.currentUnit} · µA sources=$microAmps")
        return sb.toString()
    }

    /** Without root: what Android reports, and whatever battery files this app may read directly. */
    private fun noRootDump(): String {
        val sb = StringBuilder("(no root)\n--- Android battery values ---\n")
        for ((n, p) in listOf("CURRENT_NOW" to BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, "CURRENT_AVERAGE" to BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE,
                "CHARGE_COUNTER" to BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER, "CAPACITY" to BatteryManager.BATTERY_PROPERTY_CAPACITY)) {
            sb.append("$n = ${try { bm.getIntProperty(p) } catch (_: Exception) { "?" }}\n")
        }
        val st = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (st != null) for (k in listOf("plugged", "status", "voltage", "temperature", "level", "max_charging_current", "max_charging_voltage", "android.os.extra.CYCLE_COUNT"))
            sb.append("$k = ${st.extras?.get(k)}\n")
        sb.append("\n--- battery files readable without root ---\n")
        var any = false
        for (f in listOf("current_now", "current_avg", "voltage_now", "status", "charge_type", "batt_current_ua_now")) {
            val v = try { File("$BAT/$f").readText().trim() } catch (_: Exception) { null }
            if (v != null) { sb.append("$f = $v\n"); any = true }
        }
        if (!any) sb.append("(none – blocked by Android)\n")
        sb.append("\n--- 5 samples (Android CURRENT_NOW) ---\n")
        repeat(5) { sb.append("${bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)}\n"); Thread.sleep(1000) }
        val sm = try { read() } catch (_: Exception) { null }
        if (sm != null) sb.append("\n--- ChargeLog reads ---\n${"%.3f".format(sm.amp)} A · ${"%.2f".format(sm.volt)} V · ${"%.2f".format(sm.watt)} W · plugged=${sm.plugged} · unit setting=${prefs.currentUnit} · µA sources=$microAmps")
        return sb.toString()
    }

    companion object {
        const val BAT = "/sys/class/power_supply/battery"

        fun setProtectBattery(on: Boolean): Boolean =
            Root.exec("settings put global protect_battery ${if (on) 1 else 0}") != null
    }
}
