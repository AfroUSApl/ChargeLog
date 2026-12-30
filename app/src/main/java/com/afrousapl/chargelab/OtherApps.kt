package com.afrousapl.chargelab

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File

/**
 * The developer's other apps (Settings → About → More apps). Each one publishes the same
 * update.json as ChargeLog on its GitHub releases, so the latest version can be shown, downloaded,
 * checked against its SHA-256 and installed with Android's normal installer.
 */
object OtherApps {
    class App(val name: String, val icon: String, val pkg: String, val repo: String, val apk: String, val about: String, val altApk: String? = null) {
        val manifest get() = "https://github.com/AfroUSApl/$repo/releases/latest/download/update.json"
        val page get() = "https://github.com/AfroUSApl/$repo"
    }

    val all = listOf(
        App("ChargeLog", "⚡", "com.afrousapl.chargelab", "ChargeLog", "ChargeLog.apk",
            "This app. Charging and battery monitor: live watts, real battery health, every charge saved, AirPods battery."),
        App("Watch9", "⌚", "com.afrousapl.watch9", "Watch9", "Watch9.apk",
            "Companion app for the \"Watch 9\" smartwatch: health data, reminders and watch faces. Works on older phones too. No account, no cloud."),
        // repository renamed S5Vacuum → Vacuum; the APK may follow, so both file names are tried
        App("Vacuum", "🧹", "com.afrousapl.s5vacuum", "Vacuum", "S5Vacuum.apk",
            "Remote for robot vacuums running Valetudo (made for the Roborock S5 Max): clean rooms or zones, manual control, maintenance. Talks to the robot on your home network – no cloud.",
            altApk = "Vacuum.apk"),
        App("Polperro 30L", "💧", "com.afrousapl.polperro30l", "Polperro30L", "Polperro30L.apk",
            "Remote for the Polperro L30 dehumidifier, laid out like its front panel: modes, humidity, schedules. Home network only – no cloud account."),
    )

    /** Latest versions found this session (package → info). */
    val latest = HashMap<String, Updater.Info>()

    /** Installed version name, or null when the app isn't installed. */
    fun installed(ctx: Context, pkg: String): Pair<Long, String>? = try {
        val pi = ctx.packageManager.getPackageInfo(pkg, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
        code to (pi.versionName ?: "")
    } catch (_: Exception) {
        null
    }

    fun file(ctx: Context, app: App) = File(ctx.cacheDir, "app_${app.repo}.apk")

    /** Running install for each package (session id), and who to tell when it ends. */
    val sessions = HashMap<Int, String>()
    @Volatile
    var onResult: ((pkg: String, ok: Boolean, msg: String) -> Unit)? = null

    /** Hands the downloaded APK to Android's installer. Android asks the user to confirm. */
    fun install(ctx: Context, app: App, f: File): Int {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(app.pkg)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            f.inputStream().use { input ->
                s.openWrite("base.apk", 0, f.length()).use { out ->
                    input.copyTo(out)
                    s.fsync(out)
                }
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(
                ctx, 1000 + id, Intent(ctx, OtherInstallReceiver::class.java).setPackage(ctx.packageName), flags
            )
            sessions[id] = app.pkg
            AppLog.i("Apps", "${app.name} handed to Android (install $id)")
            s.commit(pending.intentSender)
        }
        return id
    }
}

class OtherInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
        val pkg = OtherApps.sessions[id] ?: return
        AppLog.i("Apps", "Android's answer for $pkg (install $id): $st $msg")
        when (st) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                try {
                    confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                } catch (e: Exception) {
                    OtherApps.sessions.remove(id)
                    OtherApps.onResult?.invoke(pkg, false, "Android didn't show the install question: ${e.message}")
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                OtherApps.sessions.remove(id)
                OtherApps.onResult?.invoke(pkg, true, "Installed ✓")
            }
            else -> {
                OtherApps.sessions.remove(id)
                val text = when (st) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "Install cancelled"
                    PackageInstaller.STATUS_FAILURE_CONFLICT ->
                        "A copy signed differently is already installed (e.g. a local build). Uninstall it first, then try again."
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Not compatible with this phone"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough storage"
                    else -> "Install failed: ${msg.ifBlank { "unknown error" }}"
                }
                OtherApps.onResult?.invoke(pkg, false, text)
            }
        }
    }
}
