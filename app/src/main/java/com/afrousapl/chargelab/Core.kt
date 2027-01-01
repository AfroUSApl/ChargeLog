package com.afrousapl.chargelab

import android.content.Context
import android.content.SharedPreferences
import java.io.BufferedReader
import java.io.OutputStreamWriter

/** User settings. */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("chargelab", Context.MODE_PRIVATE)

    private fun b(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun setB(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    private fun i(k: String, d: Int) = sp.getInt(k, d)
    private fun setI(k: String, v: Int) = sp.edit().putInt(k, v).apply()

    var intervalMs: Int
        get() = i("interval", 1000)
        set(v) = setI("interval", v)
    var autoStart: Boolean
        get() = b("auto", true)
        set(v) = setB("auto", v)
    var invertCurrent: Boolean
        get() = b("invert", false)
        set(v) = setB("invert", v)
    var tempAlert: Boolean
        get() = b("tempAlert", true)
        set(v) = setB("tempAlert", v)
    var tempLimit: Int
        get() = i("tempLimit", 40)
        set(v) = setI("tempLimit", v)
    var targetAlert: Boolean
        get() = b("targetAlert", false)
        set(v) = setB("targetAlert", v)
    var targetPct: Int
        get() = i("targetPct", 80)
        set(v) = setI("targetPct", v)
    var fullAlert: Boolean
        get() = b("fullAlert", true)
        set(v) = setB("fullAlert", v)
    var keepScreenOn: Boolean
        get() = b("screenOn", false)
        set(v) = setB("screenOn", v)
    var smoothing: Boolean
        get() = b("smooth", true)
        set(v) = setB("smooth", v)
    /** 0 = auto, 1 = mA, 2 = µA */
    var currentUnit: Int
        get() = i("currentUnit", 0)
        set(v) = setI("currentUnit", v)
    /** 0 = auto (by model / kernel) */
    var designMah: Int
        get() = i("designMah", 0)
        set(v) = setI("designMah", v)
    /** 0 = follow system, 1 = dark (AMOLED), 2 = light */
    var themeMode: Int
        get() = i("themeMode", 1)
        set(v) = setI("themeMode", v)
    var dynamicColor: Boolean
        get() = b("dynamic", false)
        set(v) = setB("dynamic", v)
    var overlay: Boolean
        get() = b("overlay", false)
        set(v) = setB("overlay", v)
    var overlayOnlyCharging: Boolean
        get() = b("overlayCharging", true)
        set(v) = setB("overlayCharging", v)
    var overlayX: Int
        get() = i("overlayX", 40)
        set(v) = setI("overlayX", v)
    var overlayY: Int
        get() = i("overlayY", 200)
        set(v) = setI("overlayY", v)
    var rememberCharger: Boolean
        get() = b("rememberCharger", true)
        set(v) = setB("rememberCharger", v)
    var lastCharger: String
        get() = sp.getString("lastCharger", "") ?: ""
        set(v) = sp.edit().putString("lastCharger", v).apply()
    var chartPctMode: Boolean
        get() = b("chartPct", false)
        set(v) = setB("chartPct", v)
    /** Daily fuel-gauge health log (root): list of (timestamp, %). */
    fun asocLog(): List<Pair<Long, Double>> =
        (sp.getString("asocLog", "") ?: "").split(";").mapNotNull { e ->
            val p = e.split(":")
            val t = p.getOrNull(0)?.toLongOrNull()
            val v = p.getOrNull(1)?.toDoubleOrNull()
            if (t != null && v != null) Pair(t, v) else null
        }

    fun logAsoc(v: Double) {
        val now = System.currentTimeMillis()
        val list = asocLog().toMutableList()
        if (list.isNotEmpty() && list.last().first / 86_400_000L == now / 86_400_000L) list[list.size - 1] = Pair(now, v)
        else list.add(Pair(now, v))
        sp.edit().putString("asocLog", list.takeLast(365).joinToString(";") { "${it.first}:${it.second}" }).apply()
    }

    /** Overlay position as a fraction (0..1) of the free screen area, so it survives rotation. */
    var overlayFx: Float
        get() = sp.getFloat("overlayFx", -1f)
        set(v) = sp.edit().putFloat("overlayFx", v).apply()
    var overlayFy: Float
        get() = sp.getFloat("overlayFy", -1f)
        set(v) = sp.edit().putFloat("overlayFy", v).apply()
    var updateUrl: String
        get() = sp.getString("updateUrl", "") ?: ""
        set(v) = sp.edit().putString("updateUrl", v).apply()
    var updateAuto: Boolean
        get() = b("updateAuto", true)
        set(v) = setB("updateAuto", v)
    var updateAutoInstall: Boolean
        get() = b("updateAutoInstall", false)
        set(v) = setB("updateAutoInstall", v)
    var lastUpdateCheck: Long
        get() = sp.getLong("lastUpdateCheck", 0L)
        set(v) = sp.edit().putLong("lastUpdateCheck", v).apply()
    // ---- v2.2: charge control ----
    var limitOn: Boolean
        get() = b("limitOn", false)
        set(v) = setB("limitOn", v)
    var limitPct: Int
        get() = i("limitPct", 80)
        set(v) = setI("limitPct", v)
    /** resume charging when this many % below the limit */
    var limitGap: Int
        get() = i("limitGap", 5)
        set(v) = setI("limitGap", v)
    var nightOn: Boolean
        get() = b("nightOn", false)
        set(v) = setB("nightOn", v)
    var nightHold: Int
        get() = i("nightHold", 85)
        set(v) = setI("nightHold", v)
    var nightUseAlarm: Boolean
        get() = b("nightAlarm", true)
        set(v) = setB("nightAlarm", v)
    /** ready-by time in minutes after midnight */
    var nightReadyMin: Int
        get() = i("nightReady", 7 * 60)
        set(v) = setI("nightReady", v)
    /** start in fast mode only when the battery is below this % */
    /** only run the overnight plan after bedtime */
    var nightBedOn: Boolean
        get() = b("nightBedOn", true)
        set(v) = setB("nightBedOn", v)
    /** bedtime in minutes after midnight */
    var nightBedMin: Int
        get() = i("nightBed", 22 * 60)
        set(v) = setI("nightBed", v)
    var nightFastBelow: Int
        get() = i("nightFastBelow", 30)
        set(v) = setI("nightFastBelow", v)
    /** switch to slow mode from this % */
    var nightSlowFrom: Int
        get() = i("nightSlowFrom", 75)
        set(v) = setI("nightSlowFrom", v)
    var nightFinishSlow: Boolean
        get() = b("nightFinishSlow", true)
        set(v) = setB("nightFinishSlow", v)
    // ---- v2.2: alerts, report, cost ----
    var cableAlert: Boolean
        get() = b("cableAlert", true)
        set(v) = setB("cableAlert", v)
    var slowAlert: Boolean
        get() = b("slowAlert", true)
        set(v) = setB("slowAlert", v)
    var weeklyReport: Boolean
        get() = b("weekly", true)
        set(v) = setB("weekly", v)
    var lastReportWeek: Int
        get() = i("lastReportWeek", 0)
        set(v) = setI("lastReportWeek", v)
    var pricePerKwh: Float
        get() = sp.getFloat("price", 0.25f)
        set(v) = sp.edit().putFloat("price", v).apply()
    var chargerEff: Int
        get() = i("eff", 85)
        set(v) = setI("eff", v)
    var currency: String
        get() = sp.getString("currency", "£") ?: "£"
        set(v) = sp.edit().putString("currency", v).apply()
    var updateAvailCode: Int
        get() = i("updAvailCode", 0)
        set(v) = setI("updAvailCode", v)
    var updateAvailName: String
        get() = sp.getString("updAvailName", "") ?: ""
        set(v) = sp.edit().putString("updAvailName", v).apply()
    // ---- overlay look & behaviour ----
    /** bumped on every style change so the live overlay rebuilds itself */
    var ovStyleVersion: Int
        get() = i("ovVer", 0)
        set(v) = setI("ovVer", v)
    var ovShape: Int
        get() = i("ovShape", 1)
        set(v) = setI("ovShape", v)
    var ovSize: Int
        get() = i("ovSize", 1)
        set(v) = setI("ovSize", v)
    var ovOpacity: Int
        get() = i("ovOpacity", 85)
        set(v) = setI("ovOpacity", v)
    var ovOneLine: Boolean
        get() = b("ovOneLine", false)
        set(v) = setB("ovOneLine", v)
    /** 0 status colours, 1 white */
    var ovColorMode: Int
        get() = i("ovColor", 0)
        set(v) = setI("ovColor", v)
    var ovPct: Boolean
        get() = b("ovPct", true)
        set(v) = setB("ovPct", v)
    var ovTemp: Boolean
        get() = b("ovTemp", true)
        set(v) = setB("ovTemp", v)
    var ovAmps: Boolean
        get() = b("ovAmps", false)
        set(v) = setB("ovAmps", v)
    var ovVolts: Boolean
        get() = b("ovVolts", false)
        set(v) = setB("ovVolts", v)
    var ovTime: Boolean
        get() = b("ovTime", false)
        set(v) = setB("ovTime", v)
    var ovCpu: Boolean
        get() = b("ovCpu", false)
        set(v) = setB("ovCpu", v)
    var ovPhase: Boolean
        get() = b("ovPhase", true)
        set(v) = setB("ovPhase", v)
    var ovBadge: Boolean
        get() = b("ovBadge", true)
        set(v) = setB("ovBadge", v)
    var ovHideLandscape: Boolean
        get() = b("ovHideLand", false)
        set(v) = setB("ovHideLand", v)
    var ovHideFull: Boolean
        get() = b("ovHideFull", false)
        set(v) = setB("ovHideFull", v)
    var ovLock: Boolean
        get() = b("ovLock", false)
        set(v) = setB("ovLock", v)
    var ovTapOpen: Boolean
        get() = b("ovTapOpen", true)
        set(v) = setB("ovTapOpen", v)
    // ---- status bar text ----
    var sbOn: Boolean
        get() = b("sbOn", false)
        set(v) = setB("sbOn", v)
    /** 0 left after clock, 1 right of cutout, 2 left of cutout, 3 right before icons */
    var sbPosition: Int
        get() = i("sbPos", 0)
        set(v) = setI("sbPos", v)
    /** fine-tune in dp (negative = left) */
    var sbOffset: Int
        get() = i("sbOffset", 0)
        set(v) = setI("sbOffset", v)
    /** width reserved for the right-hand system icons, dp */
    var sbRightIcons: Int
        get() = i("sbRightIcons", 96)
        set(v) = setI("sbRightIcons", v)
    var sbFontSize: Int
        get() = i("sbFont", 12)
        set(v) = setI("sbFont", v)
    var sbBold: Boolean
        get() = b("sbBold", true)
        set(v) = setB("sbBold", v)
    var sbShadow: Boolean
        get() = b("sbShadow", false)
        set(v) = setB("sbShadow", v)
    var sbColour: Int
        get() = i("sbColour", 1)
        set(v) = setI("sbColour", v)
    var sbCompact: Boolean
        get() = b("sbCompact", false)
        set(v) = setB("sbCompact", v)
    var sbWatts: Boolean
        get() = b("sbWatts", true)
        set(v) = setB("sbWatts", v)
    var sbPct: Boolean
        get() = b("sbPct", false)
        set(v) = setB("sbPct", v)
    var sbTemp: Boolean
        get() = b("sbTemp", false)
        set(v) = setB("sbTemp", v)
    var sbAmps: Boolean
        get() = b("sbAmps", false)
        set(v) = setB("sbAmps", v)
    var sbVolts: Boolean
        get() = b("sbVolts", false)
        set(v) = setB("sbVolts", v)
    var sbTime: Boolean
        get() = b("sbTime", false)
        set(v) = setB("sbTime", v)
    var sbCpu: Boolean
        get() = b("sbCpu", false)
        set(v) = setB("sbCpu", v)
    // tiny icons in front of each status-bar value
    /** 0 = colour emoji, 1 = black & white (takes the text colour) */
    var sbIcoStyle: Int
        get() = i("sbIcoStyle", 1)
        set(v) = setI("sbIcoStyle", v)
    // ---- home-screen widget look ----
    /** app version code of the last monitor start (tells an update from a kill) */
    var lastRunCode: Int
        get() = i("lastRunCode", 0)
        set(v) = setI("lastRunCode", v)
    /** last "still running" time of the monitor; 0 = it stopped normally */
    var heartbeat: Long
        get() = sp.getLong("heartbeat", 0L)
        set(v) { sp.edit().putLong("heartbeat", v).apply() }
    /** random id for anonymous reports, so reports from one phone can be grouped (not linked to a person) */
    /** When the battery was replaced (start of that day, ms) – charges before it don't count for health. 0 = never. */
    var battReplaced: Long
        get() = sp.getLong("battReplaced", 0L)
        set(v) = sp.edit().putLong("battReplaced", v).apply()

    var lastReportId: String
        get() = sp.getString("lastReportId", "") ?: ""
        set(v) = sp.edit().putString("lastReportId", v).apply()

    val reportId: String
        get() = sp.getString("reportId", null) ?: java.util.UUID.randomUUID().toString().take(8).also { sp.edit().putString("reportId", it).apply() }
    /** keep the diagnostic log (Settings → System → Logs) */
    /** Settings mode: -1 = not chosen yet, 0 = Simple, 1 = Advanced. */
    var uiMode: Int
        get() = i("uiMode", -1)
        set(v) = setI("uiMode", v)

    var logOn: Boolean
        get() = b("logOn", true)
        set(v) = setB("logOn", v)
    /** swipe left / right between the bottom tabs */
    var swipeTabs: Boolean
        get() = b("swipeTabs", true)
        set(v) = setB("swipeTabs", v)
    var wgStyle: Int
        get() = i("wgStyle", 0)
        set(v) = setI("wgStyle", v)
    var wgBg: Int
        get() = i("wgBg", 0)
        set(v) = setI("wgBg", v)
    var wgColour: Int
        get() = i("wgColour", 0)
        set(v) = setI("wgColour", v)
    var wgAlpha: Int
        get() = i("wgAlpha", 90)
        set(v) = setI("wgAlpha", v)
    var wgShape: Int
        get() = i("wgShape", 0)
        set(v) = setI("wgShape", v)
    var wgWatts: Boolean
        get() = b("wgWatts", true)
        set(v) = setB("wgWatts", v)
    var wgPct: Boolean
        get() = b("wgPct", true)
        set(v) = setB("wgPct", v)
    var wgTemp: Boolean
        get() = b("wgTemp", true)
        set(v) = setB("wgTemp", v)
    var wgCpu: Boolean
        get() = b("wgCpu", false)
        set(v) = setB("wgCpu", v)
    var wgAmps: Boolean
        get() = b("wgAmps", false)
        set(v) = setB("wgAmps", v)
    var wgVolts: Boolean
        get() = b("wgVolts", false)
        set(v) = setB("wgVolts", v)
    var wgHead: Boolean
        get() = b("wgHead", false)
        set(v) = setB("wgHead", v)
    var wgStatus: Boolean
        get() = b("wgStatus", true)
        set(v) = setB("wgStatus", v)
    var sbIcoWatts: Boolean
        get() = b("sbIcoWatts", false)
        set(v) = setB("sbIcoWatts", v)
    var sbIcoPct: Boolean
        get() = b("sbIcoPct", true)
        set(v) = setB("sbIcoPct", v)
    var sbIcoTemp: Boolean
        get() = b("sbIcoTemp", true)
        set(v) = setB("sbIcoTemp", v)
    var sbIcoCpu: Boolean
        get() = b("sbIcoCpu", true)
        set(v) = setB("sbIcoCpu", v)
    var sbIcoTime: Boolean
        get() = b("sbIcoTime", false)
        set(v) = setB("sbIcoTime", v)
    var sbIcoHead: Boolean
        get() = b("sbIcoHead", true)
        set(v) = setB("sbIcoHead", v)
    var sbOnlyCharging: Boolean
        get() = b("sbOnlyCharging", false)
        set(v) = setB("sbOnlyCharging", v)
    var sbHideFullscreen: Boolean
        get() = b("sbHideFs", true)
        set(v) = setB("sbHideFs", v)
    var sbHideLandscape: Boolean
        get() = b("sbHideLand", false)
        set(v) = setB("sbHideLand", v)
    // ---- AirPods ----
    var apOn: Boolean
        get() = b("apOn", false)
        set(v) = setB("apOn", v)
    /** AirPods / Beats via the direct connection (recommended) */
    var apDirect: Boolean
        get() = b("apDirect2", false)
        set(v) = setB("apDirect2", v)
    /** AirPods / Beats via Bluetooth broadcast scanning (advanced, needs Location) */
    var apApple: Boolean
        get() = b("apScan2", true)
        set(v) = setB("apScan2", v)
    var apOther: Boolean
        get() = b("apOther", true)
        set(v) = setB("apOther", v)
    /** 0 = auto (match the connected AirPods), else a fixed model id */
    var apModel: Int
        get() = i("apModel", 0)
        set(v) = setI("apModel", v)
    var apStatusBar: Boolean
        get() = b("apSb", false)
        set(v) = setB("apSb", v)
    var apOverlay: Boolean
        get() = b("apOv", false)
        set(v) = setB("apOv", v)
    var apNotif: Boolean
        get() = b("apNotif", true)
        set(v) = setB("apNotif", v)
    /** Read AirPods only while they're connected to this phone (ignores other people's nearby). */
    /** Live graph time range: 0 = this charge / since unplugging, else hours (1, 6, 12, 24). */
    var chartRange: Int
        get() = i("chartRange", 0)
        set(v) = setI("chartRange", v)

    var apOnlyConnected: Boolean
        get() = b("apOnlyConnected", true)
        set(v) = setB("apOnlyConnected", v)

    var apLowest: Boolean
        get() = b("apLowest", false)
        set(v) = setB("apLowest", v)
    var apCase: Boolean
        get() = b("apCase", false)
        set(v) = setB("apCase", v)
    var apAlert: Boolean
        get() = b("apAlert", true)
        set(v) = setB("apAlert", v)
    var apAlertPct: Int
        get() = i("apAlertPct", 20)
        set(v) = setI("apAlertPct", v)
    /** use the accessibility service to avoid the clock / icons */
    var sbSmart: Boolean
        get() = b("sbSmart", false)
        set(v) = setB("sbSmart", v)
    /** 0 none, 1 colour pill, 2 dark pill, 3 light pill */
    var sbBg: Int
        get() = i("sbBg", 0)
        set(v) = setI("sbBg", v)
    var sbPreviewLight: Boolean
        get() = b("sbPreviewLight", false)
        set(v) = setB("sbPreviewLight", v)
    /** camera cutout: 0 auto-detect, 1 centre punch-hole, 2 no camera */
    var sbCamera: Int
        get() = i("sbCamera", 0)
        set(v) = setI("sbCamera", v)
    /** show watts as the notification's status-bar icon */
    var sbIcon: Boolean
        get() = b("sbIcon", false)
        set(v) = setB("sbIcon", v)
    /** usage stats: 0 = not asked yet, 1 = yes, 2 = no */
    var statsChoice: Int
        get() = i("statsChoice", 0)
        set(v) = setI("statsChoice", v)
    /** last version a stats ping was sent for */
    var statsSentCode: Int
        get() = i("statsSentCode", 0)
        set(v) = setI("statsSentCode", v)
    /** last version whose "What's new" was shown */
    var lastSeenCode: Int
        get() = i("lastSeenCode", 0)
        set(v) = setI("lastSeenCode", v)
    var chartSeries: String
        get() = sp.getString("series", "W,C") ?: "W,C"
        set(v) = sp.edit().putString("series", v).apply()
}

/**
 * One persistent `su` shell. Every call writes a command and reads the output up to a
 * unique end marker, so we don't spawn a new process for every reading.
 */
object Root {
    private var proc: Process? = null
    private var writer: OutputStreamWriter? = null
    private var reader: BufferedReader? = null

    /** null = not tried yet, true = granted, false = no root / denied */
    @Volatile
    var available: Boolean? = null
        private set

    @Synchronized
    fun exec(cmd: String): List<String>? {
        if (available == false) return null
        try {
            if (proc == null) {
                val p = ProcessBuilder("su").redirectErrorStream(true).start()
                proc = p
                writer = OutputStreamWriter(p.outputStream)
                reader = p.inputStream.bufferedReader()
            }
            val marker = "__CL_END_" + System.nanoTime() + "__"
            val w = writer!!
            w.write(cmd)
            w.write("\necho $marker\n")
            w.flush()
            val out = ArrayList<String>()
            val r = reader!!
            while (true) {
                val line = r.readLine()
                if (line == null) {
                    close()
                    available = false
                    return null
                }
                if (line == marker) break
                if (line.endsWith(marker)) {
                    out.add(line.substring(0, line.length - marker.length))
                    break
                }
                out.add(line)
            }
            available = true
            return out
        } catch (e: Exception) {
            close()
            available = false
            return null
        }
    }

    /** Parse "key=value" lines into a map (first '=' splits). */
    fun execMap(cmd: String): Map<String, String>? {
        val lines = exec(cmd) ?: return null
        val m = HashMap<String, String>()
        for (l in lines) {
            val idx = l.indexOf('=')
            if (idx > 0) m[l.substring(0, idx).trim()] = l.substring(idx + 1).trim()
        }
        return m
    }

    @Synchronized
    fun reset() {
        close()
        available = null
    }

    private fun close() {
        try {
            writer?.close()
        } catch (_: Exception) {
        }
        try {
            proc?.destroy()
        } catch (_: Exception) {
        }
        proc = null
        writer = null
        reader = null
    }
}

/** One live reading. NaN = not available. */
data class Sample(
    val t: Long,
    val pct: Int,
    val volt: Double,
    val amp: Double,
    val watt: Double,
    val battTemp: Double,
    val chgTemp: Double,
    val cpuTemp: Double,
    val inputAmp: Double,
    val step: Int,
    val ttfSec: Long,
    val plugged: Int,
    val charging: Boolean,
    val full: Boolean,
    val charger: String,
    val viaRoot: Boolean,
    val chargerMaxW: Double = Double.NaN,
    val cycles: Int = -1,
    val counterMah: Double = Double.NaN,
)

/** Main-thread shared state between the service and the UI. */
object Monitor {
    var running = false
    var last: Sample? = null
    var session: Session? = null
    var smoothW = Double.NaN
    @Volatile var airpodsState: String = ""
    /** Summary of the last unplugged period, shown after plugging in. */
    var lastDrain: String = ""
    private val listeners = LinkedHashSet<() -> Unit>()

    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    fun changed() {
        for (l in listeners.toList()) {
            try {
                l()
            } catch (_: Exception) {
            }
        }
    }
}

fun fmt(d: Double, dec: Int = 2): String =
    if (d.isNaN() || d.isInfinite()) "—" else String.format(java.util.Locale.US, "%.${dec}f", d)

fun fmtDur(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(java.util.Locale.US, "%02d:%02d", m, sec)
}

fun fmtMin(sec: Long): String {
    if (sec <= 0) return "—"
    val m = (sec + 59) / 60
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

/** Thousands separator with a thin space, e.g. 1 812 */
fun fmtInt(v: Double): String {
    if (v.isNaN()) return "—"
    return String.format(java.util.Locale.US, "%,d", Math.round(v)).replace(',', ' ')
}

/** Known design capacities for auto mode. */
fun modelDesignMah(): Int {
    val m = android.os.Build.MODEL.uppercase()
    return when {
        m.startsWith("SM-X110") || m.startsWith("SM-X115") || m.startsWith("SM-X117") -> 5100 // Tab A9
        m.startsWith("SM-X210") || m.startsWith("SM-X215") || m.startsWith("SM-X216") -> 7040 // Tab A9+
        m.startsWith("SM-N986") || m.startsWith("SM-N985") -> 4500 // Note 20 Ultra
        m.startsWith("SM-N981") || m.startsWith("SM-N980") -> 4300 // Note 20
        m.startsWith("SM-G900") -> 2800 // Galaxy S5
        else -> systemDesignMah
    }
}

/** Design capacity the phone's own power profile reports (also works on LineageOS); 0 if unknown. */
@Volatile var systemDesignMah = 0

fun readSystemDesignMah(ctx: android.content.Context) {
    if (systemDesignMah > 0) return
    systemDesignMah = try {
        AapClient.exempt()   // PowerProfile is a hidden Android class
        val c = Class.forName("com.android.internal.os.PowerProfile")
        val pp = c.getConstructor(android.content.Context::class.java).newInstance(ctx.applicationContext)
        (c.getMethod("getBatteryCapacity").invoke(pp) as Double).toInt().takeIf { it in 500..30_000 } ?: 0
    } catch (_: Throwable) { 0 }
}

val IS_TABLET_MODEL: Boolean
    get() = android.os.Build.MODEL.uppercase().let { it.startsWith("SM-X") || it.startsWith("SM-T") || it.startsWith("SM-P") }
