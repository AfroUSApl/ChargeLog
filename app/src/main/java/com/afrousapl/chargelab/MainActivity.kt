package com.afrousapl.chargelab

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        private const val REQ_RESTORE = 42
    }

    private lateinit var prefs: Prefs
    private lateinit var reader: BatteryReader
    private val pages = ArrayList<ScrollView>()
    private val navItems = ArrayList<TextView>()
    private var currentTab = 0
    private var health: Map<String, String> = emptyMap()
    private var historyCache: List<Session> = emptyList()

    // live views
    private lateinit var rootBadge: TextView
    private lateinit var pill: TextView
    private lateinit var toggleBtn: TextView
    private lateinit var ring: RingView
    private lateinit var subLabel: TextView
    private lateinit var sesTitle: TextView
    private lateinit var sesClock: TextView
    private lateinit var chargerChip: TextView
    private lateinit var lastDrainTv: TextView
    private lateinit var modeChip: TextView
    private var rangeRepaint: (() -> Unit)? = null
    private var timelineSeeded = false
    private var overlayStatusTv: TextView? = null
    private lateinit var insightTv: TextView
    private var apCard: LinearLayout? = null
    private var apTitle: TextView? = null
    private var apSub: TextView? = null
    private var apL: TextView? = null
    private var apR: TextView? = null
    private var apC: TextView? = null
    private var apRow: LinearLayout? = null
    private var apOthers: LinearLayout? = null
    private var previewBox: FrameLayout? = null
    private var previewViews: BubbleStyle.Views? = null
    private var sbPreview: FrameLayout? = null
    private var sbPreviewText: TextView? = null
    private var sbStatusTv: TextView? = null
    private var sbOffsetTv: TextView? = null
    private var sbIconsTv: TextView? = null
    private var nightPhaseTv: TextView? = null
    private var nightTimesTv: TextView? = null
    private var nightMethodTv: TextView? = null
    private var planBar: PlanBar? = null
    private var updateStatusTv: TextView? = null
    private var updateUrlTv: TextView? = null
    private lateinit var vStarted: TextView
    private lateinit var vGained: TextView
    private lateinit var vAdded: TextView
    private lateinit var vEnergy: TextView
    private lateinit var vPeak: TextView
    private lateinit var vAvg: TextView
    private lateinit var tVolt: TextView
    private lateinit var tAmp: TextView
    private lateinit var tInput: TextView
    private lateinit var tBatt: TextView
    private lateinit var tChg: TextView
    private lateinit var tCpu: TextView
    private lateinit var chart: ChartView
    private lateinit var liveHealthPct: TextView
    private lateinit var liveHealthSub: TextView
    private lateinit var liveCycles: TextView
    private lateinit var liveHealthBar: View
    private lateinit var liveHealthBarBg: FrameLayout
    private val protectSwitches = ArrayList<Switch>()

    // other pages
    private lateinit var historyList: LinearLayout
    private lateinit var historyHeader: TextView
    private lateinit var healthBox: LinearLayout

    private val listener: () -> Unit = { updateLive() }
    private var hadSession = false
    private var askedApPerm = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        AppLog.init(this)
        reader = BatteryReader(this, prefs)
        AppTheme.apply(this, prefs)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val rootView = buildRoot()
        setContentView(rootView)
        AppTheme.setupWindow(this, rootView)
        if (prefs.autoStart && !Monitor.running) MonitorService.start(this, "app opened")
        if (prefs.updateAvailCode.toLong() <= Updater.currentCode(this)) {
            prefs.updateAvailCode = 0; prefs.updateAvailName = ""
        }
        loadHealth()
        selectTab(0)
        handleIntent(intent)
        if (intent?.action != Updater.ACTION_WHATS_NEW) window.decorView.post {
            val cur = Updater.currentCode(this).toInt()
            val alreadySeen = prefs.lastSeenCode >= cur
            maybeShowWhatsNew()
            // a ping that failed earlier (no internet) is retried quietly; a new version sends after "What's new"
            if (alreadySeen && prefs.statsChoice == 1 && prefs.statsSentCode < cur) sendStats("update")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Updater.ACTION_WHATS_NEW) {
            maybeShowWhatsNew(force = prefs.lastSeenCode >= Updater.currentCode(this))
            return
        }
        if (i?.action == Updater.ACTION_CHECK) {
            selectTab(4)
            checkForUpdate()
            return
        }
        if (i?.action == Updater.ACTION_INSTALL) {
            val f = Updater.apkFile(this)
            if (f.exists()) startInstall(f) else toast("Update file not found – use Settings → Check for updates")
        }
    }

    override fun onResume() {
        super.onResume()
        Monitor.addListener(listener)
        refreshChannelSwitches()
        refreshSetup()
        if (appsBox != null) refreshApps(check = false)
        applyScreenOn()
        // headphones were turned on in an older version → ask for anything still missing
        if (prefs.apOn && !askedApPerm && ((prefs.apApple && !AirPods.hasPermission(this)) || !Headsets.hasPermission(this))) {
            askedApPerm = true
            requestAirPodsPermission()
        }
        updateLive()
        if (currentTab == 1) loadHistory()
    }

    override fun onPause() {
        Monitor.removeListener(listener)
        super.onPause()
    }

    private fun isWide(): Boolean = resources.configuration.screenWidthDp >= 600

    /** Two equal columns on wide screens (tablet / landscape), one column otherwise. */
    private class Split(val a: LinearLayout, val b: LinearLayout?) {
        private var n = 0
        fun add(v: View) {
            if (b == null) a.addView(v) else {
                (if (n % 2 == 0) a else b).addView(v)
                n++
            }
        }
    }

    private fun split(parent: LinearLayout): Split {
        if (!isWide()) return Split(parent, null)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val a = vbox()
        val b = vbox()
        row.addView(a, lp(0, WRAP, 1f))
        row.addView(b, lp(0, WRAP, 1f))
        parent.addView(row)
        return Split(a, b)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rebuildUi()
    }

    private fun rebuildUi() {
        pages.clear()
        navItems.clear()
        protectSwitches.clear()
        if (Build.VERSION.SDK_INT >= 33) (backCb as? android.window.OnBackInvokedCallback)?.let {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
        }
        backCb = null
        previewBox = null; previewViews = null
        sbCamDot = null; sbClockTv = null; sbIconsPrevTv = null
        sbPreview = null; sbPreviewText = null; sbStatusTv = null; sbOffsetTv = null; sbIconsTv = null
        overlayStatusTv = null
        apCard = null; apTitle = null; apSub = null; apL = null; apR = null; apC = null; apRow = null; apOthers = null
        nightPhaseTv = null; nightTimesTv = null; nightMethodTv = null; planBar = null
        updateStatusTv = null
        updateUrlTv = null
        AppTheme.apply(this, prefs)
        val rootView = buildRoot()
        setContentView(rootView)
        AppTheme.setupWindow(this, rootView)
        val reopen = lastSection?.first?.let { t -> sectionCards[t]?.let { t to it } }
        if (currentTab == 8 && reopen != null) openSection(reopen.first, reopen.second) else selectTab(if (currentTab == 8) 4 else currentTab)
        updateHealthMini(health)
        applyProtectState()
        updateLive()
    }

    private fun applyProtectState() {
        val prot = health["protect"]?.trim() == "1"
        for (sw in protectSwitches) {
            sw.setOnCheckedChangeListener(null)
            sw.isChecked = prot
            sw.setOnCheckedChangeListener { _, b -> setProtect(b) }
        }
    }

    private fun applyScreenOn() {
        if (prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ================= layout =================

    /** Side navigation rail on wide landscape screens (tablets), bottom bar otherwise. */
    private fun useRail(): Boolean {
        val c = resources.configuration
        return c.screenWidthDp >= 600 && c.screenWidthDp > c.screenHeightDp && c.smallestScreenWidthDp >= 480
    }

    /** Simple mode hides detailed screens and settings. New installs start Simple, updated ones Advanced. */
    private val simple: Boolean
        get() {
            if (prefs.uiMode == -1) {
                val fresh = try {
                    val pi = packageManager.getPackageInfo(packageName, 0)
                    pi.firstInstallTime == pi.lastUpdateTime
                } catch (_: Exception) { false }
                prefs.uiMode = if (fresh) 0 else 1
                AppLog.i("App", "settings mode set to ${if (fresh) "Simple (new install)" else "Advanced (updated)"}")
            }
            return prefs.uiMode == 0
        }

    private fun buildRoot(): View {
        val rail = useRail()
        val main = vbox().apply { setBackgroundColor(Pal.BG) }

        // header
        val header = hbox().apply { setPadding(dp(18), dp(12), dp(18), dp(6)) }
        val title = text(valU("Charge", ""), 21f, Pal.TEXT, bold = true)
        val title2 = text("Log", 21f, Pal.GREEN, bold = true)
        header.addView(title)
        header.addView(title2, lp(0, WRAP, 1f))
        rootBadge = text("", 11f, Pal.DIM).apply {
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = roundBg(Pal.CHIP, 12f, null)
        }
        header.addView(rootBadge)
        main.addView(header)

        val content = FrameLayout(this)
        pages.add(page(buildLive()))
        pages.add(page(buildHistory()))
        pages.add(page(buildHealth()))
        pages.add(page(buildNight()))
        pages.add(page(buildSettings()))
        pages.add(page(buildOverlayPage()))
        pages.add(page(buildStatusBarPage()))
        pages.add(page(buildHeadphonesPage()))
        pages.add(page(buildSectionPage()))
        for (p in pages) content.addView(p, FrameLayout.LayoutParams(MATCH, MATCH))
        main.addView(content, lp(MATCH, 0, 1f))

        val labels = listOf("⚡\nLive", "☰\nHistory", "♥\nHealth", "🌙\nNight", "⚙\nSettings")
        fun navItem(i: Int, l: String): TextView = text(l, 12f, Pal.DIM).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
            setOnClickListener { selectTab(i) }
        }

        if (rail) {
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(Pal.BG)
            }
            val nav = vbox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(24), dp(4), dp(12))
            }
            for ((i, l) in labels.withIndex()) {
                val t = navItem(i, l).apply { setPadding(0, dp(14), 0, dp(14)) }
                navItems.add(t)
                nav.addView(t, lp(MATCH, WRAP))
                if (i == 3 && simple) t.visibility = View.GONE
            }
            root.addView(nav, lp(dp(84), MATCH))
            root.addView(View(this).apply { setBackgroundColor(Pal.DIVIDER) }, lp(dp(1), MATCH))
            root.addView(main, lp(0, MATCH, 1f))
            return root
        }

        // bottom nav
        main.addView(View(this).apply { setBackgroundColor(Pal.DIVIDER) }, lp(MATCH, dp(1)))
        val nav = hbox().apply { setPadding(0, dp(8), 0, dp(10)) }
        for ((i, l) in labels.withIndex()) {
            val t = navItem(i, l)
            navItems.add(t)
            nav.addView(t, lp(0, WRAP, 1f))
            if (i == 3 && simple) t.visibility = View.GONE
        }
        main.addView(nav)
        return main
    }

    private fun page(child: View): ScrollView = ScrollView(this).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        addView(child)
    }

    private var backCb: Any? = null

    /** page to return to from the overlay / status bar / headphones pages: a settings sub-page or the menu */
    private var backToSection = false

    /** Back: sub-page → its parent, other tabs → Live. Returns false on Live (let Android close the app). */
    private fun goBack(): Boolean {
        val sec = lastSection?.first?.let { t -> sectionCards[t]?.let { t to it } }
        when {
            currentTab in 5..7 && backToSection && sec != null -> openSection(sec.first, sec.second)
            currentTab >= 5 -> selectTab(4)
            currentTab in 1..4 -> selectTab(0)
            else -> return false
        }
        return true
    }

    // Android 13 and older apps without predictive back call this
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!goBack()) @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ---- swipe left / right between tabs, swipe right on a sub-page goes back ----
    private var swDownX = 0f
    private var swDownY = 0f
    private var swDownT = 0L
    private var swBlocked = false

    /** true if the touch landed on something that drags sideways itself (graphs, sliders, side-scrolling rows) */
    private fun touchesSideways(v: View?, x: Float, y: Float): Boolean {
        if (v == null || v.visibility != View.VISIBLE) return false
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        if (x < loc[0] || x > loc[0] + v.width || y < loc[1] || y > loc[1] + v.height) return false
        if (v is ChartView || v is android.widget.HorizontalScrollView || v is android.widget.SeekBar) return true
        if (v is android.view.ViewGroup) for (k in 0 until v.childCount) if (touchesSideways(v.getChildAt(k), x, y)) return true
        return false
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (prefs.swipeTabs) when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                swDownX = ev.rawX; swDownY = ev.rawY; swDownT = ev.eventTime
                swBlocked = touchesSideways(window.decorView, ev.rawX, ev.rawY)
            }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> swBlocked = true   // pinch zoom
            android.view.MotionEvent.ACTION_UP -> if (!swBlocked) {
                val dx = ev.rawX - swDownX; val dy = ev.rawY - swDownY
                if (Math.abs(dx) > dp(90) && Math.abs(dx) > Math.abs(dy) * 2.2f && ev.eventTime - swDownT < 700) {
                    if (currentTab in 0..4) {
                        var next = currentTab + if (dx < 0) 1 else -1
                        if (next == 3 && simple) next += if (dx < 0) 1 else -1   // Night is hidden in Simple mode
                        if (next in 0..4) { selectTab(next); cancelTouch(ev); return true }
                    } else if (dx > 0) { goBack(); cancelTouch(ev); return true }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    /** stop the finger-up from also tapping whatever is under it */
    private fun cancelTouch(ev: android.view.MotionEvent) {
        val c = android.view.MotionEvent.obtain(ev); c.action = android.view.MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(c); c.recycle()
    }

    private fun selectTab(i: Int) {
        if (i in 5..7) backToSection = currentTab == 8
        currentTab = i
        // system Back on the overlay page returns to Settings (predictive back on Android 13+)
        if (Build.VERSION.SDK_INT >= 33) {
            val cb = backCb as? android.window.OnBackInvokedCallback
            if (i >= 1 && cb == null) {
                val n = android.window.OnBackInvokedCallback { if (!goBack()) finish() }
                onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, n)
                backCb = n
            } else if (i == 0 && cb != null) {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb)
                backCb = null
            }
        }
        if (i == 5) rebuildPreview()
        if (i == 6) refreshSbPreview()
        for ((k, p) in pages.withIndex()) p.visibility = if (k == i) View.VISIBLE else View.GONE
        for ((k, t) in navItems.withIndex()) t.setTextColor(if (k == i) Pal.GREEN else Pal.DIM)
        when (i) {
            1 -> loadHistory()
            2 -> loadHealth()
            3 -> updateNight()
        }
    }

    // ================= LIVE =================

    private fun buildLive(): View {
        val col = vbox().apply { setPadding(0, dp(4), 0, dp(16)) }
        val wideL = isWide()
        val left = if (wideL) vbox() else col
        val right = if (wideL) vbox() else col
        if (wideL) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(left, lp(0, WRAP, 1f))
            row.addView(right, lp(0, WRAP, 1.2f))
            col.addView(row)
        }

        val pillRow = hbox().apply { gravity = Gravity.CENTER }
        pill = text("", 12f, Pal.GREEN, bold = true).apply {
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = roundBg(Pal.GREEN_DARK, 14f, null)
        }
        pillRow.addView(pill)
        toggleBtn = text("", 12f, Pal.MUTED, bold = true).apply {
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = roundBg(Pal.CHIP, 14f, null)
            setOnClickListener {
                if (Monitor.running) MonitorService.stop(this@MainActivity, "Live tab Stop button")
                else MonitorService.start(this@MainActivity, "Live tab Start button")
                postDelayed({ updateLive() }, 400)
            }
        }
        pillRow.addView(toggleBtn, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
        left.addView(pillRow)

        ring = RingView(this)
        left.addView(ring, lp(MATCH, WRAP).apply { topMargin = dp(6) })

        subLabel = text("", 13f, Pal.MUTED).apply { gravity = Gravity.CENTER }
        chargerChip = text("", 12f, Pal.GREEN, bold = true).apply {
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = roundBg(Pal.GREEN_DARK, 14f, null)
            setOnClickListener {
                val ses = Monitor.session ?: return@setOnClickListener
                pickChargerName(ses.name) { n ->
                    ses.name = n
                    prefs.lastCharger = n
                    updateLive()
                }
            }
        }
        left.addView(subLabel, lp().apply { setMargins(dp(16), dp(4), dp(16), dp(6)) })

        // session card
        val ses = card()
        val tr = hbox()
        sesTitle = text("THIS SESSION", 11f, Pal.DIM).apply { letterSpacing = 0.12f }
        sesClock = text("", 12f, Pal.GREEN, bold = true)
        tr.addView(sesTitle, lp(0, WRAP, 1f))
        tr.addView(sesClock)
        ses.addView(tr, lp().apply { bottomMargin = dp(10) })
        val r1 = hbox()
        vStarted = stat(r1, "Started"); vGained = stat(r1, "Gained"); vAdded = stat(r1, "Added")
        val r2 = hbox()
        vEnergy = stat(r2, "Energy"); vPeak = stat(r2, "Peak"); vAvg = stat(r2, "Average")
        ses.addView(r1)
        ses.addView(r2, lp().apply { topMargin = dp(12) })
        insightTv = text("", 12.5f, Pal.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = roundBg(Pal.CHIP, 12f, null)
            visibility = View.GONE
        }
        left.addView(insightTv, lp().apply { setMargins(dp(16), 0, dp(16), dp(6)) })
        val chipRow = hbox().apply { gravity = Gravity.CENTER }
        chipRow.addView(chargerChip)
        left.addView(chipRow, lp().apply { bottomMargin = dp(4) })
        left.addView(ses)
        lastDrainTv = text("", 12f, Pal.DIM).apply { setPadding(dp(20), 0, dp(20), dp(4)) }
        left.addView(lastDrainTv)

        // tiles
        fun tileRow(a: String, b: String, c: String): Triple<TextView, TextView, TextView> {
            val row = hbox()
            val out = ArrayList<TextView>()
            for ((k, label) in listOf(a, b, c).withIndex()) {
                val tile = vbox().apply {
                    background = roundBg(Pal.CARD, 16f)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                tile.addView(text(label, 11f, Pal.DIM))
                val v = text("—", 20f, Pal.TEXT, bold = true)
                tile.addView(v)
                out.add(v)
                row.addView(tile, lp(0, WRAP, 1f).apply { if (k > 0) leftMargin = dp(8) })
            }
            left.addView(row, lp().apply { setMargins(dp(14), dp(4), dp(14), dp(4)) })
            return Triple(out[0], out[1], out[2])
        }
        val (a1, a2, a3) = tileRow("Voltage", "Current", "Input (DC)")
        tVolt = a1; tAmp = a2; tInput = a3
        if (simple) left.getChildAt(left.childCount - 1).visibility = View.GONE
        val (b1, b2, b3) = tileRow("Battery", "Charger", "CPU")
        tBatt = b1; tChg = b2; tCpu = b3

        // 🎧 AirPods
        val ac = card()
        val head = hbox()
        apTitle = text("🎧 AIRPODS", 11f, Pal.DIM).apply { letterSpacing = 0.12f }
        apTitle?.apply { maxLines = 1 }
        apSub = text("", 11f, Pal.DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.END }
        head.addView(apTitle, lp(WRAP, WRAP)); head.addView(apSub, lp(0, WRAP, 1f).apply { leftMargin = dp(10) })
        ac.addView(head, lp().apply { bottomMargin = dp(8) })
        val ar = hbox()
        apL = stat(ar, "Left", 20f); apR = stat(ar, "Right", 20f); apC = stat(ar, "Case", 20f)
        ac.addView(ar)
        apRow = ar
        apOthers = vbox()
        ac.addView(apOthers)
        apCard = ac
        left.addView(ac)

        // chart
        val cc = card()
        val chips = hbox()
        chart = ChartView(this)
        chart.enabled.clear()
        chart.enabled.addAll(prefs.chartSeries.split(",").filter { it.isNotBlank() })
        for (s in chart.series) {
            val chip = text(s.unit, 12f, Pal.MUTED, bold = true).apply {
                setPadding(dp(11), dp(5), dp(11), dp(5))
            }
            fun paint() {
                val on = chart.enabled.contains(s.key)
                chip.background = roundBg(if (on) s.color else Pal.CHIP, 14f, null)
                chip.setTextColor(if (on) Pal.ON_ACCENT else Pal.MUTED)
            }
            paint()
            chip.setOnClickListener {
                if (chart.enabled.contains(s.key)) {
                    if (chart.enabled.size > 1) chart.enabled.remove(s.key)
                } else chart.enabled.add(s.key)
                // keep series order stable
                val ordered = chart.series.map { it.key }.filter { chart.enabled.contains(it) }
                chart.enabled.clear(); chart.enabled.addAll(ordered)
                prefs.chartSeries = ordered.joinToString(",")
                paint()
                chart.invalidate()
            }
            chips.addView(chip, lp(WRAP, WRAP).apply { rightMargin = dp(6) })
        }
        chips.addView(View(this), lp(0, 1, 1f))
        modeChip = text("", 12f, Pal.MUTED, bold = true).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = roundBg(Pal.CHIP, 14f, null)
            setOnClickListener {
                prefs.chartPctMode = !prefs.chartPctMode
                chart.pctMode = prefs.chartPctMode
                if (prefs.chartPctMode) prefs.chartRange = 0      // "by %" is for one charge
                rangeRepaint?.invoke()
                text = if (prefs.chartPctMode) "by %" else "by time"
                updateLive()
            }
        }
        modeChip.text = if (prefs.chartPctMode) "by %" else "by time"
        chart.pctMode = prefs.chartPctMode
        chips.addView(modeChip)
        chips.addView(text("reset", 12f, Pal.DIM).apply {
            setPadding(dp(8), dp(5), dp(4), dp(5))
            setOnClickListener { chart.resetZoom() }
        })
        cc.addView(chips)
        // time range: this charge (or since unplugging) / last 1–24 hours
        val ranges = listOf(0 to "Now", 1 to "1h", 6 to "6h", 12 to "12h", 24 to "24h")
        val rangeRow = hbox().apply { setPadding(0, dp(8), 0, 0) }
        val rangeChips = ArrayList<Pair<Int, TextView>>()
        fun paintRanges() {
            for ((h, v) in rangeChips) {
                val on = prefs.chartRange == h && !(h > 0 && prefs.chartPctMode)
                v.background = roundBg(if (on) Pal.TEXT else Pal.CHIP, 14f, null)
                v.setTextColor(if (on) Pal.BG else Pal.MUTED)
            }
        }
        for ((h, label) in ranges) {
            val v = text(label, 12f, Pal.MUTED, bold = true).apply {
                setPadding(dp(12), dp(5), dp(12), dp(5))
                gravity = Gravity.CENTER
                setOnClickListener {
                    prefs.chartRange = h
                    if (h > 0 && prefs.chartPctMode) {       // hours are always by time
                        prefs.chartPctMode = false
                        chart.pctMode = false
                        modeChip.text = "by time"
                    }
                    paintRanges()
                    updateLive()
                }
            }
            rangeChips.add(h to v)
            rangeRow.addView(v, lp(0, WRAP, 1f).apply { rightMargin = if (h != 24) dp(6) else 0 })
        }
        rangeRepaint = { paintRanges() }
        paintRanges()
        cc.addView(rangeRow)
        cc.addView(chart, lp(MATCH, dp(if (wideL) 340 else 210)).apply { topMargin = dp(8) })
        cc.addView(text("Pinch to zoom · drag to pan · tap for values · double-tap to reset", 11f, Pal.DIM).apply {
            gravity = Gravity.CENTER
        }, lp().apply { topMargin = dp(4) })
        right.addView(cc)
        if (simple) cc.visibility = View.GONE

        // health mini
        val hc = card()
        cardTitle(hc, "Battery health", "tap for details")
        val hr = hbox()
        val hl = vbox()
        liveHealthPct = text("—", 30f, Pal.TEXT, bold = true)
        liveHealthSub = text("", 12f, Pal.DIM)
        hl.addView(liveHealthPct); hl.addView(liveHealthSub)
        hr.addView(hl, lp(0, WRAP, 1f))
        val hrR = vbox().apply { gravity = Gravity.END }
        hrR.addView(text("Cycles", 11f, Pal.DIM).apply { gravity = Gravity.END })
        liveCycles = text("—", 18f, Pal.TEXT, bold = true).apply { gravity = Gravity.END }
        hrR.addView(liveCycles)
        hr.addView(hrR)
        hc.addView(hr)
        liveHealthBarBg = FrameLayout(this).apply { background = roundBg(Pal.STROKE, 4f, null) }
        liveHealthBar = View(this).apply { background = roundBg(Pal.GREEN, 4f, null) }
        liveHealthBarBg.addView(liveHealthBar, FrameLayout.LayoutParams(0, MATCH))
        hc.addView(liveHealthBarBg, lp(MATCH, dp(8)).apply { topMargin = dp(8) })
        hc.setOnClickListener { selectTab(2) }
        right.addView(hc)

        // quick settings
        val qs = card()
        cardTitle(qs, "Quick settings")
        protectSwitches.add(
            switchRow(qs, "Protect battery", "Samsung limit: stop at 85% (root)", false) { on -> setProtect(on) }
        )
        divider(qs)
        switchRow(qs, "Alert when battery > ${prefs.tempLimit} °C", null, prefs.tempAlert) { prefs.tempAlert = it }
        divider(qs)
        switchRow(qs, "Alert at ${prefs.targetPct}%", "Change target in Settings", prefs.targetAlert) {
            prefs.targetAlert = it
        }
        divider(qs)
        switchRow(qs, "Keep screen on", "While this app is open", prefs.keepScreenOn) {
            prefs.keepScreenOn = it; applyScreenOn()
        }
        right.addView(qs)
        if (simple) qs.visibility = View.GONE
        return col
    }

    @SuppressLint("SetTextI18n")
    private fun updateLive() {
        if (!::ring.isInitialized) return
        if (currentTab == 3) updateNight()
        if (currentTab == 6) refreshSbPreview()
        if (currentTab == 5) previewViews?.let {
            BubbleStyle.bind(it, prefs, Monitor.last ?: BubbleStyle.demoSample(), Monitor.smoothW, null)
        }
        overlayStatusTv?.text = "Status: " + (if (Monitor.running) Overlay.status else "Monitor service not running – tap Start on the Live tab") +
            "\nPermission seen by app: " + (if (Settings.canDrawOverlays(this)) "yes" else "no") +
            " · Android ${Build.VERSION.RELEASE}"
        val s = Monitor.last
        val ses = Monitor.session

        rootBadge.text = when (Root.available) {
            true -> "ROOT ✓"
            false -> "NO ROOT"
            null -> "ROOT …"
        }
        rootBadge.setTextColor(if (Root.available == true) Pal.GREEN else Pal.DIM)

        toggleBtn.text = if (Monitor.running) "Stop" else "Start"
        if (!Monitor.running) {
            pill.text = "● Monitor stopped"
            pill.setTextColor(Pal.MUTED)
            pill.background = roundBg(Pal.CHIP, 14f, null)
        } else if (s != null && s.plugged > 0) {
            pill.text = "● Monitoring" + if (prefs.autoStart) " · auto-started on plug-in" else ""
            pill.setTextColor(Pal.GREEN)
            pill.background = roundBg(Pal.GREEN_DARK, 14f, null)
        } else {
            pill.text = "● Waiting for charger"
            pill.setTextColor(Pal.AMBER)
            pill.background = roundBg(Pal.AMBER_BG, 14f, null)
        }

        if (s == null) {
            ring.value = "—"; ring.sub = ""; ring.progress = 0f
            ring.invalidate()
            subLabel.text = if (Monitor.running) "Reading battery… (grant root in Magisk if asked)" else "Tap Start to begin monitoring"
            return
        }

        val w = if (Monitor.smoothW.isNaN()) s.watt else Monitor.smoothW
        ring.progress = s.pct / 100f
        if (s.plugged > 0) {
            ring.label = "CHARGING POWER"
            ring.value = fmt(w)
            ring.arcColorA = Pal.GREEN; ring.arcColorB = Pal.BLUE
            ring.sub = when {
                s.full -> "${s.pct}% · full"
                s.ttfSec > 0 -> "${s.pct}% · full in ${fmtMin(s.ttfSec)}"
                else -> "${s.pct}%"
            }
            val phase = when {
                s.full -> "Full"
                !s.volt.isNaN() && s.volt >= 4.30 -> "CV phase"
                else -> "CC phase"
            }
            val step = if (s.step > 0) " (step ${s.step})" else ""
            subLabel.text = listOf(s.charger, phase + step).filter { it.isNotEmpty() }.joinToString(" · ")
        } else {
            ring.label = "DISCHARGE POWER"
            ring.value = fmt(Math.abs(w))
            ring.arcColorA = Pal.AMBER; ring.arcColorB = Pal.RED
            val left = Drain.timeLeftMs(s.pct, capacityGuess())
            ring.sub = if (left > 0) "${s.pct}% · ≈ ${fmtMin(left / 1000)} left" else "${s.pct}% · on battery"
            subLabel.text = "Plug in a charger – a session starts automatically"
        }
        ring.invalidate()

        // charger chip
        if (ses != null) {
            chargerChip.visibility = View.VISIBLE
            chargerChip.text = if (ses.name.isBlank()) "🔌 Name this charger" else "🔌 ${ses.name}  ✎"
        } else chargerChip.visibility = View.GONE
        lastDrainTv.text = if (ses != null) Monitor.lastDrain else ""
        lastDrainTv.visibility = if (ses != null && Monitor.lastDrain.isNotEmpty()) View.VISIBLE else View.GONE
        // why is it charging at this speed?
        val (why, lvl) = Insights.explain(s, ses, if (Monitor.smoothW.isNaN()) s.watt else Monitor.smoothW)
        val extra = if (!ChargeControl.paused && ChargeControl.reason.isNotBlank() && s.plugged > 0) ChargeControl.reason else ""
        val itxt = listOf(why, extra).filter { it.isNotBlank() }.joinToString("\n")
        insightTv.visibility = if (itxt.isBlank()) View.GONE else View.VISIBLE
        insightTv.text = itxt
        insightTv.setTextColor(when (lvl) { 2 -> Pal.AMBER; 0 -> Pal.GREEN; else -> Pal.MUTED })
        insightTv.background = roundBg(if (lvl == 2) Pal.AMBER_BG else Pal.CHIP, 12f, null)

        // session
        val labels = if (ses == null && s.plugged == 0 && Drain.active)
            listOf("Unplugged at", "Used", "Used", "Average", "Screen on", "Screen off")
        else listOf("Started", "Gained", "Added", "Energy", "Peak", "Average")
        for ((v, l) in listOf(vStarted, vGained, vAdded, vEnergy, vPeak, vAvg).zip(labels)) {
            ((v.parent as? LinearLayout)?.getChildAt(0) as? TextView)?.text = l
        }
        if (ses == null && s.plugged == 0 && Drain.active) {
            sesTitle.text = "ON BATTERY"
            sesClock.text = "● " + fmtDur(Drain.totalMs)
            vStarted.text = "${Drain.startPct}%"
            vGained.text = "−${Drain.usedPct}%"
            vGained.setTextColor(Pal.AMBER)
            vAdded.text = valU(fmtInt(Drain.usedMah), "mAh")
            vEnergy.text = valU(fmt(Drain.avgMa, 0), "mA")
            vPeak.text = valU(fmt(Drain.onMa, 0), "mA")
            vAvg.text = valU(fmt(Drain.offMa, 0), "mA")
        } else if (ses != null) {
            sesTitle.text = "THIS SESSION"
            sesClock.text = "● " + fmtDur(ses.durationMs)
            vStarted.text = "${ses.startPct}%"
            vGained.text = (if (ses.gained >= 0) "+" else "") + ses.gained + "%"
            vGained.setTextColor(Pal.GREEN)
            vAdded.text = valU(fmtInt(ses.mAh), "mAh")
            vEnergy.text = valU(fmt(ses.wh, 1), "Wh")
            vPeak.text = valU(fmt(ses.peakW, 1), "W")
            vAvg.text = valU(fmt(ses.avgW, 1), "W")
        } else {
            val last = historyCache.firstOrNull()
            if (last != null) {
                sesTitle.text = "LAST SESSION"
                sesClock.text = fmtDur(last.durationMs)
                vStarted.text = "${last.startPct}%"
                vGained.text = "+${last.gained}%"
                vGained.setTextColor(Pal.TEXT)
                vAdded.text = valU(fmtInt(last.mAh), "mAh")
                vEnergy.text = valU(fmt(last.wh, 1), "Wh")
                vPeak.text = valU(fmt(last.peakW, 1), "W")
                vAvg.text = valU(fmt(last.avgW, 1), "W")
            } else {
                sesTitle.text = "SESSION"
                sesClock.text = "not charging"
                for (v in listOf(vStarted, vGained, vAdded, vEnergy, vPeak, vAvg)) v.text = "—"
            }
        }
        if (hadSession && ses == null) loadHistoryCacheQuiet()
        hadSession = ses != null

        updateAirPods()

        // tiles
        tVolt.text = valU(fmt(s.volt), "V")
        tAmp.text = valU(fmt(s.amp), "A")
        fun show(v: TextView, on: Boolean) {
            (v.parent as? View)?.visibility = if (on) View.VISIBLE else View.GONE
        }
        show(tInput, s.viaRoot || !s.inputAmp.isNaN() || !s.chargerMaxW.isNaN())
        show(tChg, s.viaRoot || !s.chgTemp.isNaN())
        show(tCpu, s.viaRoot || !s.cpuTemp.isNaN())
        val inLabel = (tInput.parent as? LinearLayout)?.getChildAt(0) as? TextView
        when {
            !s.inputAmp.isNaN() -> {
                inLabel?.text = "Input (DC)"; tInput.text = valU(fmt(s.inputAmp), "A")
            }
            !s.chargerMaxW.isNaN() -> {
                inLabel?.text = "Charger max"; tInput.text = valU(fmt(s.chargerMaxW, 0), "W")
            }
            else -> {
                inLabel?.text = if (s.viaRoot) "Input (DC)" else "Charger max"; tInput.text = "—"
            }
        }
        tBatt.text = valU(fmt(s.battTemp, 1), "°C", tempColor(s.battTemp, 38.0, 42.0))
        tChg.text = valU(fmt(s.chgTemp, 1), "°C", tempColor(s.chgTemp, 42.0, 50.0))
        tCpu.text = valU(fmt(s.cpuTemp, 1), "°C", tempColor(s.cpuTemp, 60.0, 75.0))

        // chart
        val hours = if (prefs.chartPctMode) 0 else prefs.chartRange
        if (hours > 0 && !timelineSeeded && historyCache.isNotEmpty()) {
            timelineSeeded = true
            val extra = ArrayList<List<Pt>>()
            ses?.let { extra.add(it.pts.toList()) }
            extra.add(Drain.pts.toList())
            historyCache.take(10).forEach { extra.add(it.pts) }
            Timeline.seed(this, extra)
        }
        val win = if (hours > 0) hours * 3_600_000L else 0L
        if (chart.window != win) chart.window = win     // changing it resets the zoom
        when {
            hours > 0 -> chart.setData(Timeline.since(this, hours * 3_600_000L))
            ses != null -> chart.setData(ses.pts, if (prefs.chartPctMode) historyCache.firstOrNull()?.pts else null)
            s.plugged == 0 && Drain.pts.size >= 2 -> chart.setData(Drain.pts)
            else -> chart.setData(historyCache.firstOrNull()?.pts ?: emptyList())
        }
    }

    private fun tempColor(t: Double, warm: Double, hot: Double): Int? = when {
        t.isNaN() -> null
        t >= hot -> Pal.RED
        t >= warm -> Pal.AMBER
        else -> null
    }

    // ================= HISTORY =================

    private fun buildHistory(): View {
        val col = vbox().apply { setPadding(0, dp(4), 0, dp(16)) }
        val top = hbox().apply { setPadding(dp(18), dp(6), dp(18), dp(6)) }
        historyHeader = text("Loading…", 15f, Pal.MUTED)
        top.addView(historyHeader, lp(0, WRAP, 1f))
        top.addView(button("Export all CSV") {
            Thread {
                val path = History.exportCsv(this, History.list(this))
                runOnUiThread { toast(if (path != null) "Saved to $path" else "Nothing to export") }
            }.start()
        })
        col.addView(top)
        historyList = vbox()
        col.addView(historyList)
        return col
    }

    private fun loadHistoryCacheQuiet() {
        Thread {
            val list = History.list(this)
            runOnUiThread {
                historyCache = list
                updateHealthMini(health)
            }
        }.start()
    }

    private fun loadHistory() {
        Thread {
            val list = History.list(this)
            runOnUiThread {
                historyCache = list
                renderHistory(list)
            }
        }.start()
    }

    private fun renderHistory(list: List<Session>) {
        historyList.removeAllViews()
        historyHeader.text = if (list.isEmpty()) "No sessions yet" else "${list.size} charging sessions"
        if (list.isEmpty()) {
            historyList.addView(
                text(
                    "Every charge from plug-in to unplug is saved here automatically (sessions longer than 1 minute).",
                    14f, Pal.DIM
                ).apply { setPadding(dp(18), dp(12), dp(18), dp(12)) }
            )
            return
        }
        renderMonthCard(list)
        renderChargerStats(list)
        val df = SimpleDateFormat("EEE d MMM · HH:mm", Locale.getDefault())
        val cols = split(historyList)
        for (s in list) {
            val c = card()
            val top = hbox()
            top.addView(text(df.format(Date(s.start)), 15f, Pal.TEXT, bold = true), lp(0, WRAP, 1f))
            top.addView(text(fmtDur(s.durationMs), 13f, Pal.GREEN, bold = true))
            c.addView(top)
            c.addView(
                text("${s.startPct}% → ${s.endPct}%  (+${s.gained}%)" + (if (s.name.isNotBlank()) "  ·  🔌 ${s.name}" else if (s.charger.isNotEmpty()) "  ·  ${s.charger}" else ""), 13f, Pal.MUTED),
                lp().apply { topMargin = dp(2) }
            )
            val r = hbox()
            stat(r, "Added", 15f).text = valU(fmtInt(s.mAh), "mAh")
            stat(r, "Energy", 15f).text = valU(fmt(s.wh, 1), "Wh")
            stat(r, "Peak", 15f).text = valU(fmt(s.peakW, 1), "W")
            stat(r, "Max temp", 15f).text = valU(fmt(s.maxTemp, 1), "°C")
            c.addView(r, lp().apply { topMargin = dp(8) })
            val kwh = Cost.wallKwh(s.wh, prefs)
            c.addView(
                text("≈ ${fmt(kwh, 3)} kWh from the wall · ${Cost.money(kwh, prefs)}", 12f, Pal.DIM),
                lp().apply { topMargin = dp(6) }
            )
            val est = Capacity.of(s, designMah(health), 30)
            if (!est.isNaN()) {
                c.addView(
                    text("Estimated full capacity from this charge ≈ ${fmtInt(est)} mAh", 12f, Pal.DIM),
                    lp().apply { topMargin = dp(6) }
                )
            } else if (s.fixedCurrent) {
                c.addView(
                    text("The phone reported the same current all the time, so mAh and energy are only rough here", 12f, Pal.DIM),
                    lp().apply { topMargin = dp(6) }
                )
            }
            val detail = vbox().apply { visibility = View.GONE }
            c.addView(detail)
            c.setOnClickListener {
                if (detail.visibility == View.VISIBLE) {
                    detail.visibility = View.GONE
                } else {
                    if (detail.childCount == 0) buildHistoryDetail(detail, s)
                    detail.visibility = View.VISIBLE
                }
            }
            cols.add(c)
        }
    }

    private fun buildHistoryDetail(box: LinearLayout, s: Session) {
        val ch = ChartView(this)
        ch.enabled.clear()
        ch.enabled.addAll(listOf("W", "C", "P"))
        ch.setData(s.pts)
        box.addView(ch, lp(MATCH, dp(200)).apply { topMargin = dp(10) })
        val legend = hbox().apply { gravity = Gravity.CENTER }
        for (k in listOf("W", "C", "P")) {
            val ser = ch.series.first { it.key == k }
            legend.addView(text("● ${ser.label}", 11f, ser.color), lp(WRAP, WRAP).apply { setMargins(dp(6), 0, dp(6), 0) })
        }
        box.addView(legend, lp().apply { topMargin = dp(4) })
        val btns = hbox()
        btns.addView(button("Export CSV") {
            Thread {
                val p = History.exportCsv(this, listOf(s))
                runOnUiThread { toast(if (p != null) "Saved to $p" else "Export failed") }
            }.start()
        }, lp(0, WRAP, 1f))
        val btns0 = hbox()
        btns0.addView(button("Set charger") {
            pickChargerName(s.name) { n ->
                s.name = n
                Thread { History.save(this, s); runOnUiThread { loadHistory() } }.start()
            }
        }, lp(0, WRAP, 1f))
        btns0.addView(button("Time / %") {
            ch.pctMode = !ch.pctMode
            ch.invalidate()
        }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        box.addView(btns0, lp().apply { topMargin = dp(10) })
        btns.addView(button("Delete") {
            AlertDialog.Builder(this)
                .setTitle("Delete this session?")
                .setPositiveButton("Delete") { _, _ ->
                    History.delete(this, s)
                    loadHistory()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        box.addView(btns, lp().apply { topMargin = dp(10) })
    }

    // ================= HEALTH =================

    private fun buildHealth(): View {
        val col = vbox().apply { setPadding(0, dp(4), 0, dp(16)) }
        healthBox = vbox()
        col.addView(healthBox)
        return col
    }

    private fun loadHealth() {
        Thread {
            val h = reader.readHealth()
            val hist = History.list(this)
            runOnUiThread {
                health = h
                historyCache = hist
                h["fg_asoc"]?.toDoubleOrNull()?.takeIf { it in 1.0..120.0 }?.let { prefs.logAsoc(it) }
                renderHealth(h, hist)
                updateHealthMini(h)
                applyProtectState()
                updateLive()
            }
        }.start()
    }

    private fun designMah(h: Map<String, String>): Double {
        if (prefs.designMah > 0) return prefs.designMah.toDouble()
        val model = modelDesignMah()
        if (model > 0) return model.toDouble()
        val d = h["charge_full_design"]?.toDoubleOrNull() ?: return Double.NaN
        return if (d > 100000) d / 1000.0 else if (d > 0) d else Double.NaN
    }

    /** Full capacity estimated from Android's charge counter (works without root). */
    private fun counterCapacity(h: Map<String, String>): Double {
        val cc = h["chargeCounter"]?.toDoubleOrNull() ?: return Double.NaN
        val p = h["pct"]?.toDoubleOrNull() ?: return Double.NaN
        if (p < 15) return Double.NaN
        val mah = if (cc > 100000) cc / 1000.0 else cc
        return mah / (p / 100.0)
    }

    private fun cycles(h: Map<String, String>): String =
        h["battery_cycle"]?.ifBlank { null } ?: h["androidCycles"] ?: "—"

    /** Capacity measured by integrating current over saved + live sessions (each ≥ 10 % gained). */
    class Measured(val mah: Double, val gained: Int, val sessions: Int, val fixedCurrent: Boolean = false) {
        val ready: Boolean get() = gained >= 30 && !mah.isNaN()
    }

    private fun measured(hist: List<Session>): Measured {
        val all = ArrayList<Session>()
        Monitor.session?.let { all.add(it) }
        all.addAll(hist)
        val r = Capacity.measure(all, designMah(health), prefs.battReplaced)
        return Measured(r.mah, r.gained, r.sessions, r.fixedCurrent)
    }

    /** Is the system charge-counter estimate believable for this battery? */
    private fun counterPlausible(h: Map<String, String>): Boolean {
        val cap = counterCapacity(h)
        val design = designMah(h)
        if (cap.isNaN() || design.isNaN()) return false
        val ratio = cap / design
        val cyc = cycles(h).toIntOrNull() ?: 0
        if (ratio > 1.12) return false
        if (ratio < 0.70 && cyc < 400) return false   // e.g. 53 % after 13 cycles – not real
        return true
    }

    private fun healthPct(h: Map<String, String>): Pair<Double, String> {
        val asoc = h["fg_asoc"]?.toDoubleOrNull()
        if (asoc != null && asoc in 1.0..120.0) return Pair(asoc, "Samsung fuel gauge (fg_asoc)")
        val full = h["charge_full"]?.toDoubleOrNull()
        val des = h["charge_full_design"]?.toDoubleOrNull()
        if (full != null && des != null && des > 0 && full != des) return Pair(full / des * 100, "charge_full ÷ design")
        val design = designMah(h)
        val m = measured(historyCache)
        if (m.ready && !design.isNaN()) {
            return Pair(m.mah / design * 100, "measured from ${m.sessions} charges (${m.gained}% total)" +
                if (prefs.battReplaced > 0) " since the new battery" else "")
        }
        if (counterPlausible(h)) {
            return Pair(counterCapacity(h) / design * 100, "system charge counter (estimate)")
        }
        if (m.fixedCurrent && !m.ready)
            return Pair(Double.NaN, "can't be measured – this phone reports the same current all the time")
        val need = if (m.gained > 0) " – ${m.gained}% of 30% collected" else ""
        return Pair(Double.NaN, "measuring… charge from below 40% to 100% once$need")
    }

    private fun updateHealthMini(h: Map<String, String>) {
        val (pct, src) = healthPct(h)
        val design = designMah(h)
        liveHealthPct.text = valU(fmt(pct, 0), "%")
        liveHealthSub.text = if (pct.isNaN()) src.replaceFirstChar { it.uppercase() } else "Real capacity ≈ ${fmtInt(design * pct / 100)} / ${fmtInt(design)} mAh"
        liveCycles.text = cycles(h)
        liveHealthBarBg.post {
            val w = if (pct.isNaN()) 0 else (liveHealthBarBg.width * (pct / 100.0).coerceIn(0.0, 1.0)).toInt()
            liveHealthBar.layoutParams = FrameLayout.LayoutParams(w, MATCH)
            liveHealthBar.background = roundBg(if (pct >= 80) Pal.GREEN else if (pct >= 70) Pal.AMBER else Pal.RED, 4f, null)
        }
    }

    private fun renderHealth(h: Map<String, String>, hist: List<Session>) {
        healthBox.removeAllViews()
        val cols = split(healthBox)
        val (pct, src) = healthPct(h)
        val design = designMah(h)

        val c = card()
        cardTitle(c, "Battery health", if (Root.available == true) "root" else "no root")
        c.addView(text(if (pct.isNaN()) "—" else valU(fmt(pct, 0), "%"), 44f, if (pct.isNaN() || pct >= 80) Pal.TEXT else Pal.AMBER, bold = true))
        c.addView(text("Source: $src", 12f, Pal.DIM))
        cols.add(c)

        val d = card()
        cardTitle(d, "Details")
        fun row(k: String, v: String) {
            val r = hbox().apply { setPadding(0, dp(7), 0, dp(7)) }
            r.addView(text(k, 14f, Pal.MUTED), lp(0, WRAP, 1f))
            r.addView(text(v, 14f, Pal.TEXT, bold = true))
            d.addView(r)
        }
        row("Cycle count", cycles(h))
        row("Design capacity", if (design.isNaN()) "set in Settings" else "${fmtInt(design)} mAh")
        if (!pct.isNaN()) row("Estimated real capacity", "${fmtInt(design * pct / 100)} mAh")
        h["chargeCounter"]?.toDoubleOrNull()?.let { cc ->
            row("Charge counter now", "${fmtInt(if (cc > 100000) cc / 1000.0 else cc)} mAh")
        }
        val capCc = counterCapacity(h)
        if (!capCc.isNaN()) row(
            "Reported by system (charge counter)",
            "≈ ${fmtInt(capCc)} mAh" + if (counterPlausible(h)) "" else " ⚠"
        )
        val m = measured(hist)
        row(
            "Measured from charging",
            when {
                m.ready -> "${fmtInt(m.mah)} mAh"
                m.gained > 0 -> "≈ ${fmtInt(m.mah)} mAh (${m.gained}/30%)"
                else -> "needs a ≥10% charge"
            }
        )
        val fullV = h["fg_full_voltage"]?.toDoubleOrNull()
        if (fullV != null && fullV > 0) row("Full charge voltage", "${fmt(if (fullV > 100) fullV / 1000 else fullV)} V")
        h["batt_full_capacity"]?.takeIf { it.isNotBlank() }?.let { row("Charge limit node", it) }
        row("Android health status", h["androidHealth"] ?: "—")
        row("Technology", h["technology"]?.ifBlank { null } ?: "—")
        row("Protect battery (85%)", when (h["protect"]?.trim()) { "1" -> "On"; "0" -> "Off"; else -> "—" })
        if (!simple) cols.add(d)

        if (Root.available != true && !counterCapacity(h).isNaN() && !counterPlausible(h)) {
            val warn = card()
            cardTitle(warn, "⚠ About the system value")
            warn.addView(
                text(
                    "This device's charge counter reports about ${fmtInt(counterCapacity(h))} mAh for a full battery, which " +
                        "isn't realistic with ${cycles(h)} cycles – many Samsung MediaTek tablets don't calibrate it. " +
                        "ChargeLog ignores it and measures capacity from real charging current instead. " +
                        "For the best result, charge once from below 40% to 100%.",
                    13f, Pal.MUTED
                )
            )
            if (!simple) cols.add(warn)
        }
        val note = card()
        if (Root.available == true) note.addView(
            text(
                "Why your old app showed 100%: charge_full and charge_full_design are both 4 500 000 µAh on this kernel, " +
                    "so dividing them always gives 100%. ChargeLog reads Samsung's fuel-gauge value (fg_asoc) instead, and " +
                    "also measures capacity from real charges (mAh added ÷ % gained).",
                13f, Pal.MUTED
            )
        )
        if (Root.available == true && !simple) cols.add(note)

        val raw = card()
        cardTitle(raw, "Diagnostics")
        val out = text("", 11f, Pal.MUTED).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            visibility = View.GONE
        }
        val btns = hbox()
        btns.addView(button("Show raw sysfs") {
            out.visibility = View.VISIBLE
            out.text = "Reading…"
            Thread {
                val dump = reader.rawDump()
                runOnUiThread { out.text = dump }
            }.start()
        }, lp(0, WRAP, 1f))
        btns.addView(button("Copy") {
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("ChargeLog sysfs", out.text))
            toast("Copied")
        }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        raw.addView(btns)
        if (Root.available == false) {
            raw.addView(button("Retry root access") {
                Root.reset()
                loadHealth()
            }, lp().apply { topMargin = dp(8) })
        }
        raw.addView(out, lp().apply { topMargin = dp(10) })
        if (!simple) cols.add(raw)
        cols.add(trendCard(h, hist))
    }

    private fun setProtect(on: Boolean) {
        Thread {
            val ok = BatteryReader.setProtectBattery(on)
            runOnUiThread {
                toast(if (ok) "Protect battery ${if (on) "on" else "off"}" else "Needs root")
                for (sw in protectSwitches) {
                    sw.setOnCheckedChangeListener(null)
                    sw.isChecked = on && ok
                    sw.setOnCheckedChangeListener { _, b -> setProtect(b) }
                }
            }
        }.start()
    }

    // ================= SETTINGS =================

    private fun buildSettings(): View {
        val col = vbox().apply { setPadding(0, dp(4), 0, dp(16)) }
        val cols = Split(vbox(), null)   // cards are built here, then shown on their own pages

        val mon = card()
        cardTitle(mon, "Monitoring")
        switchRow(mon, "Auto-start on plug-in", "Runs quietly in the background and starts a session when you plug in. Also starts after reboot.", prefs.autoStart) {
            prefs.autoStart = it
            if (it && !Monitor.running) MonitorService.start(this, "settings")
        }
        divider(mon)
        cycleRow(mon, "Refresh rate", "While charging", listOf(500, 1000, 2000, 5000), { prefs.intervalMs },
            { if (it < 1000) "${it / 1000.0} s" else "${it / 1000} s" }) { prefs.intervalMs = it }
        divider(mon)
        switchRow(mon, "Smooth power reading", "Averages the big watts number", prefs.smoothing) { prefs.smoothing = it }
        divider(mon)
        switchRow(mon, "Invert current sign", "Use if charging shows negative values", prefs.invertCurrent) {
            prefs.invertCurrent = it
        }
        divider(mon)
        cycleRow(mon, "Current unit", "Auto works for most devices; change if amps look 1000× off",
            listOf(0, 1, 2), { prefs.currentUnit }, { listOf("Auto", "mA", "µA")[it] }) { prefs.currentUnit = it }
        cols.add(mon)

        val al = card()
        cardTitle(al, "Alerts")
        switchRow(al, "Battery temperature alert", null, prefs.tempAlert) { prefs.tempAlert = it }
        cycleRow(al, "Temperature limit", null, (36..46).toList(), { prefs.tempLimit }, { "$it °C" }) {
            prefs.tempLimit = it
        }
        divider(al)
        switchRow(al, "Target % alert", "Notify so you can unplug", prefs.targetAlert) { prefs.targetAlert = it }
        cycleRow(al, "Target", null, listOf(60, 65, 70, 75, 80, 85, 90, 95, 100), { prefs.targetPct }, { "$it%" }) {
            prefs.targetPct = it
        }
        divider(al)
        switchRow(al, "Alert when full", null, prefs.fullAlert) { prefs.fullAlert = it }
        divider(al)
        switchRow(al, "Cable / port problems", "Alert when the charger keeps disconnecting", prefs.cableAlert) { prefs.cableAlert = it }
        switchRow(al, "Slower-than-usual charger", "Alert when a named charger is much slower than its history", prefs.slowAlert) {
            prefs.slowAlert = it
        }
        switchRow(al, "Weekly report", "Sunday evening summary notification", prefs.weeklyReport) { prefs.weeklyReport = it }
        cols.add(al)


        // ---- charge control (root) ----
        val cc = card()
        cardTitle(cc, "Charge control", if (Root.available == true) "root ✓" else "needs root")
        if (Root.available != true) {
            cc.addView(text(
                "Needs root to pause charging. Without root, use Samsung's own option: Settings → Battery → Battery protection (85% / 80–95% on One UI 6+).",
                13f, Pal.MUTED
            ), lp().apply { bottomMargin = dp(6) })
        }
        switchRow(cc, "Custom charge limit", "Stop charging at a level you choose", prefs.limitOn) { prefs.limitOn = it }
        cycleRow(cc, "Stop at", null, listOf(50, 55, 60, 65, 70, 75, 80, 85, 90, 95), { prefs.limitPct }, { "$it%" }) {
            prefs.limitPct = it
        }
        cycleRow(cc, "Resume below", "Charging restarts when it drops this far", listOf(2, 3, 5, 10, 15), { prefs.limitGap },
            { "−$it%" }) { prefs.limitGap = it }
        cc.addView(text("Smart overnight charging (fast → slow → pause → full by your alarm) is in the 🌙 Night tab.", 12.5f, Pal.GREEN).apply {
            setPadding(0, dp(8), 0, dp(4))
            setOnClickListener { selectTab(3) }
        })
        cc.addView(button("Test charge control") {
            toast("Pausing charging for 6 seconds…")
            Thread {
                val r = try { ChargeControl.test(reader) } catch (e: Exception) { "Test failed: ${e.message}" }
                runOnUiThread { AlertDialog.Builder(this).setTitle("Charge control test").setMessage(r).setPositiveButton("OK", null).show() }
            }.start()
        }, lp().apply { topMargin = dp(8) })
        cc.addView(text(
            "Safety: charging is always re-enabled when you unplug, turn these options off, stop monitoring or reboot.",
            11.5f, Pal.DIM
        ), lp().apply { topMargin = dp(8) })
        cols.add(cc)

        // ---- electricity cost ----
        val el = card()
        cardTitle(el, "Electricity cost")
        val priceRow = hbox().apply { setPadding(0, dp(10), 0, dp(10)) }
        priceRow.addView(text("Price per kWh", 15f), lp(0, WRAP, 1f))
        val priceTv = text("${prefs.currency}${prefs.pricePerKwh}", 15f, Pal.GREEN, bold = true).apply {
            background = roundBg(Pal.GREEN_DARK, 14f, null)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        priceRow.addView(priceTv)
        priceRow.setOnClickListener {
            val et = android.widget.EditText(this).apply {
                setText(prefs.pricePerKwh.toString())
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            }
            val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(et) }
            AlertDialog.Builder(this).setTitle("Price per kWh (${prefs.currency})").setView(box)
                .setPositiveButton("Save") { _, _ ->
                    et.text.toString().replace(',', '.').toFloatOrNull()?.takeIf { it in 0f..10f }?.let {
                        prefs.pricePerKwh = it
                        priceTv.text = "${prefs.currency}$it"
                    }
                }
                .setNegativeButton("Cancel", null).show()
        }
        el.addView(priceRow)
        cycleRow(el, "Currency", null, listOf(0, 1, 2, 3), { listOf("£", "€", "$", "zł").indexOf(prefs.currency).coerceAtLeast(0) },
            { listOf("£", "€", "$", "zł")[it] }) {
            prefs.currency = listOf("£", "€", "$", "zł")[it]
            priceTv.text = "${prefs.currency}${prefs.pricePerKwh}"
        }
        cycleRow(el, "Charger efficiency", "Energy lost in the charger and cable", listOf(70, 75, 80, 85, 90, 95), { prefs.chargerEff },
            { "$it%" }) { prefs.chargerEff = it }
        cols.add(el)

        val bat = card()
        cardTitle(bat, "Battery")
        protectSwitches.add(
            switchRow(bat, "Protect battery", "Samsung's 85% charge limit (needs root)", false) { on -> setProtect(on) }
        )
        divider(bat)
        val auto = modelDesignMah()
        cycleRow(bat, "Design capacity", "Used for health without root",
            listOf(0, 3000, 4000, 4300, 4500, 5000, 5100, 6000, 7040, 8000, 10090), { prefs.designMah },
            { if (it == 0) (if (auto > 0) "Auto · $auto mAh" else "Auto") else "$it mAh" }) {
            prefs.designMah = it
            loadHealth()
        }
        divider(bat)
        switchRow(bat, "Keep screen on", "While ChargeLog is open", prefs.keepScreenOn) {
            prefs.keepScreenOn = it; applyScreenOn()
        }
        cols.add(bat)

        val ap = card()
        cardTitle(ap, "Appearance")
        switchRow(ap, "Swipe between tabs", "Swipe left / right to change tab; swipe right on a settings page to go back", prefs.swipeTabs) { prefs.swipeTabs = it }
        cycleRow(ap, "Theme", "Dark is AMOLED black", listOf(0, 1, 2), { prefs.themeMode },
            { listOf("System", "Dark", "Light")[it] }) {
            prefs.themeMode = it
            window.decorView.post { rebuildUi() }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            divider(ap)
            switchRow(ap, "Material You colours", "Accent colours from your wallpaper", prefs.dynamicColor) {
                prefs.dynamicColor = it
                window.decorView.post { rebuildUi() }
            }
        }
        cols.add(ap)

        val ov = card()
        cardTitle(ov, "Floating overlay")
        switchRow(ov, "Floating overlay", "Live watts bubble over other apps", prefs.overlay) { on -> setOverlayOn(on) }
        ov.addView(button("Customise overlay ›", filled = true) { selectTab(5) }, lp().apply { topMargin = dp(4); bottomMargin = dp(6) })
        switchRow(ov, "Overlay only while charging", null, prefs.overlayOnlyCharging) { prefs.overlayOnlyCharging = it }
        overlayStatusTv = text("", 12f, Pal.DIM).apply { setPadding(0, dp(2), 0, dp(6)) }
        ov.addView(overlayStatusTv)
        ov.addView(button("Test overlay") {
            val err = Overlay.test(this)
            if (err == null) toast("Test bubble shown for 6 s – go to your home screen to see it")
            else AlertDialog.Builder(this).setTitle("Overlay failed").setMessage(err).setPositiveButton("OK", null).show()
        }, lp().apply { bottomMargin = dp(6) })
        cols.add(ov)

        val wt = card()
        cardTitle(wt, "Widget & quick tile")
        wt.addView(text(
            "Widget: long-press your home screen → Widgets → ChargeLog.\n" +
                "Quick Settings tile: swipe down → edit (✎) → drag ChargeLog in. Tap the tile to start/stop monitoring, long-press to open the app.",
            13f, Pal.MUTED
        ), lp().apply { topMargin = dp(4) })
        cols.add(wt)

        // ---- widget look ----
        val wl = card()
        cardTitle(wl, "Widget look", "applies to every ChargeLog widget")
        val preview = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
        val previewBox = android.widget.FrameLayout(this).apply {
            background = roundBg(if (android.graphics.Color.luminance(Pal.BG) < 0.5f) 0xFF3A4450.toInt() else 0xFFB9C6D3.toInt(), 18f, null)   // stands in for a wallpaper
            setPadding(dp(14), dp(14), dp(14), dp(14))
            addView(preview, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
        }
        wl.addView(previewBox, lp(MATCH, dp(150)).apply { topMargin = dp(4); bottomMargin = dp(8) })
        fun redraw() {
            val square = prefs.wgStyle == 1 || prefs.wgShape == 3
            val wDp = if (square) 130 else 250; val hDp = if (square) 130 else if (prefs.wgStyle == 2) 120 else 80
            val d = resources.displayMetrics.density
            preview.setImageBitmap(WidgetArt.render(prefs, WidgetArt.data(Monitor.last, Monitor.smoothW, prefs) ?: WidgetArt.demo(),
                (wDp * d).toInt(), (hDp * d).toInt(), d))
            ChargeWidget.push(this, Monitor.last, Monitor.smoothW, true)
        }
        cycleRow(wl, "Style", "Bar, ring (battery % around, watts inside), tiles or a single line", WidgetArt.STYLES, { prefs.wgStyle }, { WidgetArt.styleName(it) }) { prefs.wgStyle = it; redraw() }
        cycleRow(wl, "Background", null, WidgetArt.BGS, { prefs.wgBg }, { WidgetArt.bgName(it) }) { prefs.wgBg = it; redraw() }
        cycleRow(wl, "Colour", "Used when Background is Colour", WidgetArt.COLOURS.indices.toList(), { prefs.wgColour }, { WidgetArt.COLOUR_NAMES[it] }) { prefs.wgColour = it; redraw() }
        cycleRow(wl, "Opacity", "How solid the background is", listOf(20, 40, 60, 70, 80, 90, 100), { prefs.wgAlpha }, { "$it%" }) { prefs.wgAlpha = it; redraw() }
        cycleRow(wl, "Shape", "Circle suits the Ring style on a square widget", WidgetArt.SHAPES, { prefs.wgShape }, { WidgetArt.shapeName(it) }) { prefs.wgShape = it; redraw() }
        divider(wl)
        wl.addView(text("SHOW", 11f, Pal.DIM).apply { letterSpacing = 0.12f; setPadding(0, dp(8), 0, 0) })
        switchRow(wl, "Watts", null, prefs.wgWatts) { prefs.wgWatts = it; redraw() }
        switchRow(wl, "Battery %", null, prefs.wgPct) { prefs.wgPct = it; redraw() }
        switchRow(wl, "Battery temperature", null, prefs.wgTemp) { prefs.wgTemp = it; redraw() }
        switchRow(wl, "CPU temperature", null, prefs.wgCpu) { prefs.wgCpu = it; redraw() }
        switchRow(wl, "Current (A)", null, prefs.wgAmps) { prefs.wgAmps = it; redraw() }
        switchRow(wl, "Voltage", null, prefs.wgVolts) { prefs.wgVolts = it; redraw() }
        switchRow(wl, "Headphones", "Needs Headphones turned on", prefs.wgHead) { prefs.wgHead = it; redraw() }
        switchRow(wl, "Status", "Charging, full in…, on battery", prefs.wgStatus) { prefs.wgStatus = it; redraw() }
        wl.addView(text("Tip: resize the widget on your home screen – make it square for the ring.", 12f, Pal.DIM), lp().apply { topMargin = dp(6) })
        redraw()
        cols.add(wl)

        val ch = card()
        cardTitle(ch, "Chargers")
        switchRow(ch, "Remember last charger", "New sessions get the charger name you used last", prefs.rememberCharger) {
            prefs.rememberCharger = it
        }
        cols.add(ch)

        val data = card()
        cardTitle(data, "Backup & data")
        data.addView(button("Backup to Downloads") {
            Thread {
                val p = Backup.export(this)
                runOnUiThread { toast(if (p != null) "Saved to $p" else "Backup failed") }
            }.start()
        })
        data.addView(button("Restore from backup file") {
            try {
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_RESTORE
                )
            } catch (_: Exception) {
                toast("No file picker available")
            }
        }, lp().apply { topMargin = dp(8) })
        data.addView(button("Reset battery drain stats") {
            Drain.clearSaved(this)
            updateLive()
            toast("Drain stats reset")
        }, lp().apply { topMargin = dp(8) })
        cols.add(data)

        val up = card()
        cardTitle(up, "App updates", "installed ${Updater.currentName(this)}")
        updateStatusTv = text("", 12f, Pal.DIM).apply { setPadding(0, 0, 0, dp(6)) }
        up.addView(updateStatusTv)
        val urlRow = vbox().apply { setPadding(0, dp(8), 0, dp(8)) }
        urlRow.addView(text("Update address", 15f))
        updateUrlTv = text("", 12f, Pal.GREEN)
        urlRow.addView(updateUrlTv)
        urlRow.setOnClickListener { editUpdateUrl() }
        up.addView(urlRow)
        divider(up)
        switchRow(up, "Check automatically", "Every 12 hours in the background", prefs.updateAuto) { prefs.updateAuto = it }
        switchRow(up, "Install automatically (root)", "Rooted phones update silently; others get a notification", prefs.updateAutoInstall) {
            prefs.updateAutoInstall = it
        }
        up.addView(button("Check for updates now") { checkForUpdate() }, lp().apply { topMargin = dp(8) })
        up.addView(button("What's new · version history") { showReleases("📜 Version history", changelog()) }, lp().apply { topMargin = dp(8) })
        cols.add(up)
        refreshUpdateStatus()

        val nt = card()
        cardTitle(nt, "Notifications")
        nt.addView(text(
            "Android needs a notification while ChargeLog runs in the background, but you can switch it off – monitoring keeps running.",
            13f, Pal.MUTED
        ))
        fun channel(id: String) {
            try {
                startActivity(
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, id)
                )
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
        }
        // Android lets only the user switch a notification category off, so each switch shows the real state
        // and opens that category's Android page; coming back updates the switch.
        chanSwitches.clear()
        for ((id, title, sub) in listOf(
            Triple("idle", "'Waiting for charger' notification", "Shown while on battery"),
            Triple("live", "'Live charging' notification", "Watts, % and time to full while charging"),
        )) {
            lateinit var sw: Switch
            sw = switchRow(nt, title, "$sub · opens Android's setting", channelOn(id)) { want ->
                if (chanSync) return@switchRow
                if (want != channelOn(id)) channel(id)
                chanSync = true; sw.isChecked = channelOn(id); chanSync = false
            }
            chanSwitches[id] = sw
        }
        divider(nt)
        nt.addView(text(
            "'ChargeLog is displaying over other apps' comes from Android itself (shown for any app with an overlay or status bar text). " +
                "To hide it: long-press it in the notification shade → turn it off. Or use the button:",
            13f, Pal.MUTED
        ), lp().apply { topMargin = dp(10) })
        nt.addView(button("Open Android System notifications") {
            try {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, "android"))
                toast("Find 'Apps displaying over other apps' (or ChargeLog) and turn it off")
            } catch (_: Exception) {
                toast("Long-press the notification in the shade and turn it off")
            }
        }, lp().apply { topMargin = dp(8) })
        cols.add(nt)

        val sys = card()
        cardTitle(sys, "System")
        sys.addView(text(
            "Samsung can stop background apps. Allow ChargeLog to run unrestricted so auto-start keeps working.",
            13f, Pal.MUTED
        ))
        sys.addView(button("Allow background running") { askIgnoreBatteryOpt() }, lp().apply { topMargin = dp(10) })
        sys.addView(button("Notification settings") {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }, lp().apply { topMargin = dp(8) })
        cols.add(sys)

        val lg = card()
        cardTitle(lg, "Logs", "for bug reports")
        switchRow(lg, "Keep a diagnostic log", "Records what the app does (plug / unplug, notifications, errors). Stays on this phone until you share it.", prefs.logOn) {
            prefs.logOn = it; AppLog.enabled = it
            if (it) AppLog.i("App", "log switched on")
        }
        lg.addView(button("View logs", filled = true) { showLogs() }, lp().apply { topMargin = dp(6) })
        lg.addView(button("Share logs") { shareLogs() }, lp().apply { topMargin = dp(8) })
        lg.addView(button("Send anonymous report") { confirmReport() }, lp().apply { topMargin = dp(8) })
        lg.addView(reportIdLine())
        lg.addView(text("Sends the log and battery diagnostics to the developer. Bluetooth device names and your phone's name are removed. Nothing is sent unless you tap Send.", 12f, Pal.DIM), lp().apply { topMargin = dp(6) })
        lg.addView(button("Clear logs") {
            AppLog.clear(); AppLog.i("App", "log cleared"); toast("Logs cleared")
        }, lp().apply { topMargin = dp(8) })
        switchRow(lg, "Count me in usage stats", "Sends app version, Android version and phone model once after installing and once after each update – nothing else.", prefs.statsChoice == 1) {
            prefs.statsChoice = if (it) 1 else 2
            if (it) sendStats("update")
        }
        cols.add(lg)

        fun group(title: String, vararg rows: Triple<String, String, () -> Unit>) {
            val g = card()
            cardTitle(g, title)
            for ((k, r) in rows.withIndex()) {
                if (k > 0) divider(g)
                val row = hbox().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(10), 0, dp(10))
                    isClickable = true
                    setOnClickListener { r.third() }
                }
                val texts = vbox()
                texts.addView(text(r.first, 15.5f, Pal.TEXT))
                texts.addView(text(r.second, 12f, Pal.DIM))
                row.addView(texts, lp(0, WRAP, 1f))
                row.addView(text("›", 22f, Pal.DIM).apply { setPadding(dp(10), 0, dp(2), 0) })
                g.addView(row)
            }
            col.addView(g)
        }
        sectionCards.clear()
        fun sec(t: String, sub: String, vararg cards: View): Triple<String, String, () -> Unit> {
            sectionCards[t] = cards.toList()
            return Triple(t, sub, { openSection(t, cards.toList()) })
        }
        // ---- permissions & setup: every permission in one place, with why it's needed ----
        val su = card()
        cardTitle(su, "Permissions & setup", "what ChargeLog needs, and why")
        setupBox = vbox()
        su.addView(setupBox)
        refreshSetup()
        val missing = setupItems().count { !it.ok && !it.optional }
        modeCard(col)
        group("Setup",
            sec("✅  Permissions & setup", if (missing == 0) "All set ✓" else "$missing need attention – tap to fix", su))
        val ma = card()
        cardTitle(ma, "More apps", "free, by the same developer")
        appsBox = vbox()
        ma.addView(appsBox)
        refreshApps(check = false)
        val maSec = sec("📱  More apps", "Watch9, Vacuum, Polperro 30L – info, install and update", ma)
        // GitHub is asked only once the page is opened
        val maRow = Triple(maSec.first, maSec.second, { maSec.third(); if (!appsChecked) refreshApps(check = false, silent = true) })
        val help = sec("❓  Help & troubleshooting", "Common problems, logs, installing, ADB commands", *helpCards())
        if (simple) {
            group("Settings",
                sec("🔔  Alerts & notifications", "Temperature, target %, full, cable problems, weekly report", al, nt),
                sec("🧩  Widget & quick tile", "Widget look – style, background, shape, values · Quick Settings tile", wl, wt),
                Triple("🎧  Headphones", "AirPods, Beats and other Bluetooth headphones", { selectTab(7) }),
                sec("🎨  Appearance", "Theme, Material You colours", ap),
                sec("⬆  App updates", "Installed ${Updater.currentName(this)}", up))
            group("About", help, maRow)
        } else {
            group("Charging & battery",
                sec("⚡  Monitoring & battery", "Auto-start, refresh rate, current unit, design capacity", mon, bat),
                sec("🔔  Alerts & notifications", "Temperature, target %, full, cable problems, weekly report", al, nt),
                sec("🔌  Chargers & electricity cost", "Remember charger, currency, charger efficiency", ch, el),
                sec("🔒  Charge control", if (Root.available == true) "Charge limit and more (root ✓)" else "Charge limit and more (needs root)", cc))
            group("Display",
                Triple("📶  Status bar text", "What it shows, icons, position", { selectTab(6) }),
                sec("🫧  Floating overlay", "Watts bubble over other apps – on/off, look, test", ov),
                sec("🧩  Widget & quick tile", "Widget look – style, background, shape, values · Quick Settings tile", wl, wt),
                Triple("🎧  Headphones", "AirPods, Beats and other Bluetooth headphones", { selectTab(7) }),
                sec("🎨  Appearance", "Theme, Material You colours", ap))
            group("App",
                sec("💾  Backup & data", "Backup, restore, reset drain stats", data),
                sec("⬆  App updates", "Installed ${Updater.currentName(this)}", up),
                sec("⚙  System", "Background running, notification settings, logs", sys, lg))
            group("About", help, maRow)
        }

        // ---- this device ----
        val dv = card()
        cardTitle(dv, "This device", "tap to copy")
        val info = deviceInfo()
        for ((k, v) in info) {
            val row = hbox().apply { setPadding(0, dp(5), 0, dp(5)) }
            row.addView(text(k, 13.5f, Pal.DIM), lp(0, WRAP, 0.9f))
            row.addView(text(v, 13.5f, Pal.TEXT).apply { gravity = Gravity.END }, lp(0, WRAP, 1.6f))
            dv.addView(row)
        }
        dv.setOnClickListener {
            val txt = "ChargeLog ${appVersion()}\n" + info.joinToString("\n") { "${it.first}: ${it.second}" }
            getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("ChargeLog device info", txt))
            toast("Device info copied")
        }
        if (!simple) col.addView(dv)

        col.addView(text("ChargeLog ${appVersion()}", 11f, Pal.DIM).apply {
            gravity = Gravity.CENTER
        }, lp().apply { topMargin = dp(10) })
        return col
    }

    /** Log text with a header describing the phone, ready to paste into a bug report. */
    private fun logReport(maxChars: Int): String {
        val head = "ChargeLog ${appVersion()} log\n" + deviceInfo().joinToString("\n") { "${it.first}: ${it.second}" } + "\n\n"
        val body = AppLog.read()
        return head + (if (body.length > maxChars) "…\n" + body.takeLast(maxChars) else body.ifEmpty { "(log is empty)" })
    }

    private fun showLogs() {
        AppLog.i("App", "logs viewed")
        val tv = TextView(this).apply {
            text = logReport(60_000)
            textSize = 10.5f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val sv = ScrollView(this).apply { addView(tv) }
        sv.post { sv.fullScroll(View.FOCUS_DOWN) }
        android.app.AlertDialog.Builder(this)
            .setTitle("Logs · ${AppLog.size() / 1024} KB")
            .setView(sv)
            .setPositiveButton("Share") { _, _ -> shareLogs() }
            .setNeutralButton("Copy") { _, _ ->
                getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("ChargeLog log", logReport(200_000)))
                toast("Logs copied")
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // ---- anonymous report: posted into the developer's Google Form (write-only, no account needed) ----
    private val reportUrl = "https://docs.google.com/forms/d/e/1FAIpQLSfqzmJHTIYeGV7sqeWqtr2ay630e-j_ALnFrYLDyXSKgvWRew/formResponse"
    private val reportField = "entry.1443410561"

    /** Log + diagnostics with names removed: Bluetooth devices become "device 1, 2…", the phone's own name is left out. */
    private fun anonymousReport(rawDump: String, rid: String): String {
        val names = LinkedHashSet<String>()
        try { names.addAll(Headsets.connectedNames) } catch (_: Exception) {}
        try {
            getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.bondedDevices?.forEach { d -> d.name?.let { names.add(it) } }
        } catch (_: Exception) {}
        try { Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME)?.let { names.add(it) } } catch (_: Exception) {}
        val info = deviceInfo().filter { it.first != "Device" }
        var body = "ChargeLog ${appVersion()} · report ID $rid · phone ${prefs.reportId}\n" +
            info.joinToString("\n") { "${it.first}: ${it.second}" } + "\n\n--- log ---\n" +
            AppLog.read().lines().takeLast(300).joinToString("\n") +
            "\n\n--- battery diagnostics ---\n" + rawDump
        val keep = setOf(android.os.Build.MODEL, android.os.Build.DEVICE, android.os.Build.PRODUCT, android.os.Build.BRAND, android.os.Build.MANUFACTURER).map { it.lowercase() }
        names.filter { it.length >= 3 && it.lowercase() !in keep }.sortedByDescending { it.length }.forEachIndexed { i, n -> body = body.replace(n, "device ${i + 1}") }
        return body.take(45_000)   // a Google Sheet cell holds up to 50 000 characters
    }

    private val reportIdViews = ArrayList<TextView>()

    /** "Last report: 927A00FA (tap to copy)" under the Send report buttons. */
    private fun reportIdLine(): TextView = text("", 12f, Pal.DIM).apply {
        setPadding(0, dp(6), 0, 0)
        setOnClickListener { prefs.lastReportId.takeIf { it.isNotEmpty() }?.let { copy("Report ID", it) } }
        reportIdViews.add(this)
        refreshReportId()
    }

    private fun refreshReportId() {
        val id = prefs.lastReportId
        for (v in reportIdViews) {
            if (!v.isAttachedToWindow && v.parent == null) continue
            v.text = if (id.isEmpty()) "" else "Last report ID: $id  (tap to copy)"
            v.visibility = if (id.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun confirmReport() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Send anonymous report?")
            .setMessage("Sends the latest log lines and battery diagnostics (phone model, Android version, battery readings) to the ChargeLog developer.\n\nBluetooth device names and your phone's name are replaced. No account, email or location is sent.")
            .setPositiveButton("Send") { _, _ -> sendReport() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun sendReport() {
        toast("Preparing report…")
        Thread {
            val dump = try { reader.rawDump() } catch (e: Exception) { "diagnostics failed: ${e.message}" }
            // a new ID for every report, so it can be quoted (e.g. "my report 927A00FA")
            val rid = String.format("%08X", java.security.SecureRandom().nextInt())
            val text = anonymousReport(dump, rid)
            val ok = try {
                val c = java.net.URL(reportUrl).openConnection() as java.net.HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15_000; c.readTimeout = 20_000
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                c.outputStream.use { it.write("$reportField=${java.net.URLEncoder.encode(text, "UTF-8")}".toByteArray()) }
                val code = c.responseCode
                c.disconnect()
                code in 200..399
            } catch (e: Exception) { AppLog.w("Report", "send failed: ${e.message}"); false }
            AppLog.i("Report", if (ok) "anonymous report $rid sent (${text.length / 1024} KB)" else "anonymous report $rid not sent")
            runOnUiThread {
                if (!ok) { toast("Couldn't send – check the internet connection"); return@runOnUiThread }
                prefs.lastReportId = rid
                refreshReportId()
                android.app.AlertDialog.Builder(this)
                    .setTitle("Report sent – thank you!")
                    .setMessage("Report ID: $rid\n\nMention this ID when you describe the problem (e.g. on GitHub), so the right report can be found.")
                    .setPositiveButton("Copy ID") { _, _ -> copy("Report ID", rid) }
                    .setNegativeButton("Close", null)
                    .show()
            }
        }.start()
    }

    private fun shareLogs() {
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "ChargeLog ${appVersion()} log")
                putExtra(Intent.EXTRA_TEXT, logReport(200_000))
            }, "Share logs"))
        } catch (e: Exception) { toast("Couldn't share: ${e.message}") }
    }

    private val chanSwitches = HashMap<String, Switch>()
    private var chanSync = false

    private fun channelOn(id: String): Boolean = try {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.areNotificationsEnabled() && (nm.getNotificationChannel(id)?.importance ?: 1) != android.app.NotificationManager.IMPORTANCE_NONE
    } catch (_: Exception) { true }

    /** after returning from Android's notification settings */
    private fun refreshChannelSwitches() {
        chanSync = true
        for ((id, sw) in chanSwitches) sw.isChecked = channelOn(id)
        chanSync = false
    }

    /** AirPods' broadcast reaches ChargeLog in the background only with Location "Allow all the time" (Android rule). */
    private fun allowBackgroundLocation() {
        if (!AirPods.hasLocation(this)) { requestAirPodsPermission(); return }
        if (AirPods.hasBackgroundLocation(this)) { toast("Already allowed ✓"); return }
        android.app.AlertDialog.Builder(this)
            .setTitle("AirPods in the background")
            .setMessage("Android only passes the AirPods' battery broadcast to an app in the background if its Location permission is \"Allow all the time\". ChargeLog never reads or stores your location.\n\nNext: choose \"Allow all the time\".")
            .setPositiveButton("Continue") { _, _ ->
                // Android 11+ opens the app's Location page with "Allow all the time" for this request
                try { requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 77) }
                catch (_: Exception) {
                    try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
                }
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    /** Simple / Advanced switch at the top of Settings. */
    private fun modeCard(col: LinearLayout) {
        val c = card()
        val row = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        val texts = vbox()
        texts.addView(text(if (simple) "Simple mode" else "Advanced mode", 16f, Pal.TEXT, bold = true))
        texts.addView(text(
            if (simple) "Only the main screens and settings. Turn Advanced on for graphs, details, status bar text, overlay, charge control, logs and more."
            else "Everything is shown. Turn it off for a simpler app – hidden settings keep working as they are.",
            12f, Pal.DIM), lp().apply { topMargin = dp(2) })
        row.addView(texts, lp(0, WRAP, 1f))
        val sw = styledSwitch().apply { isChecked = !simple }
        sw.setOnCheckedChangeListener { _, on ->
            prefs.uiMode = if (on) 1 else 0
            AppLog.i("App", "settings mode: ${if (on) "Advanced" else "Simple"}")
            lastSection = null
            col.post { rebuildUi(); selectTab(4) }
        }
        texts.setOnClickListener { sw.toggle() }
        row.addView(text("Advanced", 13f, Pal.MUTED).apply { setPadding(dp(10), 0, dp(6), 0) })
        row.addView(sw)
        c.addView(row)
        col.addView(c)
    }

    // ---- Help & troubleshooting (Settings → About) ----
    private class HelpItem(val q: String, val a: String, val cmds: List<String> = emptyList(), val actions: List<Pair<String, () -> Unit>> = emptyList())

    private fun goSection(t: String) { sectionCards[t]?.let { openSection(t, it) } }

    private fun openAppInfo() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
        } catch (_: Exception) { toast("Open Android Settings → Apps → ChargeLog") }
    }

    private fun copy(label: String, t: String) {
        getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(android.content.ClipData.newPlainText(label, t))
        toast("Copied")
    }

    /** A tappable code line: monospace, copies itself. */
    private fun codeLine(cmd: String): View = text(cmd, 12.5f, Pal.TEXT).apply {
        typeface = android.graphics.Typeface.MONOSPACE
        background = roundBg(Pal.TRACK, 8f, null)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setTextIsSelectable(false)
        setOnClickListener { copy("ADB command", cmd) }
    }

    /** An expandable question with its answer, commands and buttons. */
    private fun helpBlock(parent: LinearLayout, it: HelpItem) {
        val head = hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
        }
        val arrow = text("▸", 16f, Pal.DIM).apply { setPadding(0, 0, dp(10), 0) }
        head.addView(arrow)
        head.addView(text(it.q, 15f, Pal.TEXT), lp(0, WRAP, 1f))
        val body = vbox().apply { visibility = View.GONE; setPadding(dp(22), 0, 0, dp(10)) }
        body.addView(text(it.a, 13f, Pal.MUTED))
        for (c in it.cmds) body.addView(codeLine(c), lp().apply { topMargin = dp(6) })
        for ((label, act) in it.actions) body.addView(button(label) { act() }, lp().apply { topMargin = dp(8) })
        head.setOnClickListener {
            val open = body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            arrow.text = if (open) "▾" else "▸"
        }
        parent.addView(head)
        parent.addView(body)
    }

    private fun helpCards(): Array<View> {
        val pkg = packageName
        val setup = "✅  Permissions & setup"
        val common = listOf(
            HelpItem("Monitoring stops, or the notification stops updating",
                "Android closed ChargeLog in the background. Open Permissions & setup and allow everything without a ✓ – most importantly Battery: Unrestricted.\n\n" +
                    "Samsung: also check Settings → Battery → Background usage limits, and make sure ChargeLog isn't in Sleeping or Deep sleeping apps (add it to Never sleeping apps).\n\n" +
                    "If the notification is stuck, check that the \"Live\" notification category of ChargeLog isn't turned off.",
                actions = listOf("Open Permissions & setup" to { goSection(setup) }, "Open App info" to { openAppInfo() })),
            HelpItem("Watts show 0.00, or amps look 1000× too big or too small",
                "Phones report current in different units. Settings → Monitoring & battery → Current unit: try µA or mA instead of Auto.\n\n" +
                    "If charging shows a minus sign, switch on Invert current sign there.\n\n" +
                    "Still wrong? Send an anonymous report (below) while charging – it includes the raw battery values, so it can be fixed for your phone.",
                actions = listOf("Open Monitoring & battery" to { goSection("⚡  Monitoring & battery") })),
            HelpItem("Battery health says \"not reported\" or 100 %",
                "Many phones don't tell apps the real health, or always say 100 %. ChargeLog measures it from your own charges: after about 30 % of charging in one go (for example 40 → 70 %), the Health tab shows the real capacity. Charge without heavy use for the most accurate result.\n\n" +
                    "Replaced the battery? Tap \"I replaced the battery\" under Capacity trend in Health, so only charges with the new battery count."),
            HelpItem("AirPods battery doesn't show, or shows an old value",
                "• Bluetooth must be on, and the AirPods near the phone. The case reports only while it's open.\n" +
                    "• Allow Nearby devices and Location in Permissions & setup. Choose Location \"Allow all the time\" so it keeps updating in the background – ChargeLog never reads where you are.\n" +
                    "• AirPods send their battery in 10 % steps; a faded value is older than 10 minutes.\n" +
                    "• Other earbuds show one combined %, the same as Android's Bluetooth settings.",
                actions = listOf("Open Permissions & setup" to { goSection(setup) })),
            HelpItem("Status bar text, bubble or Smart placement don't work",
                "Allow Display over other apps in Permissions & setup.\n\n" +
                    "Smart placement uses an accessibility service. On Android 13+ Android greys it out for apps installed from an APK (\"Restricted setting\"). To unlock it: open App info → ⋮ (top right) → Allow restricted settings, then switch the service on. No ⋮ menu? Try once to switch the service on first, then the menu appears.",
                cmds = listOf("adb shell appops set $pkg ACCESS_RESTRICTED_SETTINGS allow"),
                actions = listOf("Open App info" to { openAppInfo() })),
            HelpItem("Charge limit, Bedtime charging or extra details don't work",
                "These need root (e.g. Magisk). The badge at the top right shows ROOT ✓ when ChargeLog has it. If you tapped Deny by mistake: Magisk → Superuser → switch ChargeLog on, then Health → Retry root access.\n\n" +
                    "Without root ChargeLog still shows watts, amps, volts, temperature, sessions, history and measured health."),
            HelpItem("An update hangs or fails",
                "• Tap Try again in the install window. ChargeLog already retries once by itself.\n" +
                    "• Play Protect may ask to scan – tap Install / Update anyway.\n" +
                    "• Rooted with Magisk: if Google Play Store is ticked in Magisk's DenyList, its Play Protect window can crash and hold up installs. Untick it.\n" +
                    "• Or download the APK from GitHub and open it – it installs over the old version and keeps your history.",
                actions = listOf("Open App updates" to { goSection("⬆  App updates") }, "Open GitHub releases" to {
                    try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/AfroUSApl/ChargeLog/releases/latest"))) } catch (_: Exception) {}
                })),
            HelpItem("\"App not installed\" when installing the APK",
                "Usually a copy signed with a different key is already installed (a local build or another download). Back up first (Backup & data → Backup to Downloads), uninstall the old copy, install the new one and restore.\n\n" +
                    "Also check: Install unknown apps is allowed for your browser or file manager, and the download finished (open it from the browser's Downloads).",
                actions = listOf("Open Backup & data" to { goSection("💾  Backup & data") })),
            HelpItem("Where is my data? What happens if I uninstall?",
                "Everything stays on your phone in ChargeLog's private storage. Uninstalling deletes it, so make a backup first (Backup & data). CSV exports are in Download/ChargeLog and stay after uninstalling."),
        )
        val c1 = card()
        cardTitle(c1, "Common problems", "tap a question")
        for ((i, h) in common.withIndex()) { if (i > 0) divider(c1); helpBlock(c1, h) }

        val c2 = card()
        cardTitle(c2, "Logs & reporting a problem")
        c2.addView(text(
            "1. Settings → System → Logs: keep \"Keep a diagnostic log\" on.\n" +
                "2. Make the problem happen again (for example plug in and wait a minute).\n" +
                "3. Tap Send anonymous report. It sends the log and battery values – Bluetooth names and your phone's name are removed. Nothing is sent unless you tap Send.\n\n" +
                "Or tap Share logs and attach the file to a GitHub issue with your phone model and a screenshot.",
            13f, Pal.MUTED))
        c2.addView(button("Send anonymous report", filled = true) { confirmReport() }, lp().apply { topMargin = dp(10) })
        c2.addView(reportIdLine())
        c2.addView(button("View logs") { showLogs() }, lp().apply { topMargin = dp(8) })
        c2.addView(button("Open an issue on GitHub") {
            try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/AfroUSApl/ChargeLog/issues"))) } catch (_: Exception) {}
        }, lp().apply { topMargin = dp(8) })

        val c3 = card()
        cardTitle(c3, "ADB commands", "for advanced users")
        c3.addView(text(
            "ADB lets a computer fix things Android hides in menus. No root needed. Tap a command to copy it.\n\n" +
                "Set up: Settings → About phone → Software information → tap Build number 7 times. Then Developer options → USB debugging on, connect the USB cable and allow the computer. " +
                "Or use Wireless debugging (Android 11+): Developer options → Wireless debugging → Pair device with pairing code, then:",
            13f, Pal.MUTED))
        c3.addView(codeLine("adb pair IP:PORT"), lp().apply { topMargin = dp(6) })
        c3.addView(codeLine("adb connect IP:PORT"), lp().apply { topMargin = dp(6) })
        val adb = listOf(
            HelpItem("Check that the phone is connected", "It should show your phone as \"device\". \"unauthorized\": allow the computer on the phone's screen.",
                cmds = listOf("adb devices")),
            HelpItem("Install or update ChargeLog from the computer", "Download ChargeLog.apk from GitHub to the computer first. -r keeps your data.",
                cmds = listOf("adb install -r ChargeLog.apk")),
            HelpItem("Stop Android closing ChargeLog", "Same as Battery: Unrestricted, plus allows running in the background.",
                cmds = listOf("adb shell dumpsys deviceidle whitelist +$pkg", "adb shell cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow")),
            HelpItem("Allow AirPods updates in the background", "Same as Location \"Allow all the time\". Location itself must be allowed first.",
                cmds = listOf("adb shell pm grant $pkg android.permission.ACCESS_FINE_LOCATION",
                    "adb shell pm grant $pkg android.permission.ACCESS_BACKGROUND_LOCATION",
                    "adb shell pm grant $pkg android.permission.BLUETOOTH_SCAN",
                    "adb shell pm grant $pkg android.permission.BLUETOOTH_CONNECT")),
            HelpItem("Unlock the Smart placement accessibility service", "For \"Restricted setting\" on Android 13+.",
                cmds = listOf("adb shell appops set $pkg ACCESS_RESTRICTED_SETTINGS allow")),
            HelpItem("Allow notifications", "Android 13+.",
                cmds = listOf("adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS")),
            HelpItem("See what Android reports about the battery", "Useful to compare with ChargeLog. current_now is in µA on most phones, mA on some.",
                cmds = listOf("adb shell dumpsys battery", "adb shell cat /sys/class/power_supply/battery/current_now", "adb shell cat /sys/class/power_supply/battery/voltage_now")),
            HelpItem("Save a crash report", "If ChargeLog closes by itself. Attach crash.txt to a GitHub issue.",
                cmds = listOf("adb logcat -d -b crash > crash.txt")),
            HelpItem("Restart ChargeLog completely", "Closes it; open it again from the launcher.",
                cmds = listOf("adb shell am force-stop $pkg")),
        )
        for (h in adb) { divider(c3); helpBlock(c3, h) }
        return arrayOf(c1, c2, c3)
    }

    // ---- More apps (Settings → About) ----
    private var appsBox: LinearLayout? = null
    private var appsChecked = false
    private val appBusy = HashMap<String, String>()

    /** Draws the app list. With check = true, asks GitHub for each app's latest version. */
    private fun refreshApps(check: Boolean, silent: Boolean = false) {
        val box = appsBox ?: return
        box.removeAllViews()
        for ((i, a) in OtherApps.all.withIndex()) {
            if (i > 0) divider(box)
            val inst = OtherApps.installed(this, a.pkg)
            val last = OtherApps.latest[a.pkg]
            val self = a.pkg == packageName
            val row = vbox().apply { setPadding(0, dp(10), 0, dp(10)) }
            row.addView(text("${a.icon}  ${a.name}", 16f, Pal.TEXT, bold = true))
            row.addView(text(a.about, 12.5f, Pal.DIM), lp().apply { topMargin = dp(3) })
            val ver = buildString {
                append(if (inst != null) "Installed ${inst.second}" else "Not installed")
                if (last != null) append(" · latest ${last.name}")
                appBusy[a.pkg]?.let { append(" · $it") }
            }
            val upToDate = inst != null && last != null && inst.first >= last.code
            row.addView(text(ver, 12.5f, if (upToDate) Pal.GREEN else Pal.MUTED), lp().apply { topMargin = dp(4) })
            val btns = hbox()
            val busy = appBusy[a.pkg] != null && appBusy[a.pkg]!!.endsWith("…")
            when {
                self -> btns.addView(button("App updates") {
                    sectionCards["⬆  App updates"]?.let { openSection("⬆  App updates", it) }
                }, lp(0, WRAP, 1f))
                busy -> {}
                inst == null -> btns.addView(button(if (last != null) "Install ${last.name}" else "Install", filled = true) { getApp(a) }, lp(0, WRAP, 1f))
                last != null && inst.first < last.code -> btns.addView(button("Update to ${last.name}", filled = true) { getApp(a) }, lp(0, WRAP, 1f))
                else -> btns.addView(button("Open") {
                    packageManager.getLaunchIntentForPackage(a.pkg)?.let { startActivity(it) } ?: toast("Can't open ${a.name}")
                }, lp(0, WRAP, 1f))
            }
            btns.addView(button("GitHub") {
                try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(a.page))) } catch (_: Exception) { toast(a.page) }
            }, lp(0, WRAP, 1f).apply { if (btns.childCount > 0) leftMargin = dp(8) })
            row.addView(btns, lp().apply { topMargin = dp(8) })
            box.addView(row)
        }
        box.addView(text(
            "Downloads come from each app's GitHub releases page and are checked (SHA-256) before Android installs them. Android asks you to confirm every install.",
            11.5f, Pal.DIM
        ), lp().apply { topMargin = dp(8) })
        box.addView(button("Check for new versions") { refreshApps(check = true) }, lp().apply { topMargin = dp(8) })
        if (check || silent) {
            appsChecked = true
            Thread {
                var failed = 0
                for (a in OtherApps.all) {
                    try {
                        OtherApps.latest[a.pkg] = Updater.fetch(a.manifest, a.apk)
                    } catch (e: Exception) {
                        failed++
                        AppLog.w("Apps", "could not check ${a.name}: ${e.message}")
                    }
                }
                runOnUiThread {
                    refreshApps(check = false)
                    if (check) toast(if (failed == 0) "Checked ✓" else "Couldn't reach GitHub – check the internet connection")
                }
            }.start()
        }
    }

    /** Downloads the latest APK of another app and hands it to Android's installer. */
    private fun getApp(a: OtherApps.App) {
        if (!packageManager.canRequestPackageInstalls()) {
            toast("Allow ChargeLog to install apps, then tap again")
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")))
            } catch (_: Exception) {}
            return
        }
        appBusy[a.pkg] = "downloading…"
        refreshApps(check = false)
        OtherApps.onResult = { pkg, ok, msg ->
            runOnUiThread {
                appBusy[pkg] = msg
                if (ok) OtherApps.all.find { it.pkg == pkg }?.let { OtherApps.file(this, it).delete() }
                refreshApps(check = false)
                toast(msg)
            }
        }
        Thread {
            try {
                val info = OtherApps.latest[a.pkg] ?: Updater.fetch(a.manifest, a.apk).also { OtherApps.latest[a.pkg] = it }
                AppLog.i("Apps", "downloading ${a.name} ${info.name}")
                var shown = -10
                val prog: (Long, Long) -> Unit = { done, total ->
                    val pct = if (total > 0) (done * 100 / total).toInt() else -1
                    if (pct >= shown + 10) {
                        shown = pct
                        runOnUiThread { appBusy[a.pkg] = "downloading $pct%…"; refreshApps(check = false) }
                    }
                }
                val f = try {
                    Updater.download(this, info, OtherApps.file(this, a), prog)
                } catch (e: Exception) {
                    val alt = a.altApk ?: throw e
                    if (e.message?.contains("HTTP 404") != true) throw e
                    val altUrl = info.apkUrl.substringBeforeLast('/') + "/" + alt
                    AppLog.i("Apps", "${a.name}: ${info.apkUrl.substringAfterLast('/')} not found, trying $alt")
                    Updater.download(this, Updater.Info(info.code, info.name, altUrl, info.sha256, info.notes, info.size), OtherApps.file(this, a), prog)
                }
                runOnUiThread { appBusy[a.pkg] = "installing…"; refreshApps(check = false) }
                OtherApps.install(this, a, f)
            } catch (e: Exception) {
                AppLog.w("Apps", "${a.name} failed: ${e.message}")
                runOnUiThread {
                    appBusy[a.pkg] = "failed"
                    refreshApps(check = false)
                    toast("${a.name}: ${e.message}")
                }
            }
        }.start()
    }

    private class SetupItem(val title: String, val why: String, val ok: Boolean, val optional: Boolean, val fix: (() -> Unit)?)

    private var setupBox: LinearLayout? = null

    private fun granted(p: String) = checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Only the permissions the features you use need. */
    private fun setupItems(): List<SetupItem> {
        val out = ArrayList<SetupItem>()
        val nm = getSystemService(android.app.NotificationManager::class.java)
        out.add(SetupItem("Notifications", "Live readings and alerts. Android also needs a notification to keep monitoring in the background.",
            nm?.areNotificationsEnabled() == true, false) {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        })
        val unrestricted = try { getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) } catch (_: Exception) { false }
        out.add(SetupItem("Battery: Unrestricted", "Stops Android from closing ChargeLog in the background, so no charge or reading is missed.", unrestricted, false) {
            try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {} }
        })
        if (prefs.overlay || prefs.sbOn) out.add(SetupItem("Display over other apps", "Needed for the floating bubble and the status bar text.",
            Settings.canDrawOverlays(this), false) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
        })
        if (prefs.sbOn && prefs.sbSmart) out.add(SetupItem("Smart placement (accessibility)", "Optional – lets the status bar text move aside from icons. It only reads where the status bar's icons are, never what other apps show.",
            StatusBarScout.running, true) {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
        })
        if (prefs.apOn) {
            out.add(SetupItem("Nearby devices", "Finds your headphones and reads their battery.",
                granted(Manifest.permission.BLUETOOTH_CONNECT) && granted(Manifest.permission.BLUETOOTH_SCAN), false) { requestAirPodsPermission() })
            if (prefs.apApple) {
                out.add(SetupItem("Location", "Android only lets apps hear Bluetooth broadcasts – like the AirPods' battery – with Location allowed. ChargeLog never reads or stores where you are.",
                    AirPods.hasLocation(this), false) { requestAirPodsPermission() })
                out.add(SetupItem("Location: Allow all the time", "So AirPods keep updating while ChargeLog is in the background (screen off, other apps). Still never used for your location.",
                    AirPods.hasBackgroundLocation(this), false) { allowBackgroundLocation() })
            }
        }
        out.add(SetupItem("Install updates", "Lets ChargeLog install its own updates from GitHub.", packageManager.canRequestPackageInstalls(), true) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
        })
        out.add(SetupItem("Root", "Optional – charge limit, Smart overnight charging and extra battery details. Grant it in Magisk (or your root app) when asked.",
            Root.available == true, true, null))
        return out
    }

    /** Redraws the setup list (also when coming back from Android's settings). */
    private fun refreshSetup() {
        val box = setupBox ?: return
        box.removeAllViews()
        for ((i, it) in setupItems().withIndex()) {
            if (i > 0) divider(box)
            val row = hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
            val texts = vbox()
            texts.addView(text(it.title + if (it.optional) "  · optional" else "", 15f, Pal.TEXT))
            texts.addView(text(it.why, 12f, Pal.DIM))
            row.addView(texts, lp(0, WRAP, 1f))
            if (it.ok) row.addView(text("✓", 22f, Pal.GREEN, bold = true).apply { setPadding(dp(12), 0, dp(4), 0) })
            else if (it.fix != null) row.addView(button("Allow") { it.fix.invoke() }, lp(WRAP, WRAP).apply { leftMargin = dp(10) })
            else row.addView(text("—", 18f, Pal.DIM).apply { setPadding(dp(12), 0, dp(4), 0) })
            box.addView(row)
        }
    }

    private fun sysProp(key: String): String = try {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as? String ?: ""
    } catch (_: Throwable) { "" }

    /** Useful facts about the phone ChargeLog runs on, for the Settings page and bug reports. */
    private fun deviceInfo(): List<Pair<String, String>> {
        val b = android.os.Build.BRAND.replaceFirstChar { it.uppercase() }
        val name = try { Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME) } catch (_: Exception) { null }
        val out = ArrayList<Pair<String, String>>()
        out.add("Device" to (name?.takeIf { it.isNotBlank() } ?: "$b ${android.os.Build.MODEL}"))
        out.add("Model" to "${android.os.Build.MODEL} (${android.os.Build.DEVICE})")
        // One UI version: ro.build.version.oneui = 50100 → 5.1
        val oneui = sysProp("ro.build.version.oneui").toIntOrNull()?.let { v ->
            val maj = v / 10000; val min = v / 100 % 100; val pt = v % 100
            "One UI $maj.$min" + (if (pt > 0) ".$pt" else "")
        }
        out.add("Android" to "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})" + (oneui?.let { " · $it" } ?: ""))
        val patch = android.os.Build.VERSION.SECURITY_PATCH
        if (patch.isNotBlank()) out.add("Security patch" to try {
            SimpleDateFormat("d MMM yyyy", Locale.UK).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(patch)!!)
        } catch (_: Exception) { patch })
        val soc = if (android.os.Build.VERSION.SDK_INT >= 31)
            listOf(android.os.Build.SOC_MANUFACTURER, android.os.Build.SOC_MODEL).filter { it.isNotBlank() && it != "unknown" }.joinToString(" ")
        else ""
        out.add("Chipset" to soc.ifBlank { android.os.Build.HARDWARE })
        val design = if (prefs.designMah > 0) prefs.designMah else modelDesignMah()
        if (design > 0) out.add("Battery (design)" to "${String.format(Locale.UK, "%,d", design).replace(',', ' ')} mAh")
        val rootTxt = when (Root.available) { true -> "Yes ✓"; false -> "No"; else -> "Not checked" }
        out.add("Root" to rootTxt)
        out.add("Build" to android.os.Build.DISPLAY)
        return out
    }


    @SuppressLint("BatteryLife")
    private fun askIgnoreBatteryOpt() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            toast("Already allowed")
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    // ---- 🎧 AirPods ----

    private fun updateAirPods() {
        val card = apCard ?: return
        card.visibility = if (prefs.apOn) View.VISIBLE else View.GONE
        if (!prefs.apOn) return
        fun v(tv: TextView?, lvl: Int, chg: Boolean) {
            tv?.text = if (lvl < 0) "—" else valU("$lvl", "%" + if (chg) " ⚡" else "",
                if (lvl <= 20 && !chg) Pal.AMBER else null)
        }
        // other Bluetooth headphones (one % each)
        val others = if (prefs.apOther) Headsets.others() else emptyList()
        apOthers?.let { box ->
            box.removeAllViews()
            for (d in others) {
                val r = hbox().apply { setPadding(0, dp(8), 0, 0) }
                r.addView(text(d.name, 15f, Pal.TEXT), lp(0, WRAP, 1f))
                r.addView(text(valU("${d.level}", "%", if (d.level <= 20) Pal.AMBER else null), 20f, Pal.TEXT, bold = true))
                box.addView(r)
            }
        }
        val appleOn = prefs.apDirect || prefs.apApple
        val appleSeen = appleOn && AirPods.lastSeen > 0L
        apRow?.visibility = if (appleOn && (appleSeen || others.isEmpty())) View.VISIBLE else View.GONE
        if (!appleSeen && others.isNotEmpty()) {
            apTitle?.text = "🎧 HEADPHONES"
            apSub?.text = "connected"
            return
        }
        if (!appleOn) {
            apTitle?.text = "🎧 HEADPHONES"
            apSub?.text = if (others.isEmpty()) "none connected" else "connected"
            return
        }
        if (AirPods.lastSeen == 0L) {
            apTitle?.text = "🎧 AIRPODS"
            apSub?.text = if (prefs.apDirect) AapClient.state
            else Monitor.airpodsState.takeIf { it.isNotBlank() && !it.startsWith("Listening") }
                ?: "open the case near the phone · ${AirPodsScanner.seen} signals"
            v(apL, -1, false); v(apR, -1, false); v(apC, -1, false)
            return
        }
        val ago = (System.currentTimeMillis() - AirPods.lastSeen) / 1000
        apTitle?.text = "🎧 " + AirPods.model.uppercase()
        // Without "Allow all the time" location, Android only delivers the AirPods' broadcast while ChargeLog is on screen
        val noBg = AirPods.source != "direct" && !AirPods.hasBackgroundLocation(this)
        apSub?.text = (if (ago < 15 || (AirPods.source == "direct" && AirPods.fresh)) "live" else if (ago < 120) "${ago}s ago" else if (ago < 2 * 3600) "${ago / 60} min ago"
            else if (ago < 48 * 3600) "${ago / 3600} h ago" else "${ago / 86400} days ago") +
            (if (AirPods.source == "direct") " · direct" else "") +
            (if (ago >= 120 && noBg) " · tap to allow background updates" else "")
        apRow?.setOnClickListener { if (noBg) allowBackgroundLocation() }
        v(apL, AirPods.left, AirPods.chargingL)
        v(apR, AirPods.right, AirPods.chargingR)
        v(apC, AirPods.case, AirPods.chargingCase)
        // an old reading is shown faded, so it isn't mistaken for the current level
        val stale = ago > 10 * 60
        for (t in listOf(apL, apR, apC)) t?.alpha = if (stale) 0.45f else 1f
        if (AirPods.case >= 0 && System.currentTimeMillis() - AirPods.caseSeen > 5 * 60_000L) {
            ((apC?.parent as? LinearLayout)?.getChildAt(0) as? TextView)?.text = "Case (earlier)"
        } else ((apC?.parent as? LinearLayout)?.getChildAt(0) as? TextView)?.text = "Case"
    }

    private fun requestAirPodsPermission() {
        val need = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.BLUETOOTH_SCAN)
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (prefs.apApple && !AirPods.hasLocation(this)) { need.add(Manifest.permission.ACCESS_FINE_LOCATION); need.add(Manifest.permission.ACCESS_COARSE_LOCATION) }
        if (need.isEmpty()) return
        if (need.contains(Manifest.permission.ACCESS_FINE_LOCATION)) {
            AlertDialog.Builder(this)
                .setTitle("Location permission for AirPods")
                .setMessage("Android only passes the AirPods' battery broadcast to apps that have Location permission (MaterialPods and PodsBattery ask for it too).\n\n" +
                    "ChargeLog never reads, stores or sends your location – it only listens for your headphones.\n\n" +
                    "Choose \"Precise\" and \"While using the app\". For updates in the background, later allow \"All the time\" in ChargeLog's app settings.")
                .setPositiveButton("Continue") { _, _ -> requestPermissions(need.toTypedArray(), 7) }
                .setNegativeButton("Not now", null)
                .show()
        } else requestPermissions(need.toTypedArray(), 7)
    }

    // ---- overlay customisation page ----

    private fun setOverlayOn(on: Boolean) {
        prefs.overlay = on
        if (on) ensureOverlayPermission()
    }

    private fun ensureOverlayPermission() {
        if (!Monitor.running) MonitorService.start(this, "settings")
        if (!Settings.canDrawOverlays(this) && Root.available == true) {
            Thread {
                Root.exec("appops set $packageName SYSTEM_ALERT_WINDOW allow")
                runOnUiThread { toast(if (Settings.canDrawOverlays(this)) "Permission granted with root" else "Please allow 'Appear on top'") }
            }.start()
        } else if (!Settings.canDrawOverlays(this)) {
            toast("Allow ChargeLog to display over other apps")
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
            }
        }
    }

    /** Any look/content change: save, tell the live overlay to rebuild, refresh the preview. */
    private fun styleChanged() {
        prefs.ovStyleVersion = prefs.ovStyleVersion + 1
        rebuildPreview()
    }

    private fun rebuildPreview() {
        val box = previewBox ?: return
        box.removeAllViews()
        val v = BubbleStyle.build(this, prefs)
        BubbleStyle.bind(v, prefs, Monitor.last ?: BubbleStyle.demoSample(), Monitor.smoothW,
            if (prefs.ovBadge) "2.4" else null)
        box.addView(v.root, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        previewViews = v
    }

    private fun buildOverlayPage(): View {
        val col = vbox().apply { setPadding(0, dp(4), 0, dp(16)) }
        val top = hbox().apply { setPadding(dp(14), dp(2), dp(14), dp(6)) }
        top.addView(text("‹  Settings", 15f, Pal.GREEN, bold = true).apply {
            setPadding(dp(4), dp(8), dp(12), dp(8))
            setOnClickListener { goBack() }
        })
        top.addView(text("Overlay", 17f, Pal.TEXT, bold = true), lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        col.addView(top)

        // live preview on a "wallpaper" so transparency and text-only mode are visible
        val pc = card()
        cardTitle(pc, "Preview", "live")
        previewBox = FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF3A6EA5.toInt(), 0xFF7A4E9C.toInt(), 0xFFE0A25B.toInt())
            ).apply { cornerRadius = dp(14).toFloat() }
            minimumHeight = dp(150)
        }
        pc.addView(previewBox, lp(MATCH, dp(170)))
        pc.addView(text("The update badge is shown here as an example.", 11.5f, Pal.DIM).apply { setPadding(0, dp(6), 0, 0) })
        col.addView(pc)

        val cols = split(col)

        val look = card()
        cardTitle(look, "Look")
        cycleRow(look, "Shape", null, listOf(0, 1, 2, 3), { prefs.ovShape }, { BubbleStyle.SHAPES[it] }) { prefs.ovShape = it; styleChanged() }
        cycleRow(look, "Size", null, listOf(0, 1, 2, 3), { prefs.ovSize }, { BubbleStyle.SIZES[it] }) { prefs.ovSize = it; styleChanged() }
        cycleRow(look, "Background opacity", null, listOf(40, 55, 70, 85, 100), { prefs.ovOpacity }, { "$it%" }) {
            prefs.ovOpacity = it; styleChanged()
        }
        cycleRow(look, "Colours", "Default: green charging, amber on battery", listOf(0, 1), { prefs.ovColorMode }, { listOf("Default", "White")[it] }) {
            prefs.ovColorMode = it; styleChanged()
        }
        switchRow(look, "One line", "Everything side by side – slimmer bubble", prefs.ovOneLine) { prefs.ovOneLine = it; styleChanged() }
        cols.add(look)

        val content = card()
        cardTitle(content, "Show", "watts always shown")
        switchRow(content, "Battery %", null, prefs.ovPct) { prefs.ovPct = it; styleChanged() }
        switchRow(content, "Battery temperature", null, prefs.ovTemp) { prefs.ovTemp = it; styleChanged() }
        switchRow(content, "Current (A)", null, prefs.ovAmps) { prefs.ovAmps = it; styleChanged() }
        switchRow(content, "Voltage (V)", null, prefs.ovVolts) { prefs.ovVolts = it; styleChanged() }
        switchRow(content, "Time to full / time left", null, prefs.ovTime) { prefs.ovTime = it; styleChanged() }
        switchRow(content, "CPU temperature", "Needs root", prefs.ovCpu) { prefs.ovCpu = it; styleChanged() }
        switchRow(content, "Paused / slow-mode icon", "⏸ or 🌙 from charge control", prefs.ovPhase) { prefs.ovPhase = it; styleChanged() }
        switchRow(content, "Update badge", "⬆ when a new version is ready", prefs.ovBadge) { prefs.ovBadge = it; styleChanged() }
        cols.add(content)

        val beh = card()
        cardTitle(beh, "Behaviour")
        switchRow(beh, "Show overlay", null, prefs.overlay) { on -> setOverlayOn(on) }
        switchRow(beh, "Only while charging", null, prefs.overlayOnlyCharging) { prefs.overlayOnlyCharging = it }
        switchRow(beh, "Hide when battery is full", null, prefs.ovHideFull) { prefs.ovHideFull = it }
        switchRow(beh, "Hide in landscape", "Out of the way for videos and games", prefs.ovHideLandscape) { prefs.ovHideLandscape = it }
        divider(beh)
        switchRow(beh, "Lock position", "Can't be dragged by accident", prefs.ovLock) { prefs.ovLock = it; styleChanged() }
        switchRow(beh, "Tap opens ChargeLog", "Off + locked = touches pass through to the app below", prefs.ovTapOpen) {
            prefs.ovTapOpen = it; styleChanged()
        }
        beh.addView(button("Reset position (top left)") {
            prefs.overlayFx = 0.05f; prefs.overlayFy = 0.15f
            styleChanged()
            toast("Overlay moved to the top left")
        }, lp().apply { topMargin = dp(8) })
        cols.add(beh)
        return col
    }

    // ---- status bar text page ----

    /** Centre-top camera cutout of this screen, as a fraction of the width (null = none). */
    private fun detectedCamera(): Pair<Float, Float>? {
        return try {
            val dc = window.decorView.rootWindowInsets?.displayCutout ?: return null
            val w = window.decorView.width.takeIf { it > 0 } ?: return null
            val r = dc.boundingRects.firstOrNull { it.top <= 5 && it.width() < w / 2 } ?: return null
            Pair(r.left.toFloat() / w, r.right.toFloat() / w)
        } catch (_: Exception) {
            null
        }
    }

    private var sbCamDot: View? = null

    private fun hasCamera(): Boolean = when (prefs.sbCamera) {
        2 -> false
        1 -> true
        else -> detectedCamera() != null
    }

    private fun smartActive(): Boolean = StatusBarScout.running
    private var sbClockTv: TextView? = null
    private var sbIconsPrevTv: TextView? = null

    private fun sbChanged() {
        prefs.ovStyleVersion = prefs.ovStyleVersion + 1
        refreshSbPreview()
    }

    /** Mock status bar: clock left, camera dot centre, icons right, our text where it will appear. */
    private fun refreshSbPreview() {
        val box = sbPreview ?: return
        val t = sbPreviewText ?: return
        val s = Monitor.last ?: BubbleStyle.demoSample()
        val w = if (Monitor.smoothW.isNaN()) s.watt else Monitor.smoothW
        t.text = StatusStyle.styled(prefs, s, w)
        t.textSize = prefs.sbFontSize.toFloat()
        t.typeface = Typeface.create(if (prefs.sbBold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        val light = prefs.sbPreviewLight
        box.background = roundBg(if (light) 0xFFF1F1F3.toInt() else 0xFF0B0B0E.toInt(), 10f, null)
        sbClockTv?.setTextColor(if (light) 0xFF111111.toInt() else 0xFFFFFFFF.toInt())
        sbIconsPrevTv?.setTextColor(if (light) 0xFF111111.toInt() else 0xFFFFFFFF.toInt())
        val saved = StatusStyle.lightBar
        StatusStyle.lightBar = light          // preview pretends the bar is light/dark
        t.setTextColor(StatusStyle.colour(prefs, s))
        StatusStyle.lightBar = saved
        val fm = t.paint.fontMetrics
        t.background = StatusStyle.background(this, prefs, s, dp(34), (fm.descent - fm.ascent).toInt())
        val padH = if (prefs.sbBg > 0) dp(7) else dp(2)
        t.setPadding(padH, 0, padH, 0)
        if (prefs.sbShadow) t.setShadowLayer(dp(2).toFloat(), 0f, 1f, 0xB0000000.toInt()) else t.setShadowLayer(0f, 0f, 0f, 0)
        sbStatusTv?.text = "Status: " + (if (Monitor.running) StatusText.status else "monitor not running") +
            (if (prefs.sbSmart) "\nSmart placement: " + (if (smartActive()) "active ✓ – avoiding the clock and icons"
            else "turn on 'ChargeLog Smart placement' in Accessibility") else "") +
            (if (prefs.sbColour == 5 && prefs.sbBg == 0) "\n" + (if (Root.available == true) StatusStyle.probeInfo
            else "Auto colour needs root – without it, choose a background pill") else "")
        sbOffsetTv?.text = (if (prefs.sbOffset > 0) "+" else "") + "${prefs.sbOffset} dp"
        sbIconsTv?.text = "${prefs.sbRightIcons} dp"
        box.post {
            val bw = box.width
            val tw = t.paint.measureText(t.text.toString()).toInt() + (if (prefs.sbBg > 0) dp(14) else dp(4))
            val off = dp(prefs.sbOffset)
            val cam = when (prefs.sbCamera) {
                2 -> null
                1 -> Pair(0.5f, 0.5f)
                else -> detectedCamera()
            }
            sbCamDot?.visibility = if (cam != null) View.VISIBLE else View.GONE
            val camC = if (cam != null) ((cam.first + cam.second) / 2 * bw).toInt() else bw / 2
            sbCamDot?.let { dot ->
                dot.layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER_VERTICAL).apply { leftMargin = camC - dp(7) }
            }
            val ppos = if (cam == null && (prefs.sbPosition == 1 || prefs.sbPosition == 2)) 4 else prefs.sbPosition
            var x = when (ppos) {
                4 -> (bw - tw) / 2
                1 -> camC + dp(14)
                2 -> camC - dp(14) - tw
                3 -> bw - dp(prefs.sbRightIcons) - tw
                else -> dp(66)
            }
            x = (x + off).coerceIn(0, (bw - tw).coerceAtLeast(0))
            t.layoutParams = FrameLayout.LayoutParams(WRAP, MATCH).apply { leftMargin = x }
            t.requestLayout()
        }
    }

    private var secTitle: TextView? = null
    private var secBody: LinearLayout? = null
    private var lastSection: Pair<String, List<View>>? = null
    private val sectionCards = HashMap<String, List<View>>()

    /** Settings sub-page: shows the chosen settings cards on their own. */
    private fun openSection(title: String, cards: List<View>) {
        val body = secBody ?: return
        lastSection = title to cards
        secTitle?.text = title.substringAfter("  ")
        body.removeAllViews()
        // one card → full width, also on tablets
        val cols = if (cards.size > 1) split(body) else Split(body, null)
        for (c in cards) { (c.parent as? android.view.ViewGroup)?.removeView(c); cols.add(c) }
        selectTab(8)
        (pages.getOrNull(8) as? ScrollView)?.scrollTo(0, 0)
    }

    private fun buildSectionPage(): View {
        val col = vbox().apply { setPadding(0, dp(4), 0, dp(16)) }
        val top = hbox().apply { setPadding(dp(14), dp(2), dp(14), dp(6)) }
        top.addView(text("‹  Settings", 15f, Pal.GREEN, bold = true).apply {
            setPadding(dp(4), dp(8), dp(12), dp(8))
            setOnClickListener { goBack() }
        })
        secTitle = text("", 17f, Pal.TEXT, bold = true)
        top.addView(secTitle, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        col.addView(top)
        secBody = vbox()
        col.addView(secBody)
        return col
    }

    private fun buildHeadphonesPage(): View {
        val col = vbox().apply { setPadding(0, dp(4), 0, dp(16)) }
        val top = hbox().apply { setPadding(dp(14), dp(2), dp(14), dp(6)) }
        top.addView(text("‹  Settings", 15f, Pal.GREEN, bold = true).apply {
            setPadding(dp(4), dp(8), dp(12), dp(8))
            setOnClickListener { goBack() }
        })
        top.addView(text("Headphones", 17f, Pal.TEXT, bold = true), lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        col.addView(top)
        val cols = split(col)
        val apc = card()
        cardTitle(apc, "AirPods & earbuds")
        switchRow(apc, "Show headphone battery", "Asks for 'Nearby devices' once – never used for location.", prefs.apOn) {
            prefs.apOn = it
            if (it) {
                requestAirPodsPermission()
                if (!Monitor.running) MonitorService.start(this, "settings")
            }
            updateLive()
        }
        switchRow(apc, "AirPods & Beats", "Left, right and case from the AirPods' own Bluetooth broadcast (10% steps, like MaterialPods). Needs Location permission.", prefs.apApple) {
            prefs.apApple = it
            if (it) requestAirPodsPermission()
            updateLive()
        }
        switchRow(apc, "Only my connected AirPods", "Reads AirPods only while yours are connected to this phone (and 3 minutes after, for the case) – ignores other people's AirPods nearby, e.g. at an airport. Off: also reads them while not connected, e.g. the case on the table.", prefs.apOnlyConnected) {
            prefs.apOnlyConnected = it
            AirPods.onlyConnected = it
            updateLive()
        }
        switchRow(apc, "Other Bluetooth headphones", "Soundcore, Galaxy Buds, Sony… – one combined %, as in the phone's Bluetooth settings", prefs.apOther) {
            prefs.apOther = it
            if (it) requestAirPodsPermission()
            updateLive()
        }
        divider(apc)
        switchRow(apc, "In the status bar text", "e.g. 🎧80/70 or 🎧72%", prefs.apStatusBar) { prefs.apStatusBar = it; prefs.ovStyleVersion = prefs.ovStyleVersion + 1 }
        switchRow(apc, "In the overlay bubble", null, prefs.apOverlay) { prefs.apOverlay = it; prefs.ovStyleVersion = prefs.ovStyleVersion + 1 }
        switchRow(apc, "In the notification", null, prefs.apNotif) { prefs.apNotif = it }
        switchRow(apc, "Lowest bud only", "One number – whichever bud is lower, e.g. 🎧70% instead of 🎧80/70", prefs.apLowest) { prefs.apLowest = it; prefs.ovStyleVersion = prefs.ovStyleVersion + 1 }
        switchRow(apc, "Include the case", "e.g. 🎧80/70 ⌂45", prefs.apCase) { prefs.apCase = it; prefs.ovStyleVersion = prefs.ovStyleVersion + 1 }
        divider(apc)
        switchRow(apc, "Low battery alert", null, prefs.apAlert) { prefs.apAlert = it }
        cycleRow(apc, "Alert at", "When a bud (not charging) drops to", listOf(10, 20, 30, 40, 50), { prefs.apAlertPct }, { "$it%" }) {
            prefs.apAlertPct = it
        }
        divider(apc)
        apc.addView(text("ADVANCED", 11f, Pal.DIM).apply { letterSpacing = 0.12f; setPadding(0, dp(10), 0, 0) })
        cycleRow(apc, "My AirPods", "Auto matches your connected AirPods; others nearby are ignored",
            AirPods.CHOICES, { prefs.apModel }, { AirPods.choiceLabel(it) }) {
            prefs.apModel = it
            AirPods.updateAllowed(it, Headsets.connectedNames)
            updateLive()
        }
        apc.addView(button(if (AirPods.hasBackgroundLocation(this)) "AirPods update in the background ✓" else "Allow AirPods updates in the background") {
            allowBackgroundLocation()
        }, lp().apply { topMargin = dp(8) })
        switchRow(apc, "Direct connection (experimental)", "1% steps over the AirPods' own link. Most phones' Bluetooth refuses it (an Android bug) – works on Pixel with Android 16 QPR3, OnePlus/OPPO with Android 16, or with LibrePods' root fix.", prefs.apDirect) {
            prefs.apDirect = it
            if (it) requestAirPodsPermission()
            updateLive()
        }
        if (AapClient.blocked && Root.available != false) {
            apc.addView(button("Unlock direct connection with root") {
                Thread {
                    val ok = AapClient.unlockWithRoot(this)
                    runOnUiThread { toast(if (ok) "Unlocked – ChargeLog restarts in a moment" else "Root wasn't granted") }
                }.start()
            }, lp().apply { topMargin = dp(4); bottomMargin = dp(4) })
        }
        apc.addView(button("Test headphone detection (20 s)") {
            toast("Testing for 20 seconds – open the AirPods case next to the phone now")
            HeadphoneTest.run(this) { r ->
                runOnUiThread {
                    AlertDialog.Builder(this).setTitle("🎧 Headphone detection").setMessage(r)
                        .setPositiveButton("Copy") { _, _ ->
                            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ChargeLog headphones", r))
                            toast("Copied")
                        }
                        .setNegativeButton("OK", null).show()
                    updateLive()
                }
            }
        }, lp().apply { topMargin = dp(8) })
        apc.addView(text(
            "AirPods report battery in 10% steps; the case only while open (or just after closing). Other headphones send one % to the phone (no case) – if your phone's Bluetooth settings show a %, ChargeLog shows it too.",
            11.5f, Pal.DIM
        ), lp().apply { topMargin = dp(6) })
        cols.add(apc)
        return col
    }

    private fun buildStatusBarPage(): View {
        val col = vbox().apply { setPadding(0, dp(4), 0, dp(16)) }
        val top = hbox().apply { setPadding(dp(14), dp(2), dp(14), dp(6)) }
        top.addView(text("‹  Settings", 15f, Pal.GREEN, bold = true).apply {
            setPadding(dp(4), dp(8), dp(12), dp(8))
            setOnClickListener { goBack() }
        })
        top.addView(text("Status bar text", 17f, Pal.TEXT, bold = true), lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        col.addView(top)

        // preview: a mock status bar
        val pc = card()
        cardTitle(pc, "Preview", "approximate")
        val bar = FrameLayout(this).apply {
            background = roundBg(0xFF0B0B0E.toInt(), 10f, null)
        }
        val clock = text("23:59", 13f, 0xFFFFFFFF.toInt(), bold = true).apply { gravity = Gravity.CENTER_VERTICAL }
        sbClockTv = clock
        bar.addView(clock, FrameLayout.LayoutParams(WRAP, MATCH).apply { leftMargin = dp(16) })
        val dot = View(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0xFF000000.toInt()); setStroke(dp(1), 0xFF2A2A30.toInt())
            }
        }
        bar.addView(dot, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
        sbCamDot = dot
        val icons = text("▴ ▮▮▮ ▭", 12f, 0xFFFFFFFF.toInt()).apply { gravity = Gravity.CENTER_VERTICAL }
        sbIconsPrevTv = icons
        bar.addView(icons, FrameLayout.LayoutParams(WRAP, MATCH, Gravity.END).apply { rightMargin = dp(14) })
        sbPreviewText = text("", 12f, 0xFFFFFFFF.toInt()).apply { gravity = Gravity.CENTER_VERTICAL; includeFontPadding = false }
        bar.addView(sbPreviewText, FrameLayout.LayoutParams(WRAP, MATCH))
        sbPreview = bar
        pc.addView(bar, lp(MATCH, dp(34)))
        switchRow(pc, "Preview on a light status bar", "e.g. white apps like Settings", prefs.sbPreviewLight) {
            prefs.sbPreviewLight = it; refreshSbPreview()
        }
        sbStatusTv = text("", 11.5f, Pal.DIM).apply { setPadding(0, dp(4), 0, 0) }
        pc.addView(sbStatusTv)
        pc.addView(text("Icon widths differ between phones – use Fine-tune to line it up on your real status bar.", 11.5f, Pal.DIM))
        col.addView(pc)

        val cols = split(col)

        val pos = card()
        cardTitle(pos, "Position")
        switchRow(pos, "Show text in the status bar", "Needs 'Appear on top', like the overlay", prefs.sbOn) { on ->
            prefs.sbOn = on
            if (on) ensureOverlayPermission()
            sbChanged()
        }
        val cam = hasCamera()
        if (!cam && (prefs.sbPosition == 1 || prefs.sbPosition == 2)) prefs.sbPosition = 4
        if (cam && prefs.sbPosition == 4) prefs.sbPosition = 1
        cycleRow(pos, "Where", if (cam) null else "No camera in the middle – Centre is available",
            if (cam) listOf(0, 1, 2, 3) else listOf(0, 4, 3), { prefs.sbPosition }, { StatusStyle.POSITIONS[it] }) {
            prefs.sbPosition = it; prefs.sbOffset = 0; sbChanged()
        }
        switchRow(pos, "Smart placement", "Keeps the text clear of the clock and icons as they change. Uses an Accessibility service that reads only the status bar layout.", prefs.sbSmart) { on ->
            prefs.sbSmart = on
            if (on && !smartActive()) {
                AlertDialog.Builder(this)
                    .setTitle("Turn on Smart placement")
                    .setMessage(
                        "In the next screen open Installed apps (or Downloaded apps) → ChargeLog Smart placement → turn it on.\n\n" +
                            "If Android says it's a restricted setting: Settings → Apps → ChargeLog → ⋮ (top right) → Allow restricted settings, then try again.\n\n" +
                            "It reads only where the clock and status bar icons are – nothing from other apps, nothing is stored or sent."
                    )
                    .setPositiveButton("Open Accessibility") { _, _ ->
                        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            sbChanged()
        }
        cycleRow(pos, "Camera", "Used by the preview and the 'Centre' positions", listOf(0, 1, 2), { prefs.sbCamera },
            { listOf("Auto", "Centre hole", "None")[it] }) {
            prefs.sbCamera = it; sbChanged()
            window.decorView.post { rebuildUi() }   // refresh the Where list (Centre only without a camera)
        }.also { v -> v.post { (v.parent as? LinearLayout)?.let { r ->
            val found = if (detectedCamera() != null) "centre camera found" else "no camera cutout found"
            ((r.getChildAt(0) as? LinearLayout)?.getChildAt(1) as? TextView)?.text = "Auto-detect: $found on this screen"
        } } }
        fun stepper(title: String, sub: String, get: () -> Int, set: (Int) -> Unit, step: Int, min: Int, max: Int): TextView {
            val row = hbox().apply { setPadding(0, dp(10), 0, dp(10)) }
            val texts = vbox()
            texts.addView(text(title, 15f))
            texts.addView(text(sub, 12f, Pal.DIM))
            row.addView(texts, lp(0, WRAP, 1f))
            val value = text("", 14f, Pal.TEXT, bold = true).apply { gravity = Gravity.CENTER; minWidth = dp(64) }
            fun b(label: String, d: Int) = text(label, 18f, Pal.GREEN, bold = true).apply {
                gravity = Gravity.CENTER
                background = roundBg(Pal.GREEN_DARK, 16f, null)
                setOnClickListener { set((get() + d).coerceIn(min, max)); sbChanged() }
            }
            row.addView(b("−", -step), lp(dp(40), dp(36)))
            row.addView(value)
            row.addView(b("+", step), lp(dp(40), dp(36)))
            pos.addView(row)
            return value
        }
        sbOffsetTv = stepper("Fine-tune", "Move left (−) or right (+)", { prefs.sbOffset }, { prefs.sbOffset = it }, 2, -120, 120)
        sbIconsTv = stepper("Right icons width", "For 'Right – before icons'", { prefs.sbRightIcons }, { prefs.sbRightIcons = it }, 4, 40, 220)
        cols.add(pos)

        val look = card()
        cardTitle(look, "Text")
        cycleRow(look, "Font size", null, (8..18).toList(), { prefs.sbFontSize }, { "$it sp" }) { prefs.sbFontSize = it; sbChanged() }
        cycleRow(look, "Background", "A pill keeps text readable on any colour", listOf(0, 1, 2, 3), { prefs.sbBg },
            { StatusStyle.BACKGROUNDS[it] }) { prefs.sbBg = it; sbChanged() }
        cycleRow(look, "Colour", "Default: green charging, amber on battery. Auto: black on light bars (root).",
            StatusStyle.COLOUR_ORDER, { prefs.sbColour }, { StatusStyle.COLOURS[it] }) { prefs.sbColour = it; sbChanged() }
        switchRow(look, "Bold", null, prefs.sbBold) { prefs.sbBold = it; sbChanged() }
        switchRow(look, "Shadow", "Readable on light backgrounds", prefs.sbShadow) { prefs.sbShadow = it; sbChanged() }
        switchRow(look, "Compact", "Spaces instead of ' · '", prefs.sbCompact) { prefs.sbCompact = it; sbChanged() }
        cols.add(look)

        val show = card()
        cardTitle(show, "Show")
        switchRow(show, "Watts", null, prefs.sbWatts) { prefs.sbWatts = it; sbChanged() }
        switchRow(show, "Battery %", "Handy if your status bar hides the percentage", prefs.sbPct) { prefs.sbPct = it; sbChanged() }
        switchRow(show, "Battery temperature", null, prefs.sbTemp) { prefs.sbTemp = it; sbChanged() }
        switchRow(show, "CPU temperature", null, prefs.sbCpu) { prefs.sbCpu = it; sbChanged() }
        switchRow(show, "Current (A)", null, prefs.sbAmps) { prefs.sbAmps = it; sbChanged() }
        switchRow(show, "Voltage (V)", null, prefs.sbVolts) { prefs.sbVolts = it; sbChanged() }
        switchRow(show, "Time to full", "While charging", prefs.sbTime) { prefs.sbTime = it; sbChanged() }
        switchRow(show, "Headphones", "Set up in Settings → Headphones", prefs.apOn && prefs.apStatusBar) {
            prefs.apStatusBar = it
            if (it && !prefs.apOn) { prefs.apOn = true; requestAirPodsPermission(); if (!Monitor.running) MonitorService.start(this, "settings") }
            sbChanged()
        }
        cols.add(show)

        val icoCard = card()
        cardTitle(icoCard, "Icons", "in front of each value")
        cycleRow(icoCard, "Icon style", "Black & white icons take the text colour, like the system's own", listOf(1, 0), { prefs.sbIcoStyle },
            { if (it == 1) "B&W" else "Colour" }) { prefs.sbIcoStyle = it; sbChanged() }
        switchRow(icoCard, "${StatusStyle.ICON_WATTS}  Watts", "e.g. ⚡6.6W", prefs.sbIcoWatts) { prefs.sbIcoWatts = it; sbChanged() }
        switchRow(icoCard, "${StatusStyle.ICON_BATT}  Battery %", "e.g. 🔋85%", prefs.sbIcoPct) { prefs.sbIcoPct = it; sbChanged() }
        switchRow(icoCard, "${StatusStyle.ICON_TEMP}  Battery temperature", "e.g. 🌡31°", prefs.sbIcoTemp) { prefs.sbIcoTemp = it; sbChanged() }
        switchRow(icoCard, "${StatusStyle.ICON_CPU}  CPU temperature", "e.g. 🖥46° (off: CPU 46°)", prefs.sbIcoCpu) { prefs.sbIcoCpu = it; sbChanged() }
        switchRow(icoCard, "${StatusStyle.ICON_TIME}  Time to full", "e.g. ⏳45m", prefs.sbIcoTime) { prefs.sbIcoTime = it; sbChanged() }
        switchRow(icoCard, "🎧  Headphones", "e.g. 🎧100/90", prefs.sbIcoHead) { prefs.sbIcoHead = it; sbChanged() }
        cols.add(icoCard)

        val beh = card()
        cardTitle(beh, "When to show")
        switchRow(beh, "Only while charging", null, prefs.sbOnlyCharging) { prefs.sbOnlyCharging = it; sbChanged() }
        switchRow(beh, "Hide in full-screen apps", "Videos, games, camera", prefs.sbHideFullscreen) { prefs.sbHideFullscreen = it; sbChanged() }
        switchRow(beh, "Hide in landscape", null, prefs.sbHideLandscape) { prefs.sbHideLandscape = it; sbChanged() }
        cols.add(beh)

        val ic = card()
        cardTitle(ic, "Notification icon", "alternative")
        switchRow(ic, "Watts as notification icon", "Shows e.g. '10 W' as ChargeLog's icon. Always matches the system style, but Android only allows it on the left, after other notification icons, in the system colour.", prefs.sbIcon) {
            prefs.sbIcon = it
            toast("Updates with the next reading")
        }
        cols.add(ic)
        return col
    }

    // ---- 🌙 Night tab ----

    private fun buildNight(): View {
        val col = vbox().apply { setPadding(0, dp(4), 0, dp(16)) }
        val cols = split(col)

        val now = card()
        cardTitle(now, "Tonight")
        nightPhaseTv = text("", 20f, Pal.TEXT, bold = true)
        now.addView(nightPhaseTv)
        nightTimesTv = text("", 13f, Pal.MUTED).apply { setPadding(0, dp(4), 0, dp(4)) }
        now.addView(nightTimesTv)
        now.addView(text("ⓘ  How is this time calculated?", 13f, Pal.GREEN, bold = true).apply {
            setPadding(0, dp(4), 0, dp(8))
            setOnClickListener { showNightExplain() }
        })
        planBar = PlanBar(this).apply {
            fastBelow = prefs.nightFastBelow; slowFrom = prefs.nightSlowFrom; hold = prefs.nightHold
        }
        now.addView(planBar, lp(MATCH, WRAP))
        nightMethodTv = text("", 11.5f, Pal.DIM).apply { setPadding(0, dp(6), 0, 0) }
        now.addView(nightMethodTv)
        cols.add(now)

        val set = card()
        cardTitle(set, "Smart overnight charging", if (Root.available == true) "root ✓" else "needs root")
        switchRow(set, "Enable", "Runs whenever your ready-by time is 1–14 hours away", prefs.nightOn) {
            prefs.nightOn = it; updateNight()
        }
        divider(set)
        switchRow(set, "Ready by my next alarm", "Uses the alarm set in the Clock app", prefs.nightUseAlarm) {
            prefs.nightUseAlarm = it; updateNight()
        }
        val readyRow = hbox().apply { setPadding(0, dp(10), 0, dp(10)) }
        val readyTexts = vbox()
        readyTexts.addView(text("Ready by", 15f))
        readyTexts.addView(text("Used when no alarm is set (or the alarm option is off)", 12f, Pal.DIM))
        readyRow.addView(readyTexts, lp(0, WRAP, 1f))
        val readyTv = text(String.format(Locale.US, "%02d:%02d", prefs.nightReadyMin / 60, prefs.nightReadyMin % 60), 15f, Pal.GREEN, bold = true).apply {
            background = roundBg(Pal.GREEN_DARK, 14f, null)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        readyRow.addView(readyTv)
        readyRow.setOnClickListener {
            android.app.TimePickerDialog(this, { _, h, m ->
                prefs.nightReadyMin = h * 60 + m
                readyTv.text = String.format(Locale.US, "%02d:%02d", h, m)
                updateNight()
            }, prefs.nightReadyMin / 60, prefs.nightReadyMin % 60, true).show()
        }
        set.addView(readyRow)
        switchRow(set, "Only after bedtime", "Daytime charging stays normal – the plan starts at bedtime", prefs.nightBedOn) {
            prefs.nightBedOn = it; updateNight()
        }
        val bedRow = hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        val bedTexts = vbox()
        bedTexts.addView(text("Bedtime", 15f))
        bedTexts.addView(text("Charging before this is normal", 12f, Pal.DIM))
        bedRow.addView(bedTexts, lp(0, WRAP, 1f))
        val bedTv = text(String.format(Locale.US, "%02d:%02d", prefs.nightBedMin / 60, prefs.nightBedMin % 60), 15f, Pal.GREEN, bold = true).apply {
            background = roundBg(Pal.GREEN_DARK, 14f, null)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        bedRow.addView(bedTv)
        bedRow.setOnClickListener {
            android.app.TimePickerDialog(this, { _, h, m ->
                prefs.nightBedMin = h * 60 + m
                bedTv.text = String.format(Locale.US, "%02d:%02d", h, m)
                updateNight()
            }, prefs.nightBedMin / 60, prefs.nightBedMin % 60, true).show()
        }
        set.addView(bedRow)
        divider(set)
        fun syncBar() {
            planBar?.apply { fastBelow = prefs.nightFastBelow; slowFrom = prefs.nightSlowFrom; hold = prefs.nightHold; invalidate() }
            updateNight()
        }
        cycleRow(set, "Fast charge if plugged in below", "Low battery? Fast / super-fast first", listOf(10, 15, 20, 25, 30, 40, 50),
            { prefs.nightFastBelow }, { "$it%" }) { prefs.nightFastBelow = it; syncBar() }
        cycleRow(set, "Slow mode from", "Fast charging switches to slow here", listOf(40, 50, 55, 60, 65, 70, 75, 80),
            { prefs.nightSlowFrom }, { "$it%" }) { prefs.nightSlowFrom = it; syncBar() }
        cycleRow(set, "Pause at", "Waits here until it's time to finish", listOf(70, 75, 80, 85, 90, 95),
            { prefs.nightHold }, { "$it%" }) { prefs.nightHold = it; syncBar() }
        switchRow(set, "Finish to 100% in slow mode", "Gentler; starts the final top-up a bit earlier", prefs.nightFinishSlow) {
            prefs.nightFinishSlow = it; updateNight()
        }
        cols.add(set)

        val test = card()
        cardTitle(test, "Check your phone")
        test.addView(text("Plug in a fast charger, then run both tests once. Each takes a few seconds and always restores normal charging.", 13f, Pal.MUTED))
        val tb = hbox()
        tb.addView(button("Test slow mode") {
            toast("Testing slow mode for 15 seconds…")
            Thread {
                val r = try { SlowMode.test(reader) } catch (e: Exception) { "Test failed: ${e.message}" }
                runOnUiThread { AlertDialog.Builder(this).setTitle("Slow mode test").setMessage(r).setPositiveButton("OK", null).show(); updateNight() }
            }.start()
        }, lp(0, WRAP, 1f))
        tb.addView(button("Test pause") {
            toast("Pausing charging for 6 seconds…")
            Thread {
                val r = try { ChargeControl.test(reader) } catch (e: Exception) { "Test failed: ${e.message}" }
                runOnUiThread { AlertDialog.Builder(this).setTitle("Pause test").setMessage(r).setPositiveButton("OK", null).show(); updateNight() }
            }.start()
        }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        test.addView(tb, lp().apply { topMargin = dp(10) })
        cols.add(test)

        val how = card()
        cardTitle(how, "How it works")
        how.addView(text(
            "1. Plugged in really low? Fast or super-fast charging first.\n" +
                "2. From your \"slow mode\" level, ChargeLog turns fast charging off, so less heat and stress.\n" +
                "3. At the pause level charging stops while the charger stays connected.\n" +
                "4. It resumes just in time (learned from your charges) to reach 100% by your alarm.\n\n" +
                "Needs root. Turn off Samsung's own Protect battery / Adaptive charging so they don't fight over control. " +
                "Charging always goes back to normal when you unplug, switch this off, stop monitoring or reboot.",
            13f, Pal.MUTED
        ))
        how.addView(button("How the timing is calculated") { showNightExplain() }, lp().apply { topMargin = dp(10) })
        cols.add(how)
        updateNight()
        return col
    }

    /** Popup: explanation of the resume-time calculation, with tonight's real numbers. */
    private fun showNightExplain() {
        val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
        val now = System.currentTimeMillis()
        val plan = ChargeControl.plan
        val readyWin = ChargeControl.readyTime(this, prefs, now, ignoreBedtime = true)
        val ready = plan?.ready ?: readyWin ?: run {
            val c = java.util.Calendar.getInstance()
            c.set(java.util.Calendar.HOUR_OF_DAY, prefs.nightReadyMin / 60)
            c.set(java.util.Calendar.MINUTE, prefs.nightReadyMin % 60)
            c.set(java.util.Calendar.SECOND, 0)
            if (c.timeInMillis <= now) c.add(java.util.Calendar.DAY_OF_YEAR, 1)
            c.timeInMillis
        }
        val viaAlarm = plan?.viaAlarm ?: (prefs.nightUseAlarm && try {
            getSystemService(android.app.AlarmManager::class.java).nextAlarmClock?.triggerTime == ready
        } catch (_: Exception) { false })
        val hold = prefs.nightHold
        val need = 100 - hold
        val cap = ChargeControl.capacityMah
        val sa = ChargeControl.slowAmps
        val mpp = ChargeControl.minPerPctHigh
        val slowFinish = prefs.nightFinishSlow && SlowMode.known()
        val finish = ChargeControl.finishMinutes(prefs)
        val resume = ready - ((finish + 20) * 60_000).toLong()
        val useCurrent = slowFinish && !sa.isNaN() && sa > 0.1

        val sb = android.text.SpannableStringBuilder()
        fun h(t: String) {
            val st = sb.length
            sb.append(t).append("\n")
            sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), st, sb.length, 0)
            sb.setSpan(android.text.style.ForegroundColorSpan(Pal.GREEN), st, sb.length, 0)
        }
        fun p(t: String) { sb.append(t).append("\n") }

        h("When does it start charging again?")
        p("ChargeLog works backwards from your ready-by time:")
        p("   Resume = ready-by − (top-up time + 20 min margin)")
        p("It is recalculated every few seconds, so a changed alarm or new measurements update the plan automatically.\n")

        h("Your numbers tonight")
        p("• Ready by: ${hm.format(Date(ready))} (${if (viaAlarm) "your next alarm" else "the time set in this tab"})")
        p("• Pause level: $hold% → top-up needed: $need%")
        p("• Battery capacity: ${fmtInt(cap)} mAh (${if (ChargeControl.capacityMeasured) "measured from your charges" else "design capacity – measured value comes after ~30% of charging"})")
        if (useCurrent) {
            val mah = need / 100.0 * cap
            p("• Top-up energy: $need% × ${fmtInt(cap)} = ${fmtInt(mah)} mAh")
            p("• Slow-mode current (measured): ${fmt(sa, 2)} A")
            p("• Top-up time: ${fmtInt(mah)} ÷ ${fmt(sa * 1000, 0)} mA × 60 × 1.35 = ${fmt(finish, 0)} min")
            p("   (× 1.35 because charging always slows down near 100%)")
        } else {
            p("• Minutes per % above $hold%: ${fmt(mpp, 2)} " +
                if (ChargeControl.learnedFrom > 0) "(learned from your last ${ChargeControl.learnedFrom} charges)" else "(default – learned after charges that reach 100%)")
            p("• Top-up time: $need% × ${fmt(mpp, 2)} min" + (if (slowFinish) " × 1.8 (slow finish)" else "") + " = ${fmt(finish, 0)} min")
            if (prefs.nightFinishSlow && !SlowMode.known()) p("   (slow switch not checked yet – run Test slow mode)")
            else if (slowFinish) p("   (the slow-mode current will be measured tonight and used next time)")
        }
        p("• Resume at ≈ ${hm.format(Date(resume))}  =  ${hm.format(Date(ready))} − ${fmt(finish, 0)} min − 20 min\n")

        h("How the numbers are learned")
        p("• Slow-mode current: measured continuously while slow mode runs (a smoothed average).")
        p("• Minutes per %: from your recent charges that went from $hold% to 100%, counting only minutes when the battery was actually charging. Pauses and time sitting at 100% are ignored, and counting stops the moment it first reaches 100%.")
        p("• Capacity: mAh added ÷ % gained across your recent charges.\n")

        h("What to expect")
        p("• Usually full 10–30 minutes before the ready-by time (thanks to the 20-min margin).")
        p("• It can end at 97–99% if the battery is cold, the phone is used overnight, or the charger is slower than usual.")
        p("• The first night or two are least accurate; it improves after a few full charges.")
        p("• If you plug in after the resume time, it goes straight to the final top-up.")

        AlertDialog.Builder(this)
            .setTitle("🌙 How the timing works")
            .setMessage(sb)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun updateNight() {
        val phaseTv = nightPhaseTv ?: return
        val s = Monitor.last
        val plan = ChargeControl.plan
        val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
        planBar?.pct = s?.pct ?: -1
        planBar?.invalidate()
        val ready = ChargeControl.readyTime(this, prefs, System.currentTimeMillis())
        val readySrc = if (prefs.nightUseAlarm && try {
                getSystemService(android.app.AlarmManager::class.java).nextAlarmClock?.triggerTime == ready
            } catch (_: Exception) { false }) "alarm" else "set time"
        phaseTv.setTextColor(Pal.TEXT)
        phaseTv.text = when {
            !prefs.nightOn -> "Off"
            Root.available != true -> "Needs root"
            ChargeControl.unsafe -> "Disabled – not safe on this phone"
            plan != null -> "🌙 " + plan.phase
            s == null || s.plugged == 0 -> if (ready != null) "Ready – plug in tonight" else "Waiting for the night window"
            ready == null && prefs.nightBedOn -> "Normal charging – plan starts at bedtime"
            else -> "Not active now"
        }
        if (plan != null) phaseTv.setTextColor(if (ChargeControl.paused) Pal.AMBER else Pal.GREEN)
        nightTimesTv?.text = when {
            !prefs.nightOn -> "Turn on Smart overnight charging below."
            plan != null -> "Full by ${hm.format(Date(plan.ready))} (${if (plan.viaAlarm) "alarm" else "set time"}) · final top-up starts ≈ ${hm.format(Date(plan.resumeAt))}" +
                (if (plan.lowStart) "\nPlugged in below ${prefs.nightFastBelow}% – fast charging first" else "")
            ready != null -> "Next ready-by: ${hm.format(Date(ready))} ($readySrc). The plan starts when you plug in."
            prefs.nightBedOn -> "Runs from bedtime ${String.format(Locale.US, "%02d:%02d", prefs.nightBedMin / 60, prefs.nightBedMin % 60)} until your next alarm (or ${String.format(Locale.US, "%02d:%02d", prefs.nightReadyMin / 60, prefs.nightReadyMin % 60)}). Charging during the day is normal."
            else -> "Runs when the ready-by time is 1–14 hours away (next alarm or ${String.format(Locale.US, "%02d:%02d", prefs.nightReadyMin / 60, prefs.nightReadyMin % 60)})."
        }
        val sa = ChargeControl.slowAmps
        nightMethodTv?.text = "Pause switch: ${ChargeControl.method?.label ?: "not checked yet"} · Slow switch: ${SlowMode.label}" +
            (if (!sa.isNaN()) " · learned slow current ${fmt(sa, 2)} A" else "") +
            " · last 20% ≈ ${fmt(ChargeControl.minPerPctHigh * 20, 0)} min (fast)"
    }

    // ---- updates ----

    private fun refreshUpdateStatus() {
        val last = prefs.lastUpdateCheck
        val lastTxt = if (last == 0L) "never" else SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(last))
        updateStatusTv?.text = "Build ${Updater.currentCode(this)} · last check: $lastTxt" +
            (if (Updater.status.isNotBlank()) "\n${Updater.status}" else "")
        updateUrlTv?.text = prefs.updateUrl.ifBlank { "Not set – tap to choose (GitHub, your website or Nextcloud)" }
    }

    private fun editUpdateUrl() {
        val et = android.widget.EditText(this).apply {
            setText(prefs.updateUrl)
            hint = "https://…/update.json"
            setSingleLine()
            textSize = 13f
        }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(et) }
        AlertDialog.Builder(this)
            .setTitle("Update address")
            .setMessage(
                "Address of update.json. Examples:\n\n" +
                    "• GitHub (repository must be public):\n${Updater.GITHUB_URL}\n\n" +
                    "• Your website:\nhttps://your-website.com/chargelab/update.json\n\n" +
                    "• Nextcloud read-only share (folder link …/s/TOKEN):\nhttps://YOUR-CLOUD/public.php/dav/files/TOKEN/update.json"
            )
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                prefs.updateUrl = et.text.toString().trim()
                refreshUpdateStatus()
            }
            .setNeutralButton("Use GitHub") { _, _ ->
                prefs.updateUrl = Updater.GITHUB_URL
                refreshUpdateStatus()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun checkForUpdate() {
        val url = prefs.updateUrl
        if (url.isBlank()) {
            editUpdateUrl(); return
        }
        updateStatusTv?.text = "Checking…"
        Thread {
            try {
                val info = Updater.fetch(url)
                prefs.lastUpdateCheck = System.currentTimeMillis()
                runOnUiThread {
                    if (info.code <= Updater.currentCode(this)) {
                        Updater.status = "Up to date ✓"
                        prefs.updateAvailCode = 0; prefs.updateAvailName = ""
                        refreshUpdateStatus()
                        toast("You have the latest version")
                    } else {
                        Updater.status = "Version ${info.name} available"
                        prefs.updateAvailCode = info.code.toInt(); prefs.updateAvailName = info.name
                        refreshUpdateStatus()
                        showUpdateAvailable(info)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Updater.status = "Check failed: ${e.message}"
                    refreshUpdateStatus()
                    AlertDialog.Builder(this).setTitle("Update check failed")
                        .setMessage("${e.javaClass.simpleName}: ${e.message}\n\nAddress: $url")
                        .setPositiveButton("OK", null).show()
                }
            }
        }.start()
    }

    /** "Update available" screen: version, size and what's new, before downloading. */
    private fun showUpdateAvailable(info: Updater.Info) {
        val sb = android.text.SpannableStringBuilder()
        val head = "ChargeLog ${info.name}"
        sb.append(head)
        sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, head.length, 0)
        sb.setSpan(android.text.style.RelativeSizeSpan(1.25f), 0, head.length, 0)
        sb.append("\nInstalled: ${Updater.currentName(this)}" + if (info.size > 0) "  ·  Download: ${Updater.mb(info.size)}" else "")
        sb.append("\n\n")
        val st = sb.length
        sb.append("What's new\n")
        sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), st, sb.length, 0)
        sb.setSpan(android.text.style.ForegroundColorSpan(Pal.GREEN), st, sb.length, 0)
        sb.append(info.notes.lines().joinToString("\n") { it.trim().removePrefix("- ").let { l -> if (l.isBlank()) "" else "•  $l" } }
            .ifBlank { "A new version of ChargeLog is available." })
        AlertDialog.Builder(this)
            .setTitle("⬆ Update available")
            .setMessage(sb)
            .setPositiveButton("Download & install") { _, _ -> downloadAndInstall(info) }
            .setNegativeButton("Later", null)
            .show()
    }

    /** Download with a live progress bar and Cancel; then install. */
    private fun downloadAndInstall(info: Updater.Info) {
        val box = vbox().apply { setPadding(dp(24), dp(12), dp(24), dp(4)) }
        val label = text("Downloading ChargeLog ${info.name}…", 14f, Pal.TEXT)
        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; isIndeterminate = info.size <= 0
            progressTintList = android.content.res.ColorStateList.valueOf(Pal.GREEN)
        }
        val detail = text("", 12.5f, Pal.MUTED)
        box.addView(label)
        box.addView(bar, lp().apply { topMargin = dp(12) })
        box.addView(detail, lp().apply { topMargin = dp(6) })
        val dlg = AlertDialog.Builder(this)
            .setTitle("⬆ Updating")
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Cancel") { _, _ -> Updater.cancelRequested = true }
            .show()
        Thread {
            try {
                val f = Updater.download(this, info) { done, total ->
                    runOnUiThread {
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            bar.isIndeterminate = false
                            bar.progress = pct
                            detail.text = "${Updater.mb(done)} / ${Updater.mb(total)}  ·  $pct%"
                            updateStatusTv?.text = "Downloading ${info.name}… $pct%"
                        } else detail.text = Updater.mb(done)
                    }
                }
                runOnUiThread {
                    label.text = "Checking file… ✓\nInstalling ChargeLog ${info.name}…"
                    bar.isIndeterminate = true
                    dlg.getButton(AlertDialog.BUTTON_NEGATIVE)?.isEnabled = false
                    detail.text = if (Root.available == true) "ChargeLog will close and reopen by itself in a few seconds."
                    else "Android will ask you to confirm the update."
                    updateStatusTv?.text = "Installing ${info.name}…"
                    startInstall(f, dlg)
                }
            } catch (e: Updater.Cancelled) {
                runOnUiThread {
                    dlg.dismiss()
                    Updater.status = "Download cancelled"
                    refreshUpdateStatus()
                    toast("Update cancelled")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    dlg.dismiss()
                    Updater.status = "Download failed: ${e.message}"
                    refreshUpdateStatus()
                    AlertDialog.Builder(this).setTitle("Download failed").setMessage(e.message ?: "Unknown error")
                        .setPositiveButton("OK", null).show()
                }
            }
        }.start()
    }

    private fun startInstall(f: java.io.File, dlg: AlertDialog? = null) {
        if (Root.available == true) {
            Thread {
                val err = Updater.installRoot(this, f, reopen = true)
                if (err != null) {
                    runOnUiThread {
                        dlg?.dismiss()
                        toast("Root install failed – using the normal installer")
                        sessionInstall(f)
                    }
                    return@Thread
                }
                // still alive after 40 s = the install failed (on success Android stops this app)
                Thread.sleep(40_000)
                val log = Updater.rootInstallLog()
                runOnUiThread {
                    dlg?.dismiss()
                    if (!log.contains("Success")) {
                        AlertDialog.Builder(this).setTitle("Update not installed")
                            .setMessage((log.ifBlank { "No result from the installer." }) + "\n\nTrying the normal installer instead.")
                            .setPositiveButton("OK") { _, _ -> sessionInstall(f) }.show()
                    }
                }
            }.start()
        } else {
            dlg?.dismiss()
            sessionInstall(f)
        }
    }

    // ---- What's new ----

    private class Release(val name: String, val code: Int, val items: List<String>)

    private fun changelog(): List<Release> {
        val out = ArrayList<Release>()
        try {
            val text = resources.openRawResource(R.raw.changelog).use { it.readBytes().toString(Charsets.UTF_8) }
            val re = Regex("^## (\\S+) \\(code (\\d+)\\)")
            var name = ""; var code = 0; var items = ArrayList<String>()
            for (line in text.lines()) {
                val m = re.find(line)
                if (m != null) {
                    if (name.isNotEmpty()) out.add(Release(name, code, items))
                    name = m.groupValues[1]; code = m.groupValues[2].toInt(); items = ArrayList()
                } else if (line.trim().startsWith("- ")) items.add(line.trim().removePrefix("- "))
            }
            if (name.isNotEmpty()) out.add(Release(name, code, items))
        } catch (_: Exception) {
        }
        return out
    }

    private fun showReleases(title: String, list: List<Release>, onDone: (() -> Unit)? = null) {
        if (list.isEmpty()) { onDone?.invoke(); return }
        val sb = android.text.SpannableStringBuilder()
        for ((i, r) in list.withIndex()) {
            if (i > 0) sb.append("\n")
            val st = sb.length
            sb.append("Version ${r.name}\n")
            sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), st, sb.length, 0)
            sb.setSpan(android.text.style.ForegroundColorSpan(Pal.GREEN), st, sb.length, 0)
            for (it in r.items) sb.append("•  ").append(it).append("\n")
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(sb)
            .setPositiveButton("OK", null)
            .setOnDismissListener { onDone?.invoke() }
            .show()
    }

    /** First launch after an update: show what changed since the last version seen (skipped ones too). */
    private fun maybeShowWhatsNew(force: Boolean = false) {
        val cur = Updater.currentCode(this).toInt()
        val seen = prefs.lastSeenCode
        if (!force && seen >= cur) return
        prefs.lastSeenCode = cur
        Updater.cancelNotification(this)
        val all = changelog()
        val newer = all.filter { it.code > seen && it.code <= cur }.take(6)
        val list = if (newer.isEmpty() || seen == 0) all.take(1) else newer
        val event = if (seen == 0) "install" else "update"
        showReleases(if (list.size > 1) "🎉 What's new since your last version" else "🎉 What's new in ${Updater.currentName(this)}", list) {
            if (!force) afterWhatsNew(event)
        }
    }

    // ---- usage stats: asked once; with "yes", one ping after installing and after each update ----
    private val statsUrl = "https://docs.google.com/forms/d/e/1FAIpQLSfb6GXKfasd5PC-xPT-I9x055Bb0hps-vZhh-h8PqzXDqKTJg/formResponse"
    private val statsField = "entry.1464911027"

    private fun afterWhatsNew(event: String) {
        when (prefs.statsChoice) {
            1 -> sendStats(event)
            0 -> AlertDialog.Builder(this)
                .setTitle("📊 Usage stats")
                .setMessage("Help count ChargeLog users? Sends app version, Android version and phone model once after installing and once after each update – nothing else.")
                .setPositiveButton("Yes, count me") { _, _ -> prefs.statsChoice = 1; sendStats(event) }
                .setNegativeButton("No thanks") { _, _ -> prefs.statsChoice = 2; AppLog.i("Stats", "user said no") }
                .setCancelable(false)
                .show()
        }
    }

    private fun sendStats(event: String) {
        val code = Updater.currentCode(this).toInt()
        if (prefs.statsSentCode >= code) return
        val payload = "event=$event; version=${Updater.currentName(this)}; android=${android.os.Build.VERSION.RELEASE}; model=${android.os.Build.MODEL}"
        Thread {
            val ok = try {
                val c = java.net.URL(statsUrl).openConnection() as java.net.HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15_000; c.readTimeout = 20_000
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                c.outputStream.use { it.write("$statsField=${java.net.URLEncoder.encode(payload, "UTF-8")}".toByteArray()) }
                val r = c.responseCode; c.disconnect(); r in 200..399
            } catch (_: Exception) { false }
            if (ok) prefs.statsSentCode = code   // if offline, it's tried again next time the app opens
            AppLog.i("Stats", if (ok) "sent: $payload" else "not sent (offline?) – will retry")
        }.start()
    }

    private fun sessionInstall(f: java.io.File) {
        if (!packageManager.canRequestPackageInstalls()) {
            toast("Allow ChargeLog to install updates, then tap Install again")
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
            }
            return
        }
        InstallWindow(f).start()
    }

    /**
     * Window for the normal (non-root) install. Android does the installing, so this can only watch it:
     * it shows that work is going on, tries once more by itself when Android hangs, and offers Try again.
     */
    private inner class InstallWindow(private val f: java.io.File) {
        private val label = text("Installing the update…", 14f, Pal.TEXT)
        private val detail = text("", 12.5f, Pal.MUTED)
        private val bar = android.widget.ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.GREEN)
        }
        private val dlg: AlertDialog
        private val ui = android.os.Handler(android.os.Looper.getMainLooper())
        private var id = -1
        private var retried = false
        private var since = 0L
        private var covered = 0          // seconds that a question from Android or Play Protect was on top
        private var lastCovered = 0L

        init {
            val box = vbox().apply { setPadding(dp(24), dp(12), dp(24), dp(4)) }
            box.addView(label)
            box.addView(bar, lp().apply { topMargin = dp(12) })
            box.addView(detail, lp().apply { topMargin = dp(6) })
            dlg = AlertDialog.Builder(this@MainActivity)
                .setTitle("⬆ Updating").setView(box).setCancelable(false)
                .setNegativeButton("Cancel", null).setPositiveButton("Try again", null).show()
            buttons(false)
        }

        private fun gone() = isFinishing || isDestroyed || !dlg.isShowing
        private fun now() = android.os.SystemClock.elapsedRealtime()
        private fun inFront() = dlg.window?.decorView?.hasWindowFocus() == true

        private fun buttons(on: Boolean) {
            val v = if (on) View.VISIBLE else View.GONE
            dlg.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply { visibility = v; setOnClickListener { stop("by the user"); close() } }
            dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.apply { visibility = v; setOnClickListener { stop("trying again"); start() } }
        }
        private fun stop(why: String) { if (id != -1) { Updater.abandon(this@MainActivity, id, why); id = -1 } }
        private fun close() { ui.removeCallbacksAndMessages(null); Updater.onFailed = null; if (dlg.isShowing) dlg.dismiss() }

        fun start(again: Boolean = false) {
            buttons(false)
            bar.visibility = View.VISIBLE
            label.text = if (again) "Android did not finish the install.\nTrying once more…" else "Installing the update…"
            detail.text = "ChargeLog closes by itself to finish. Android or Play Protect may ask you something first."
            covered = 0; lastCovered = 0; since = now()
            Updater.onFailed = { msg -> ui.post { failed(msg) } }
            Thread {
                try {
                    val n = Updater.installSession(this@MainActivity, f)
                    ui.post { if (Updater.session == n) { id = n; since = now(); ui.postDelayed({ watch(n) }, 1000) } }
                } catch (e: Exception) {
                    AppLog.w("Update", "install failed: ${e.message}")
                    ui.post { failed(e.message ?: "Unknown error") }
                }
            }.start()
        }

        private fun failed(msg: String) {
            ui.removeCallbacksAndMessages(null)
            if (gone()) return
            id = -1
            bar.visibility = View.GONE
            label.text = "Not updated"
            detail.text = msg
            buttons(true)
            refreshUpdateStatus()
        }

        private fun watch(n: Int) {
            if (id != n || Updater.session != n) return
            if (gone()) { Updater.onFailed = null; return }
            if (!Updater.isOpen(this@MainActivity, n)) {
                // finished or refused; the answer normally comes at the same moment, so give it a little time
                ui.postDelayed({ if (id == n && Updater.session == n) { Updater.session = -1; failed("Android stopped the update without giving a reason. Please try again.") } }, 4000)
                return
            }
            if (!inFront()) { covered++; lastCovered = now() }
            // after a question has been answered the install is still working, so wait longer
            val stuck = if (covered < 2) now() - since >= 25_000 else now() - lastCovered >= 60_000
            if (stuck && covered < 2 && !Updater.asked && !retried) {
                retried = true
                stop("no answer for 25 s, trying once more")
                start(again = true)
                return
            }
            if (stuck && dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.visibility != View.VISIBLE) {
                AppLog.w("Update", "install $n still open after ${(now() - since) / 1000} s")
                detail.text = "Android is taking longer than usual. Look for a question from Android or Play Protect, wait a little more, or tap Try again."
                buttons(true)
            }
            ui.postDelayed({ watch(n) }, 1000)
        }
    }

    // ---- v2.0 helpers ----

    private fun capacityGuess(): Double {
        val m = measured(historyCache)
        if (m.ready) return m.mah
        val (pct, _) = healthPct(health)
        val design = designMah(health)
        if (!pct.isNaN() && !design.isNaN()) return design * pct / 100
        return design
    }

    private fun pickChargerName(current: String, onPick: (String) -> Unit) {
        val names = History.names(historyCache).toMutableList()
        if (prefs.lastCharger.isNotBlank() && prefs.lastCharger !in names) names.add(0, prefs.lastCharger)
        val items = (names + listOf("➕ New name…", "✖ No name")).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Which charger / cable?")
            .setItems(items) { _, which ->
                when {
                    which < names.size -> onPick(names[which])
                    which == names.size -> {
                        val et = android.widget.EditText(this).apply {
                            setText(current); hint = "e.g. Samsung 25W + short cable"
                            setSingleLine()
                        }
                        val pad = dp(20)
                        val box = FrameLayout(this).apply { setPadding(pad, dp(8), pad, 0); addView(et) }
                        AlertDialog.Builder(this)
                            .setTitle("Charger name")
                            .setView(box)
                            .setPositiveButton("Save") { _, _ -> onPick(et.text.toString().trim()) }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                    else -> onPick("")
                }
            }
            .show()
    }

    private fun renderMonthCard(list: List<Session>) {
        val (n, kwh, money) = Cost.summary(list, prefs, Cost.monthStart())
        val c = card()
        cardTitle(c, "This month", "${prefs.currency}${prefs.pricePerKwh}/kWh")
        val r = hbox()
        stat(r, "Charges", 16f).text = "$n"
        stat(r, "From wall", 16f).text = valU(fmt(kwh, 2), "kWh")
        stat(r, "Cost", 16f).text = money
        c.addView(r)
        c.addView(button("Weekly report") {
            AlertDialog.Builder(this).setTitle("Last 7 days")
                .setMessage(Report.build(historyCache, prefs))
                .setPositiveButton("OK", null).show()
        }, lp().apply { topMargin = dp(10) })
        historyList.addView(c)
    }

    private fun renderChargerStats(list: List<Session>) {
        val stats = History.chargerStats(list)
        val c = card()
        cardTitle(c, "Charger comparison", if (stats.isEmpty()) "" else "${stats.size} chargers")
        if (stats.isEmpty()) {
            c.addView(text("Name your charger on the Live tab while charging (🔌 chip). After a few charges you'll see which charger and cable is fastest.", 13f, Pal.MUTED))
        } else {
            val best = stats.first()
            for ((i, st) in stats.withIndex()) {
                if (i > 0) divider(c)
                val r = vbox().apply { setPadding(0, dp(8), 0, dp(8)) }
                val top = hbox()
                top.addView(text((if (st === best && stats.size > 1) "🏆 " else "") + st.name, 15f, Pal.TEXT, bold = true), lp(0, WRAP, 1f))
                top.addView(text("${st.count}×", 12f, Pal.DIM))
                r.addView(top)
                val row = hbox()
                stat(row, "Avg", 15f).text = valU(fmt(st.avgW, 1), "W")
                stat(row, "Peak", 15f).text = valU(fmt(st.peakW, 1), "W")
                stat(row, "Per 10%", 15f).text = valU(fmt(st.minPer10, 1), "min")
                stat(row, "Max temp", 15f).text = valU(fmt(st.maxTemp, 1), "°C")
                r.addView(row, lp().apply { topMargin = dp(4) })
                c.addView(r)
            }
        }
        historyList.addView(c)
    }

    private fun trendCard(h: Map<String, String>, hist: List<Session>): View {
        val c = card()
        val design = designMah(h)
        val since = prefs.battReplaced
        val asocLog = prefs.asocLog().filter { it.first >= since }
        val useRoot = asocLog.size >= 2 && !design.isNaN()
        cardTitle(c, "Capacity trend", if (useRoot) "fuel gauge, daily" else "measured per charge")
        val tv = TrendView(this)
        tv.design = design
        tv.points = if (useRoot) asocLog.map { Pair(it.first, design * it.second / 100.0) }
        else hist.filter { it.start >= since }.sortedBy { it.start }
            .map { Pair(it.start, Capacity.of(it, design)) }.filter { !it.second.isNaN() }
        c.addView(tv, lp(MATCH, dp(170)))
        // ---- battery replaced ----
        val df = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        if (since > 0) {
            val days = ((System.currentTimeMillis() - since) / 86_400_000L).coerceAtLeast(0)
            c.addView(text(
                "🔋 New battery since ${df.format(Date(since))} ($days ${if (days == 1L) "day" else "days"}). Health and this trend count only charges from that day; older charges stay in History.",
                12.5f, Pal.MUTED), lp().apply { topMargin = dp(8) })
        }
        c.addView(button(if (since > 0) "Change battery replacement date" else "🔋 I replaced the battery") { battReplacedDialog() },
            lp().apply { topMargin = dp(8) })
        return c
    }

    /** Ask when the battery was replaced: today, a chosen date, or remove the mark. */
    private fun battReplacedDialog() {
        val items = ArrayList<String>()
        items.add("Today")
        items.add("Choose a date…")
        if (prefs.battReplaced > 0) items.add("Remove – I didn't replace it")
        android.app.AlertDialog.Builder(this)
            .setTitle("When was the battery replaced?")
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> setBattReplaced(System.currentTimeMillis())
                    1 -> {
                        val cal = java.util.Calendar.getInstance()
                        if (prefs.battReplaced > 0) cal.timeInMillis = prefs.battReplaced
                        val dp = android.app.DatePickerDialog(this, { _, y, m, d ->
                            val c2 = java.util.Calendar.getInstance(); c2.set(y, m, d)
                            setBattReplaced(c2.timeInMillis)
                        }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH))
                        dp.datePicker.maxDate = System.currentTimeMillis()
                        dp.show()
                    }
                    else -> {
                        prefs.battReplaced = 0L
                        AppLog.i("Health", "battery replacement mark removed")
                        toast("Removed – all charges count again")
                        rebuildUi(); selectTab(2)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setBattReplaced(t: Long) {
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = t
        c.set(java.util.Calendar.HOUR_OF_DAY, 0); c.set(java.util.Calendar.MINUTE, 0)
        c.set(java.util.Calendar.SECOND, 0); c.set(java.util.Calendar.MILLISECOND, 0)
        prefs.battReplaced = c.timeInMillis
        val d = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(c.timeInMillis))
        AppLog.i("Health", "battery replaced on $d – health counts charges from then")
        android.app.AlertDialog.Builder(this)
            .setTitle("New battery from $d")
            .setMessage("Health and the capacity trend now count only charges from $d.\n\n" +
                "Tip: for the first readings, use the battery down to about 10 % and charge to 100 % in one go, once or twice. " +
                "That also lets Android's own battery gauge learn the new battery.\n\n" +
                "If the new battery has a different capacity, set it in Settings → Monitoring & battery → Design capacity.")
            .setPositiveButton("OK", null)
            .show()
        rebuildUi(); selectTab(2)
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_RESTORE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            Thread {
                val n = Backup.import(this, uri)
                runOnUiThread {
                    toast(if (n >= 0) "Restored $n sessions" else "Not a ChargeLog backup")
                    rebuildUi()
                    loadHistory()
                }
            }.start()
        }
    }

    private fun appVersion(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }
}
