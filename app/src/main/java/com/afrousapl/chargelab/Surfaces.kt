package com.afrousapl.chargelab

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import kotlin.math.abs

/** Look of the overlay bubble – shared by the real overlay and the live preview in Settings. */
object BubbleStyle {
    class Views(val root: LinearLayout, val main: TextView, val sub: TextView, val badge: TextView)

    /** 0 pill, 1 rounded, 2 circle, 3 text only */
    val SHAPES = listOf("Pill", "Rounded", "Circle", "Text only")
    val SIZES = listOf("Small", "Medium", "Large", "XL")
    private val SCALE = floatArrayOf(0.8f, 1.0f, 1.3f, 1.65f)

    fun build(ctx: Context, prefs: Prefs): Views {
        val d = ctx.resources.displayMetrics.density
        val k = SCALE[prefs.ovSize.coerceIn(0, 3)]
        val shape = prefs.ovShape
        val alpha = (prefs.ovOpacity.coerceIn(30, 100) * 255 / 100)
        val box = LinearLayout(ctx).apply {
            orientation = if (prefs.ovOneLine) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val ph = (if (shape == 2) 10 else 12) * d * k
            val pv = (if (shape == 2) 10 else 6) * d * k
            setPadding(ph.toInt(), pv.toInt(), ph.toInt(), pv.toInt())
            background = if (shape == 3) null else GradientDrawable().apply {
                setColor((alpha shl 24) or 0x101014)
                if (shape == 2) this.shape = GradientDrawable.OVAL
                else cornerRadius = (if (shape == 0) 100f else 14f) * d * k
                setStroke((1 * d).toInt(), (minOf(255, alpha) shl 24) or 0x2A2A32)
            }
        }
        val main = TextView(ctx).apply {
            textSize = 17f * k
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            if (shape == 3) setShadowLayer(4f * d, 0f, 1f * d, 0xE6000000.toInt())
        }
        val sub = TextView(ctx).apply {
            textSize = 11f * k
            gravity = Gravity.CENTER
            setTextColor(if (shape == 3) 0xFFFFFFFF.toInt() else 0xFFB0B4BE.toInt())
            if (shape == 3) setShadowLayer(4f * d, 0f, 1f * d, 0xE6000000.toInt())
            if (prefs.ovOneLine) setPadding((8 * d * k).toInt(), 0, 0, 0)
        }
        val badge = TextView(ctx).apply {
            textSize = 10f * k; setTextColor(0xFF101014.toInt()); typeface = Typeface.DEFAULT_BOLD
            setPadding((6 * d).toInt(), (1 * d).toInt(), (6 * d).toInt(), (1 * d).toInt())
            background = GradientDrawable().apply { setColor(0xFFFFB547.toInt()); cornerRadius = 8 * d }
            visibility = android.view.View.GONE
        }
        box.addView(main)
        box.addView(sub)
        box.addView(badge, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            if (prefs.ovOneLine) leftMargin = (6 * d).toInt() else topMargin = (3 * d).toInt()
        })
        if (shape == 2) {
            // circle: square size that fits the content
            box.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
                android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
            )
            val side = maxOf((72 * d * k).toInt(), box.measuredWidth.coerceAtMost((150 * d * k).toInt()))
            box.minimumWidth = side; box.minimumHeight = side
        }
        return Views(box, main, sub, badge)
    }

    /** Fill the bubble with live values according to the chosen content options. */
    fun bind(v: Views, prefs: Prefs, s: Sample?, w: Double, updateName: String?) {
        if (s == null) {
            v.main.text = "— W"; v.sub.text = "waiting…"; return
        }
        val charging = s.plugged > 0
        v.main.text = (if (w.isNaN()) "—" else fmt(Math.abs(w), 1)) + " W"
        v.main.setTextColor(
            when {
                prefs.ovColorMode == 1 -> 0xFFFFFFFF.toInt()
                charging -> 0xFF3DDC97.toInt()
                else -> 0xFFFFB547.toInt()
            }
        )
        val parts = ArrayList<String>()
        if (prefs.ovPct) parts.add("${s.pct}%")
        if (prefs.ovTemp) parts.add("${fmt(s.battTemp, 1)}°C")
        if (prefs.ovAmps) parts.add("${fmt(Math.abs(s.amp), 2)} A")
        if (prefs.ovVolts) parts.add("${fmt(s.volt, 2)} V")
        if (prefs.ovTime) {
            if (charging && s.ttfSec > 0) parts.add("full ${shortMin(s.ttfSec)}")
            else if (!charging) {
                val left = Drain.timeLeftMs(s.pct, ChargeControl.capacityMah)
                if (left > 0) parts.add("${shortMin(left / 1000)} left")
            }
        }
        if (prefs.ovCpu && !s.cpuTemp.isNaN()) parts.add("CPU ${fmt(s.cpuTemp, 0)}°")
        if (prefs.ovPhase) {
            if (ChargeControl.paused) parts.add("⏸") else if (SlowMode.active) parts.add("🌙")
        }
        if (prefs.apOn && prefs.apOverlay) AirPods.short(prefs.apCase, prefs.apLowest).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        v.sub.text = parts.joinToString(" · ")
        v.sub.visibility = if (parts.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        val upd = (prefs.ovBadge || updateName?.endsWith("%") == true) && !updateName.isNullOrBlank()
        v.badge.visibility = if (upd) android.view.View.VISIBLE else android.view.View.GONE
        if (upd) v.badge.text = "⬆ $updateName"
    }

    private fun shortMin(sec: Long): String {
        val m = (sec + 59) / 60
        return if (m >= 60) "${m / 60}h${String.format(java.util.Locale.US, "%02d", m % 60)}" else "${m}m"
    }

    /** A sample used by the preview when no live reading exists yet. */
    fun demoSample(): Sample = Sample(
        System.currentTimeMillis(), 72, 4.31, 1.62, 6.98, 33.2, 36.0, 46.3, Double.NaN, 2, 1260,
        2, true, false, "Super Fast Charging · 25W", true
    )
}

/** Floating bubble over other apps. Lives inside MonitorService (main thread). */
class Overlay(private val ctx: Context, private val prefs: Prefs) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: LinearLayout? = null
    private var views: BubbleStyle.Views? = null
    private var lp: WindowManager.LayoutParams? = null
    private var builtVersion = -1
    private val myCode = Updater.currentCode(ctx)
    private fun updateReady() = prefs.updateAvailCode > myCode

    companion object {
        /** Human-readable overlay state, shown in Settings for troubleshooting. */
        @Volatile
        var status = "Monitor service not running"

        /** Shows a test bubble for 6 s from any context. Returns null on success or the error text. */
        fun test(ctx: Context): String? {
            if (!Settings.canDrawOverlays(ctx)) return "Settings.canDrawOverlays() = false (permission not seen by the app)"
            val app = ctx.applicationContext
            val wm = app.getSystemService(WindowManager::class.java)
            val d = app.resources.displayMetrics.density
            val tv = TextView(app).apply {
                text = "ChargeLog test bubble ✓"
                textSize = 16f
                setTextColor(0xFF3DDC97.toInt())
                setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
                background = GradientDrawable().apply { setColor(0xE6101014.toInt()); cornerRadius = 18 * d }
            }
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.CENTER }
            return try {
                wm.addView(tv, p)
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    try { wm.removeView(tv) } catch (_: Exception) {}
                }, 6000)
                null
            } catch (e: Exception) {
                e.javaClass.simpleName + ": " + (e.message ?: "")
            }
        }
    }

    fun update(s: Sample?, w: Double) {
        val landscape = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val reason = when {
            !prefs.overlay -> "Off"
            !Settings.canDrawOverlays(ctx) -> "Waiting for 'Appear on top' permission"
            s == null -> "Waiting for first battery reading"
            prefs.overlayOnlyCharging && s.plugged == 0 -> "Hidden – shows only while charging"
            prefs.ovHideLandscape && landscape -> "Hidden in landscape"
            prefs.ovHideFull && s.plugged > 0 && (s.full || s.pct >= 100) -> "Hidden – battery full"
            else -> null
        }
        if (reason != null) {
            status = reason
            hide(); return
        }
        // style changed in Settings → rebuild the bubble
        if (view != null && builtVersion != prefs.ovStyleVersion) hide()
        if (view == null) show()
        val v = views ?: return
        val dl = Updater.downloadPct
        BubbleStyle.bind(v, prefs, s, w, if (dl in 0..100) "$dl%" else if (updateReady()) prefs.updateAvailName else null)
    }

    /** Usable screen size in pixels for the current rotation. */
    private fun screen(): Pair<Int, Int> {
        return if (android.os.Build.VERSION.SDK_INT >= 30) {
            val r = wm.currentWindowMetrics.bounds
            Pair(r.width(), r.height())
        } else {
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Pair(dm.widthPixels, dm.heightPixels)
        }
    }

    private fun viewSize(): Pair<Int, Int> {
        val v = view ?: return Pair(0, 0)
        val w = if (v.width > 0) v.width else v.measuredWidth
        val h = if (v.height > 0) v.height else v.measuredHeight
        return Pair(w, h)
    }

    /** Put the bubble at its saved relative position, always fully on screen. */
    private fun place(p: WindowManager.LayoutParams) {
        val (sw, sh) = screen()
        val (vw, vh) = viewSize()
        val maxX = (sw - vw).coerceAtLeast(0)
        val maxY = (sh - vh).coerceAtLeast(0)
        var fx = prefs.overlayFx
        var fy = prefs.overlayFy
        if (fx < 0f || fy < 0f) {
            fx = if (maxX > 0) (prefs.overlayX.toFloat() / maxX).coerceIn(0f, 1f) else 0.05f
            fy = if (maxY > 0) (prefs.overlayY.toFloat() / maxY).coerceIn(0f, 1f) else 0.15f
            prefs.overlayFx = fx; prefs.overlayFy = fy
        }
        p.x = (fx * maxX).toInt().coerceIn(0, maxX)
        p.y = (fy * maxY).toInt().coerceIn(0, maxY)
    }

    /** Called on rotation / screen-size change and after the bubble's size changes. */
    fun reposition() {
        val v = view ?: return
        val p = lp ?: return
        val ox = p.x; val oy = p.y
        place(p)
        if (p.x != ox || p.y != oy) try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun show() {
        val d = ctx.resources.displayMetrics.density
        val v = BubbleStyle.build(ctx, prefs)
        BubbleStyle.bind(v, prefs, Monitor.last ?: BubbleStyle.demoSample(), Monitor.smoothW, null)
        val box = v.root
        box.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
        )
        // locked + no tap action = touches pass straight through to the app underneath
        val passThrough = prefs.ovLock && !prefs.ovTapOpen
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (passThrough) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        if (passThrough && android.os.Build.VERSION.SDK_INT >= 31) {
            // Android 12+ only passes touches through windows that are mostly transparent
            params.alpha = minOf(params.alpha, 0.8f)
        }
        view = box
        place(params)
        box.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if (r - l != orr - ol || b - t != ob - ot) box.post { reposition() }
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        box.setOnTouchListener { vw, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!prefs.ovLock) {
                        val dx = e.rawX - downX; val dy = e.rawY - downY
                        if (abs(dx) > 8 * d || abs(dy) > 8 * d) moved = true
                        val (sw, sh) = screen()
                        params.x = (startX + dx.toInt()).coerceIn(0, (sw - vw.width).coerceAtLeast(0))
                        params.y = (startY + dy.toInt()).coerceIn(0, (sh - vw.height).coerceAtLeast(0))
                        try { wm.updateViewLayout(vw, params) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        val (sw, sh) = screen()
                        prefs.overlayFx = (params.x.toFloat() / (sw - vw.width).coerceAtLeast(1)).coerceIn(0f, 1f)
                        prefs.overlayFy = (params.y.toFloat() / (sh - vw.height).coerceAtLeast(1)).coerceIn(0f, 1f)
                    } else if (prefs.ovTapOpen || updateReady()) {
                        val i = Intent(ctx, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        if (updateReady()) i.action = Updater.ACTION_CHECK
                        ctx.startActivity(i)
                    }
                }
            }
            true
        }
        try {
            wm.addView(box, params)
            views = v; lp = params; builtVersion = prefs.ovStyleVersion
            status = "Showing ✓"
        } catch (e: Exception) {
            view = null
            status = "Error: " + e.javaClass.simpleName + ": " + (e.message ?: "")
        }
    }

    fun hide() {
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null; views = null; lp = null
    }
}

/** What the status-bar text shows and how it looks – shared by the real text and the preview. */
object StatusStyle {
    val POSITIONS = listOf("After clock", "Right of camera", "Left of camera", "Before icons", "Centre")
    /** index = stored value; 1 "Default" = green while charging, amber on battery */
    val COLOURS = listOf("White", "Default", "Green", "Amber", "Black", "Auto")
    /** order shown in the dropdown */
    val COLOUR_ORDER = listOf(1, 0, 2, 3, 4, 5)
    val BACKGROUNDS = listOf("None", "Colour pill", "Dark pill", "Light pill")

    /** true = the app on screen has a light status bar (dark icons); null = unknown. Root only. */
    @Volatile var lightBar: Boolean? = null
    @Volatile var probeInfo = "Auto colour not checked yet"

    /**
     * Asks Android (root) whether the status bar currently has dark icons, i.e. a light background.
     * Reads the window manager's last status-bar appearance; returns null if this phone doesn't report it.
     */
    fun probe(): Boolean? {
        val out = Root.exec("dumpsys window policy 2>/dev/null | grep -m4 -iE 'LastAppearance|AppearanceRegion|LastStatusBarAppearance'")
            ?: return null
        val txt = out.joinToString(" ")
        if (txt.isBlank()) {
            probeInfo = "This phone doesn't report the status bar colour – use a background pill instead"
            return null
        }
        val region = Regex("AppearanceRegion\\{([^}]*)").find(txt)?.groupValues?.get(1)
        val light = if (region != null) region.contains("LIGHT_STATUS_BARS") else {
            val hex = Regex("LastAppearance=(0x)?([0-9a-fA-F]+)").find(txt)?.groupValues?.get(2)
            if (hex != null) (hex.toLong(16) and 0x8L) != 0L else txt.contains("LIGHT_STATUS_BARS")
        }
        probeInfo = "Auto colour: " + (if (light) "light status bar detected → black text" else "dark status bar detected → status colour")
        return light
    }

    /** Pill behind the text (null = transparent). Inset vertically so it sits inside the bar. */
    fun background(ctx: Context, prefs: Prefs, s: Sample?, barH: Int, textH: Int): android.graphics.drawable.Drawable? {
        val d = ctx.resources.displayMetrics.density
        val col = when (prefs.sbBg) {
            1 -> if (s != null && s.plugged > 0) 0xFF3DDC97.toInt() else 0xFFFFB547.toInt()
            2 -> 0xD9000000.toInt()
            3 -> 0xF2FFFFFF.toInt()
            else -> return null
        }
        val g = GradientDrawable().apply { setColor(col); cornerRadius = 100f * d }
        val inset = ((barH - textH - 4 * d) / 2).toInt().coerceAtLeast(0)
        return android.graphics.drawable.InsetDrawable(g, 0, inset, 0, inset)
    }

    const val ICON_WATTS = "⚡"
    const val ICON_BATT = "🔋"
    const val ICON_TEMP = "🌡"
    const val ICON_CPU = "🖥"
    const val ICON_TIME = "⏳"

    /** Status bar text, with black & white icons drawn in when that style is chosen. */
    fun styled(prefs: Prefs, s: Sample?, w: Double): CharSequence = MonoIcons.apply(text(prefs, s, w), s?.pct ?: 0)

    fun text(prefs: Prefs, s: Sample?, w: Double): String {
        if (s == null) return "— W"
        val mono = prefs.sbIcoStyle == 1
        val ICON_WATTS = if (mono) MonoIcons.WATTS.toString() else ICON_WATTS
        val ICON_BATT = if (mono) MonoIcons.BATT.toString() else ICON_BATT
        val ICON_TEMP = if (mono) MonoIcons.BATT_TEMP.toString() else ICON_TEMP
        val ICON_CPU = if (mono) MonoIcons.CPU.toString() else ICON_CPU
        val ICON_TIME = if (mono) MonoIcons.TIME.toString() else ICON_TIME
        val parts = ArrayList<String>()
        if (prefs.sbWatts) parts.add((if (prefs.sbIcoWatts) ICON_WATTS else "") + (if (w.isNaN()) "—" else fmt(Math.abs(w), 1)) + "W")
        if (prefs.sbPct) parts.add((if (prefs.sbIcoPct) ICON_BATT else "") + "${s.pct}%")
        if (prefs.sbTemp) parts.add((if (prefs.sbIcoTemp) ICON_TEMP else "") + "${fmt(s.battTemp, 0)}°")
        if (prefs.sbCpu && !s.cpuTemp.isNaN() && s.cpuTemp > 0) parts.add((if (prefs.sbIcoCpu) ICON_CPU else "CPU ") + "${fmt(s.cpuTemp, 0)}°")
        if (prefs.sbAmps) parts.add("${fmt(Math.abs(s.amp), 2)}A")
        if (prefs.sbVolts) parts.add("${fmt(s.volt, 2)}V")
        if (prefs.sbTime && s.plugged > 0 && s.ttfSec > 0) {
            val m = (s.ttfSec + 59) / 60
            parts.add((if (prefs.sbIcoTime) ICON_TIME else "") +
                if (m >= 60) "${m / 60}h${String.format(java.util.Locale.US, "%02d", m % 60)}" else "${m}m")
        }
        if (prefs.apOn && prefs.apStatusBar) AirPods.short(prefs.apCase, prefs.apLowest).takeIf { it.isNotEmpty() }?.let {
            parts.add(if (!prefs.sbIcoHead) it.removePrefix("🎧") else if (mono && it.startsWith("🎧")) MonoIcons.HEAD + it.removePrefix("🎧") else it)
        }
        if (parts.isEmpty()) parts.add((if (w.isNaN()) "—" else fmt(Math.abs(w), 1)) + "W")
        return parts.joinToString(if (prefs.sbCompact) " " else " · ")
    }

    fun colour(prefs: Prefs, s: Sample?): Int = when {
        prefs.sbBg == 1 -> 0xFF111111.toInt()
        prefs.sbBg == 3 -> 0xFF111111.toInt()
        prefs.sbColour == 5 -> if (lightBar == true) 0xFF111111.toInt()
            else if (s != null && s.plugged > 0) 0xFF3DDC97.toInt() else 0xFFFFB547.toInt()
        else -> baseColour(prefs, s)
    }

    private fun baseColour(prefs: Prefs, s: Sample?): Int = when (prefs.sbColour) {
        1 -> if (s != null && s.plugged > 0) 0xFF3DDC97.toInt() else 0xFFFFB547.toInt()
        2 -> 0xFF3DDC97.toInt()
        3 -> 0xFFFFB547.toInt()
        4 -> 0xFF111111.toInt()
        else -> 0xFFFFFFFF.toInt()
    }

    /** Watts drawn as a white status-bar notification icon (the system tints it). */
    fun iconBitmap(ctx: Context, w: Double): android.graphics.Bitmap {
        val d = ctx.resources.displayMetrics.density
        val size = (24 * d).toInt().coerceAtLeast(24)
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); textAlign = android.graphics.Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val num = if (w.isNaN()) "—" else if (Math.abs(w) >= 10) Math.round(Math.abs(w)).toString() else fmt(Math.abs(w), 1)
        p.textSize = size * (if (num.length >= 3) 0.52f else 0.62f)
        c.drawText(num, size / 2f, size * 0.58f, p)
        p.textSize = size * 0.36f
        p.typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        c.drawText("W", size / 2f, size * 0.95f, p)
        return bmp
    }
}

/**
 * Text drawn in the status-bar row (an untouchable, transparent overlay window at the very top).
 * Positions: after the clock, either side of the camera cutout, or before the right-hand icons;
 * fine-tuned by the user because icon widths differ between phones.
 */
class StatusText(private val ctx: Context, private val prefs: Prefs) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var tv: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var builtVersion = -1
    private var bgKey = ""
    private var lastPct = -1
    /** false while an app hides the status bar (full-screen video, games) */
    @Volatile private var barVisible = true
    /** when the status bar was last reported hidden (watchdog against missed updates) */
    private var hiddenSince = 0L

    companion object {
        @Volatile var status = "Off"
    }

    private fun statusBarHeight(): Int {
        val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) ctx.resources.getDimensionPixelSize(id) else (24 * ctx.resources.displayMetrics.density).toInt()
    }

    private fun screenW(): Int = if (android.os.Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.width()
    else { val dm = android.util.DisplayMetrics(); @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm); dm.widthPixels }

    /** Camera cutout rectangle in the top edge, if any (respects the user's Camera setting). */
    private fun cutout(): android.graphics.Rect? {
        val d = ctx.resources.displayMetrics.density
        when (prefs.sbCamera) {
            2 -> return null
            1 -> { val c = screenW() / 2; return android.graphics.Rect(c - (12 * d).toInt(), 0, c + (12 * d).toInt(), (24 * d).toInt()) }
        }
        return try {
            val dc = if (android.os.Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.windowInsets.displayCutout
            else @Suppress("DEPRECATION") wm.defaultDisplay.cutout
            dc?.boundingRects?.firstOrNull { it.top <= 0 + 5 && it.width() < screenW() / 2 }
        } catch (_: Exception) {
            null
        }
    }

    fun update(s: Sample?, w: Double) {
        val landscape = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        // re-read the current insets every time, in case an update was missed
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            tv?.rootWindowInsets?.let { barVisible = it.isVisible(android.view.WindowInsets.Type.statusBars()) }
        }
        val now = System.currentTimeMillis()
        if (barVisible) hiddenSince = 0L else if (hiddenSince == 0L) hiddenSince = now
        // watchdog: hidden "full screen" for over 10 minutes → rebuild the window to get fresh insets
        if (!barVisible && now - hiddenSince > 10 * 60_000L) {
            hide()
            barVisible = true
            hiddenSince = 0L
        }
        val reason = when {
            !prefs.sbOn -> "Off"
            !Settings.canDrawOverlays(ctx) -> "Waiting for 'Appear on top' permission"
            s == null -> "Waiting for first battery reading"
            prefs.sbOnlyCharging && s.plugged == 0 -> "Hidden – shows only while charging"
            prefs.sbHideLandscape && landscape -> "Hidden in landscape"
            prefs.sbHideFullscreen && !barVisible -> "Hidden – an app is full screen"
            else -> null
        }
        if (reason != null) {
            status = reason
            // full screen: keep the window VISIBLE but fully transparent, so Android keeps sending
            // status-bar updates and the text comes back when the bar does (INVISIBLE stopped them)
            if (reason.startsWith("Hidden – an app")) tv?.alpha = 0f else hide()
            return
        }
        if (tv != null && builtVersion != prefs.ovStyleVersion) hide()
        if (tv == null) show()
        val t = tv ?: return
        StatusBarScout.onChange = { reposition() }
        t.visibility = android.view.View.VISIBLE
        t.alpha = 1f
        val txt = StatusStyle.styled(prefs, s, w)
        if (t.text.toString() != txt.toString() || (s != null && s.pct != lastPct)) {
            lastPct = s?.pct ?: -1
            t.text = txt
            t.post { reposition() }
        }
        t.setTextColor(StatusStyle.colour(prefs, s))
        val key = "${prefs.sbBg}:${s?.plugged?.let { it > 0 }}"
        if (key != bgKey) {
            bgKey = key
            val fm = t.paint.fontMetrics
            t.background = StatusStyle.background(ctx, prefs, s, statusBarHeight(), (fm.descent - fm.ascent).toInt())
            val padH = if (prefs.sbBg > 0) (7 * ctx.resources.displayMetrics.density).toInt() else (2 * ctx.resources.displayMetrics.density).toInt()
            t.setPadding(padH, 0, padH, 0)
            t.post { reposition() }
        }
    }

    private fun show() {
        val d = ctx.resources.displayMetrics.density
        val h = statusBarHeight()
        val t = TextView(ctx).apply {
            textSize = prefs.sbFontSize.toFloat()
            typeface = Typeface.create(if (prefs.sbBold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setPadding((2 * d).toInt(), 0, (2 * d).toInt(), 0)
            if (prefs.sbShadow) setShadowLayer(2.5f * d, 0f, 0.5f * d, 0xB0000000.toInt())
            text = StatusStyle.styled(prefs, Monitor.last, Monitor.smoothW)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0; y = 0
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                setFitInsetsTypes(0)
            } else if (android.os.Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            // untouchable windows must be partly see-through on Android 12+ (text stays crisp)
            if (android.os.Build.VERSION.SDK_INT >= 31) alpha = 0.8f
        }
        // full-screen detection: the status bar inset disappears when an app hides it
        t.setOnApplyWindowInsetsListener { v, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                barVisible = insets.isVisible(android.view.WindowInsets.Type.statusBars())
            }
            v.onApplyWindowInsets(insets)
        }
        try {
            wm.addView(t, params)
            tv = t; lp = params; builtVersion = prefs.ovStyleVersion
            status = "Showing ✓"
            t.post { reposition() }
        } catch (e: Exception) {
            tv = null
            status = "Error: " + e.javaClass.simpleName + ": " + (e.message ?: "")
        }
    }

    /** Recalculate x for the chosen position (also after rotation or a text-width change). */
    fun reposition() {
        val t = tv ?: return
        val p = lp ?: return
        val d = ctx.resources.displayMetrics.density
        val sw = screenW()
        val tw = if (t.width > 0) t.width else t.paint.measureText(t.text.toString()).toInt() + (4 * d).toInt()
        val cut = cutout()
        val off = (prefs.sbOffset * d).toInt()
        val smart = prefs.sbSmart && StatusBarScout.fresh
        val gap = (6 * d).toInt()
        // no camera: the camera-side positions fall back to the centre
        val pos = if (cut == null && (prefs.sbPosition == 1 || prefs.sbPosition == 2)) 4 else prefs.sbPosition
        var x = when (pos) {
            1 -> cut!!.right + gap
            2 -> cut!!.left - gap - tw
            3 -> if (smart) StatusBarScout.rightStart - gap - tw else sw - (prefs.sbRightIcons * d).toInt() - tw
            4 -> (sw - tw) / 2
            else -> if (smart) StatusBarScout.leftEnd + gap else (66 * d).toInt()   // estimate: padding + "23:59"
        }
        x = (x + off).coerceIn(0, (sw - tw).coerceAtLeast(0))
        val h = statusBarHeight()
        if (p.x != x || p.height != h) {
            p.x = x; p.height = h
            try { wm.updateViewLayout(t, p) } catch (_: Exception) {}
        }
    }

    fun hide() {
        tv?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        tv = null; lp = null; bgKey = ""
        barVisible = true; hiddenSince = 0L
    }
}

/** Home-screen widget: watts, % and status. Pushed from MonitorService. */
class ChargeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        push(context, Monitor.last, Monitor.smoothW, true)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: android.os.Bundle) {
        push(context, Monitor.last, Monitor.smoothW, true)   // resized: redraw at the new size
    }

    companion object {
        private var lastPush = 0L

        fun push(ctx: Context, s: Sample?, w: Double, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastPush < 5000) return
            lastPush = now
            try {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, ChargeWidget::class.java))
                if (ids.isEmpty()) return
                val prefs = Prefs(ctx)
                val data = WidgetArt.data(s, w, prefs)
                val dens = ctx.resources.displayMetrics.density
                val pi = PendingIntent.getActivity(
                    ctx, 10, Intent(ctx, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                for (id in ids) {
                    val o = mgr.getAppWidgetOptions(id)
                    val portrait = ctx.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
                    var wDp = o.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
                    var hDp = o.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                    if (wDp <= 0) wDp = 180
                    if (hDp <= 0) hDp = 70
                    // keep the picture small enough to send to the launcher (≈ 640 KB)
                    var scale = dens
                    val px = wDp * hDp * scale * scale
                    if (px > 160_000f) scale *= Math.sqrt(160_000.0 / px).toFloat()
                    val bmp = WidgetArt.render(prefs, data, (wDp * scale).toInt(), (hDp * scale).toInt(), scale)
                    val rv = RemoteViews(ctx.packageName, R.layout.widget)
                    rv.setImageViewBitmap(R.id.w_img, bmp)
                    rv.setOnClickPendingIntent(R.id.w_root, pi)
                    mgr.updateAppWidget(id, rv)
                }

            } catch (_: Exception) {
            }
        }
    }
}

/** Quick Settings tile: shows watts and %, tap starts/stops monitoring, long-press opens the app. */
class ChargeTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (Monitor.running) MonitorService.stop(this, "Quick Settings tile") else MonitorService.start(this, "Quick Settings tile")
        qsTile?.let {
            it.state = if (Monitor.running) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            it.updateTile()
        }
    }

    private fun refresh() {
        val t = qsTile ?: return
        val s = Monitor.last
        t.icon = Icon.createWithResource(this, R.drawable.ic_bolt)
        if (!Monitor.running || s == null) {
            t.state = Tile.STATE_INACTIVE
            t.label = "ChargeLog"
            t.subtitle = if (Monitor.running) "Starting…" else "Off"
        } else {
            val w = if (Monitor.smoothW.isNaN()) s.watt else Monitor.smoothW
            t.state = Tile.STATE_ACTIVE
            t.label = (if (w.isNaN()) "—" else fmt(Math.abs(w), 1)) + " W"
            t.subtitle = "${s.pct}% · " + if (s.plugged > 0) "charging" else "on battery"
        }
        t.updateTile()
    }

    companion object {
        private var last = 0L

        fun request(ctx: Context, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - last < 5000) return
            last = now
            try {
                requestListeningState(ctx, ComponentName(ctx, ChargeTile::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
