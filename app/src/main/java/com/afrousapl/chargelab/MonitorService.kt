package com.afrousapl.chargelab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/**
 * Foreground service: samples the battery, keeps the current session, saves it to history
 * on unplug, posts the live notification and fires alerts. While unplugged it idles with a
 * slow refresh so it can auto-start a session the moment a charger is connected.
 */
class MonitorService : Service() {

    companion object {
        const val ACTION_STOP = "com.afrousapl.chargelab.STOP"
        private const val CH_LIVE = "live"
        private const val CH_IDLE = "idle"
        private const val CH_ALERT = "alerts"
        private const val ID_FG = 1
        /** the on-battery notification uses its own ID, so switching never needs a foreground restart */
        private const val ID_FG_IDLE = 3

        fun start(ctx: Context, from: String = "app") {
            try {
                ctx.startForegroundService(Intent(ctx, MonitorService::class.java).putExtra("from", from))
            } catch (e: Exception) {
                AppLog.init(ctx)
                AppLog.e("Service", "Android refused to start the monitor (from $from)", e)
            }
        }

        fun stop(ctx: Context, from: String = "app") {
            try {
                ctx.startService(Intent(ctx, MonitorService::class.java).setAction(ACTION_STOP).putExtra("from", from))
            } catch (_: Exception) {
            }
        }
    }

    private lateinit var prefs: Prefs
    private lateinit var reader: BatteryReader
    private lateinit var nm: NotificationManager
    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var bg: Handler? = null
    private var lastNotify = 0L
    private var lastPlugged = -1
    private var overlay: Overlay? = null
    private var statusText: StatusText? = null
    private var airpods: AirPodsScanner? = null
    private var apAlerted = false
    private var pm: PowerManager? = null

    private val tick = object : Runnable {
        override fun run() {
            val s = try {
                reader.read()
            } catch (e: Exception) {
                AppLog.change("Reader", "readerr", "reading failed: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
            if (s != null) {
                try { ChargeControl.evaluate(this@MonitorService, s, prefs) } catch (e: Exception) { AppLog.e("Control", "evaluate failed", e) }
                main.post {
                    try { handle(s) } catch (e: Exception) { AppLog.e("Service", "update failed", e) }
                }
            }
            val delay = if (s != null && s.plugged > 0) prefs.intervalMs.toLong() else 10_000L
            bg?.postDelayed(this, delay)
        }
    }

    private var lastDisconnect = 0L
    private val quickReconnects = ArrayList<Long>()
    private var lastCableAlert = 0L
    private var unpluggedSince = 0L
    private var lastSlowCheck = 0L
    private var lastHourly = 0L

    private fun learnFromHistory() {
        bg?.post {
            try {
                val h = History.list(this)
                ChargeControl.learn(h, prefs.nightHold)
                Insights.learn(h)
                // capacity for overnight time estimates: measured from charges, else design
                val design = (if (prefs.designMah > 0) prefs.designMah else modelDesignMah().takeIf { it > 0 } ?: 4500).toDouble()
                val r = Capacity.measure(h, design, prefs.battReplaced)
                ChargeControl.capacityMeasured = r.gained >= 30 && !r.mah.isNaN()
                ChargeControl.capacityMah = if (ChargeControl.capacityMeasured) r.mah else design
            } catch (_: Exception) {
            }
        }
    }

    /** Auto status-bar colour (root): check every 2 s whether the bar is light or dark. */
    private val barProbe = object : Runnable {
        override fun run() {
            if (prefs.sbOn && prefs.sbColour == 5 && prefs.sbBg == 0 && Root.available == true) {
                val r = try { StatusStyle.probe() } catch (_: Exception) { null }
                if (r != StatusStyle.lightBar) {
                    StatusStyle.lightBar = r
                    main.post { statusText?.update(Monitor.last, Monitor.smoothW) }
                }
            }
            bg?.postDelayed(this, 2000)
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            val now = System.currentTimeMillis()
            AppLog.i("Power", if (i?.action == Intent.ACTION_POWER_CONNECTED) "plugged in" else "unplugged")
            if (i?.action == Intent.ACTION_POWER_DISCONNECTED) lastDisconnect = now
            if (i?.action == Intent.ACTION_POWER_CONNECTED && now - lastDisconnect < 15_000) {
                quickReconnects.add(now)
                quickReconnects.removeAll { now - it > 10 * 60_000 }
                if (prefs.cableAlert && quickReconnects.size >= 3 && now - lastCableAlert > 30 * 60_000) {
                    lastCableAlert = now
                    alert(5, "Charging connection keeps dropping",
                        "The charger disconnected ${quickReconnects.size}× in 10 minutes. The cable or the phone's port may be worn or dirty.")
                }
            }
            bg?.removeCallbacks(tick)
            bg?.postDelayed(tick, 300)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        reader = BatteryReader(this, prefs)
        nm = getSystemService(NotificationManager::class.java)
        createChannels()
        pm = getSystemService(PowerManager::class.java)
        AppLog.init(this)
        val unrestricted = try { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) } catch (_: Exception) { false }
        AppLog.i("Service", "start · ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} · v${Updater.currentName(this)} · battery: ${if (unrestricted) "unrestricted" else "optimised (Android may stop the app)"}")
        // did the previous run end without saying goodbye? (killed by Android, or the app was updated)
        val hb = prefs.heartbeat
        val code = Updater.currentCode(this).toInt()
        val prevCode = prefs.lastRunCode
        prefs.lastRunCode = code
        if (prevCode in 1 until code) AppLog.i("Service", "app updated (code $prevCode → $code)")
        else if (hb > 0) AppLog.w("Service", "previous run ended unexpectedly – last sign of life ${java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.UK).format(java.util.Date(hb))} (killed by Android)")
        prefs.heartbeat = System.currentTimeMillis()
        if (prefs.apOn && prefs.apApple && !AirPods.hasBackgroundLocation(this))
            AppLog.w("Headphones", "Location isn't 'Allow all the time' – Android delivers AirPods readings only while ChargeLog is open")
        overlay = Overlay(this, prefs)
        statusText = StatusText(this, prefs)
        airpods = AirPodsScanner(this)
        var apSig = ""
        AirPods.onUpdate = {
            val sig = "${AirPods.left}/${AirPods.right}/${AirPods.case}/${AirPods.chargingL}${AirPods.chargingR}${AirPods.chargingCase}"
            if (sig != apSig) {
                apSig = sig
                main.post { statusText?.update(Monitor.last, Monitor.smoothW); Monitor.changed() }
            }
        }
        // 0x40000000 = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE (Android 14+)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) startForeground(ID_FG_IDLE, buildIdle(null), 0x40000000)
            else startForeground(ID_FG_IDLE, buildIdle(null))
            fgId = ID_FG_IDLE
        } catch (e: Exception) {
            AppLog.e("Service", "Android refused to run in the foreground", e)
        }
        Monitor.running = true
        firstCommand = true
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(powerReceiver, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(powerReceiver, f)
        restoreOngoing()
        val t = HandlerThread("ChargeLogSampler")
        t.start()
        thread = t
        bg = Handler(t.looper)
        bg?.post(tick)
        bg?.postDelayed(barProbe, 1500)
        // after the first reading (root known): make sure charging isn't left paused, learn from history
        bg?.post { if (prefs.limitOn || prefs.nightOn) ChargeControl.release() }
        learnFromHistory()
        Monitor.changed()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val fresh = firstCommand
        firstCommand = false
        if (intent == null) AppLog.i("Service", "restarted by Android")
        else if (fresh && intent.action != ACTION_STOP) AppLog.i("Service", "started from ${intent.getStringExtra("from") ?: "unknown"}")
        if (intent?.action == ACTION_STOP) {
            val from = intent.getStringExtra("from") ?: "app"
            // A Stop that arrives when the monitor wasn't even running (it had been killed) comes from a
            // leftover notification button or a watch – stopping now would leave it off for hours, so ignore it.
            if (fresh && from == "notification Stop button") {
                AppLog.w("Service", "ignored a Stop from an old notification (the monitor had been killed) – still monitoring")
                return START_STICKY
            }
            AppLog.i("Service", "stop requested from $from")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        AppLog.i("Service", "stop")
        Timeline.save(this)
        prefs.heartbeat = 0L
        try {
            unregisterReceiver(powerReceiver)
        } catch (_: Exception) {
        }
        bg?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        finishSession()
        Thread { try { ChargeControl.release() } catch (_: Exception) {} }.start()
        overlay?.hide()
        statusText?.hide()
        airpods?.stop()
        AapClient.stop()
        Headsets.stop(this)
        StatusText.status = "Monitor service not running"
        Overlay.status = "Monitor service not running"
        Drain.save(this)
        Monitor.running = false
        Monitor.smoothW = Double.NaN
        Monitor.changed()
        ChargeWidget.push(this, Monitor.last, Double.NaN, true)
        ChargeTile.request(this, true)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Rotation / fold / resolution change: keep the overlay bubble on screen. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        main.postDelayed({ overlay?.reposition(); statusText?.reposition() }, 150)
        main.postDelayed({ overlay?.reposition(); statusText?.reposition() }, 800)
    }

    // ---- main-thread logic ----

    private fun handle(s: Sample) {
        if (!Monitor.running) return
        Monitor.last = s
        Monitor.smoothW = if (!prefs.smoothing || Monitor.smoothW.isNaN() || s.watt.isNaN()) s.watt
        else Monitor.smoothW * 0.6 + s.watt * 0.4

        if (s.plugged > 0) unpluggedSince = 0L
        if (s.plugged > 0) {
            var ses = Monitor.session
            if (ses == null) {
                ses = Session(s.t, s.pct)
                if (prefs.rememberCharger) ses.name = prefs.lastCharger
                Monitor.session = ses
                if (Drain.active) {
                    Drain.save(this)
                    Monitor.lastDrain = Drain.summary()
                }
                Drain.clearSaved(this)
            }
            ses.add(s)
            if (s.t - lastOngoingSave >= 60_000) { lastOngoingSave = s.t; saveOngoing(ses) }
            checkAlerts(s, ses)
            checkSlower(s, ses)
        } else if (Monitor.session != null) {
            // 30 s grace: a short cable wobble continues the same charge instead of splitting it
            if (unpluggedSince == 0L) unpluggedSince = s.t
            if (s.t - unpluggedSince >= 30_000) {
                finishSession()
                unpluggedSince = 0L
            }
        } else {
            Drain.add(this, s, pm?.isInteractive ?: true)
        }
        Timeline.add(this, s)
        hourly(s.t)
        airpods?.update(prefs.apOn && prefs.apApple)
        if (prefs.apOn) {
            if (Headsets.refresh(this) && prefs.apOther) {
                statusText?.update(Monitor.last, Monitor.smoothW)
                Monitor.changed()
            }
        } else if (Headsets.devices.isNotEmpty()) Headsets.stop(this)
        AirPods.updateAllowed(prefs.apModel, Headsets.connectedNames)
        AirPods.onlyConnected = prefs.apOnlyConnected
        AapClient.update(prefs.apOn && prefs.apDirect, Headsets.appleDevice())
        Monitor.airpodsState = airpods?.state ?: ""
        if (prefs.apOn) {
            val lvl = if (AirPods.lastSeen > 0) "L ${AirPods.left} · R ${AirPods.right} · case ${AirPods.case}"
                else "no reading yet (" + (if (AirPodsScanner.seen == 0) "no Apple signals" else "Apple signals arriving") +
                    (if (AirPods.lastIgnored.isNotEmpty()) ", ignored: ${AirPods.lastIgnored.substringBefore(" (")}" else "") + ")"
            val scan = if (prefs.apApple) Monitor.airpodsState else "off"
            AppLog.change("Headphones", "hp", "AirPods: $lvl · scan: $scan · connected: ${Headsets.connectedNames.joinToString().ifEmpty { "none" }}")
        }
        checkAirPods()
        overlay?.update(s, Monitor.smoothW)
        statusText?.update(s, Monitor.smoothW)
        try { ChargeWidget.push(this, s, Monitor.smoothW, s.plugged != lastPlugged) } catch (e: Exception) { AppLog.e("Widget", "update failed", e) }
        try { ChargeTile.request(this, s.plugged != lastPlugged) } catch (e: Exception) { AppLog.e("Tile", "update failed", e) }

        val now = System.currentTimeMillis()
        if (now - lastNotify >= 2000 || s.plugged != lastPlugged) {
            lastNotify = now
            val switched = s.plugged != lastPlugged
            val first = lastPlugged == -1
            lastPlugged = s.plugged
            postMain(s, switched, first)
        }
        Monitor.changed()
        Updater.backgroundCheck(this, prefs)
    }

    private var lastOngoingSave = 0L
    /** true until the first command after onCreate (tells a stale Stop from a real one) */
    private var firstCommand = false
    private fun ongoingFile() = java.io.File(filesDir, "ongoing.json")

    /** The charge in progress is saved every minute, so an app update or restart doesn't lose it. */
    private fun saveOngoing(ses: Session) {
        val json = try { ses.toJson().toString() } catch (_: Exception) { return }
        bg?.post { try { ongoingFile().writeText(json) } catch (_: Exception) {} }
    }

    /** After a restart: continue a charge that was interrupted a few minutes ago, or file it in History. */
    private fun restoreOngoing() {
        val f = ongoingFile()
        if (!f.exists() || Monitor.session != null) return
        try {
            val ses = Session.fromJson(org.json.JSONObject(f.readText()))
            val age = System.currentTimeMillis() - ses.end
            if (age in 0..10 * 60_000L) {
                ses.fullAlerted = ses.endPct >= 100
                ses.targetAlerted = ses.endPct >= prefs.targetPct
                Monitor.session = ses
                AppLog.i("Session", "continued after restart · ${ses.startPct}% → ${ses.endPct}% · ${fmtDur(ses.durationMs)} so far")
            } else {
                if (ses.durationMs >= 60_000 && ses.pts.size >= 5) History.save(this, ses)
                AppLog.i("Session", "saved after restart · ${ses.startPct}% → ${ses.endPct}% · ${fmtDur(ses.durationMs)}")
                f.delete()
            }
        } catch (e: Exception) {
            AppLog.e("Session", "couldn't restore the interrupted charge", e)
            f.delete()
        }
    }

    private fun finishSession() {
        val ses = Monitor.session ?: return
        Monitor.session = null
        try { ongoingFile().delete() } catch (_: Exception) {}
        AppLog.i("Session", "ended · ${ses.startPct}% → ${Monitor.last?.pct ?: -1}% · ${fmtDur(ses.durationMs)} · ${ses.pts.size} points")
        if (ses.durationMs >= 60_000 && ses.pts.size >= 5) {
            History.save(this, ses)
            learnFromHistory()
        }
    }

    /** Alert once per charge when a named charger is clearly slower than its own history. */
    private fun checkSlower(s: Sample, ses: Session) {
        if (!prefs.slowAlert || ses.slowAlerted || ses.name.isBlank() || SlowMode.active) return
        if (s.t - lastSlowCheck < 60_000) return
        lastSlowCheck = s.t
        if (ses.durationMs < 4 * 60_000 || s.pct >= 80 || (!s.battTemp.isNaN() && s.battTemp >= 40) || ChargeControl.paused) return
        val typ = Insights.typicalW(ses.name, s.pct)
        if (typ.isNaN()) return
        val recent = ses.pts.filter { s.t - it.t <= 180_000 && !it.w.isNaN() }
        if (recent.size < 20) return
        val avg = recent.map { it.w.toDouble() }.average()
        if (avg < typ * 0.65) {
            ses.slowAlerted = true
            alert(6, "${ses.name} is charging slowly",
                "${fmt(avg, 1)} W now vs ${fmt(typ, 1)} W usual at this level. Try another cable, clean the port, or check the charger.")
        }
    }

    /** One alert when an AirPod drops to the chosen level; re-armed once it's charged again. */
    private fun checkAirPods() {
        if (!prefs.apOn || !prefs.apAlert) return
        var low = Int.MAX_VALUE
        var title = ""
        var text = ""
        if (AirPods.fresh) {
            val levels = listOf(AirPods.left to AirPods.chargingL, AirPods.right to AirPods.chargingR)
                .filter { it.first >= 0 && !it.second }.map { it.first }
            levels.minOrNull()?.let {
                low = it
                title = "${AirPods.model} battery low"
                text = "Left ${AirPods.pct(AirPods.left)} · Right ${AirPods.pct(AirPods.right)}" +
                    (if (AirPods.case >= 0) " · Case ${AirPods.pct(AirPods.case)}" else "")
            }
        }
        Headsets.others().minByOrNull { it.level }?.let {
            if (it.level < low) { low = it.level; title = "${it.name} battery low"; text = "${it.level}% left" }
        }
        if (low == Int.MAX_VALUE) return
        if (!apAlerted && low <= prefs.apAlertPct) {
            apAlerted = true
            alert(8, title, text)
        } else if (apAlerted && low > prefs.apAlertPct + 10) apAlerted = false
    }

    /** Hourly jobs: weekly report on Sunday evening. */
    private fun hourly(now: Long) {
        if (now - prefs.heartbeat > 5 * 60_000L) prefs.heartbeat = now   // "still alive" mark, for the log after a kill
        if (now - lastHourly < 3_600_000L) return
        lastHourly = now
        val c = java.util.Calendar.getInstance()
        if (prefs.weeklyReport && c.get(java.util.Calendar.DAY_OF_WEEK) == java.util.Calendar.SUNDAY &&
            c.get(java.util.Calendar.HOUR_OF_DAY) >= 19
        ) {
            val wk = Report.weekId(now)
            if (prefs.lastReportWeek != wk) {
                prefs.lastReportWeek = wk
                Thread {
                    val text = Report.build(History.list(this), prefs)
                    main.post { alert(7, "ChargeLog weekly report", text) }
                }.start()
            }
        }
    }

    private fun checkAlerts(s: Sample, ses: Session) {
        if (prefs.tempAlert && !s.battTemp.isNaN()) {
            if (!ses.tempAlerted && s.battTemp >= prefs.tempLimit) {
                ses.tempAlerted = true
                alert(2, "Battery is hot: ${fmt(s.battTemp, 1)} °C", "Consider unplugging or removing the case.")
            } else if (ses.tempAlerted && s.battTemp < prefs.tempLimit - 2) {
                ses.tempAlerted = false
            }
        }
        if (prefs.targetAlert && !ses.targetAlerted && ses.startPct < prefs.targetPct && s.pct >= prefs.targetPct) {
            ses.targetAlerted = true
            alert(3, "Reached ${s.pct}%", "Your ${prefs.targetPct}% target is reached – you can unplug.")
        }
        if (prefs.fullAlert && !ses.fullAlerted && (s.full || s.pct >= 100)) {
            ses.fullAlerted = true
            alert(4, "Battery full", "Charged ${ses.startPct}% → 100% in ${fmtDur(ses.durationMs)}.")
        }
    }

    // ---- notifications ----

    private fun createChannels() {
        nm.createNotificationChannel(
            NotificationChannel(CH_LIVE, "Live charging", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_IDLE, "Waiting for charger", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, "Charging alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
        )
    }

    private fun openIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun stopAction(): Notification.Action {
        val pi = PendingIntent.getService(
            this, 1, Intent(this, MonitorService::class.java).setAction(ACTION_STOP).putExtra("from", "notification Stop button"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_bolt), "Stop", pi).build()
    }

    /** ID of the notification currently tied to the foreground service */
    private var fgId = ID_FG_IDLE

    private fun channelBlocked(id: String): Boolean = try {
        !nm.areNotificationsEnabled() || (nm.getNotificationChannel(id)?.importance == NotificationManager.IMPORTANCE_NONE)
    } catch (_: Exception) { false }

    /**
     * Updates the ongoing notification. It changes channel when the charger is (un)plugged
     * ("Live charging" ↔ "Waiting for charger"). If the new channel is switched off, Android ignores
     * the update and the old notification stays frozen – so then the old one is removed by restarting
     * the foreground notification instead.
     */
    private fun postMain(s: Sample, switched: Boolean, first: Boolean = false) {
        val live = s.plugged > 0
        val ch = if (live) CH_LIVE else CH_IDLE
        val n = if (live) buildLive(s) else buildIdle(s)
        if (switched) {
            val what = if (first) "first reading: ${if (live) "charging" else "on battery"}" else "charger ${if (live) "connected" else "disconnected"}"
            AppLog.i("Notify", "$what → '${if (live) "Live charging" else "Waiting for charger"}' notification" + if (channelBlocked(ch)) " (switched off in Android – notification hidden)" else "")
        }
        val id = if (live) ID_FG else ID_FG_IDLE
        try {
            if (id != fgId) {
                // Moving the foreground notification to the other ID removes the old one, even when the new
                // category is switched off – and, unlike stopping and restarting the foreground service,
                // Android allows it while the app is in the background (Android 12+).
                if (android.os.Build.VERSION.SDK_INT >= 34) startForeground(id, n, 0x40000000) else startForeground(id, n)
                fgId = id
            } else nm.notify(id, n)
        } catch (e: Exception) {
            AppLog.e("Notify", "could not update the notification", e)
            try { nm.notify(fgId, n) } catch (_: Exception) {}
        }
    }

    private fun buildLive(s: Sample): Notification {
        val ses = Monitor.session
        val w = if (Monitor.smoothW.isNaN()) s.watt else Monitor.smoothW
        val title = "${fmt(w)} W · ${fmt(s.amp)} A · ${s.pct}%"
        val parts = ArrayList<String>()
        if (s.full) parts.add("Full") else if (s.ttfSec > 0) parts.add("Full in ${fmtMin(s.ttfSec)}")
        ChargeControl.plan?.let { parts.add(0, it.phase) }
        if (prefs.apOn && prefs.apNotif) AirPods.short(prefs.apCase, prefs.apLowest).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        parts.add("${fmt(s.battTemp, 1)} °C")
        if (ses != null) parts.add(fmtDur(ses.durationMs))
        val small = if (prefs.sbIcon) Icon.createWithBitmap(StatusStyle.iconBitmap(this, w))
        else Icon.createWithResource(this, R.drawable.ic_bolt)
        return Notification.Builder(this, CH_LIVE)
            .setSmallIcon(small)
            .setContentTitle(title)
            .setContentText(parts.joinToString(" · "))
            .setSubText(s.charger.ifEmpty { null })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openIntent())
            .addAction(stopAction())
            .build()
    }

    private fun buildIdle(s: Sample?): Notification {
        val ap = if (prefs.apOn && prefs.apNotif) AirPods.short(prefs.apCase, prefs.apLowest) else ""
        val text = if (s == null) "Starting…" else "${s.pct}% · ${fmt(s.battTemp, 1)} °C" +
            (if (ap.isNotEmpty()) " · $ap" else " · auto-starts on plug-in")
        return Notification.Builder(this, CH_IDLE)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle("ChargeLog · waiting for charger")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openIntent())
            .addAction(stopAction())
            .build()
    }

    private fun alert(id: Int, title: String, text: String) {
        AppLog.i("Alert", "$title – $text")
        val n = Notification.Builder(this, CH_ALERT)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openIntent())
            .build()
        nm.notify(id, n)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (Prefs(context).autoStart) MonitorService.start(context, "boot / app update")
        if (intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // the new version announces itself; tapping opens "What's new"
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("updates", "App updates", NotificationManager.IMPORTANCE_DEFAULT))
            val pi = PendingIntent.getActivity(
                context, 22, Intent(context, MainActivity::class.java).setAction(Updater.ACTION_WHATS_NEW),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            nm.notify(
                20, Notification.Builder(context, "updates")
                    .setSmallIcon(R.drawable.ic_bolt)
                    .setContentTitle("ChargeLog updated to ${Updater.currentName(context)}")
                    .setContentText("Tap to see what's new")
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .build()
            )
        }
    }
}
