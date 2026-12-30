package com.afrousapl.chargelab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Self-updater. Reads a small JSON manifest from any HTTPS address (GitHub release, your own
 * website, or a read-only Nextcloud share):
 *
 *   { "versionCode": 6, "versionName": "2.1", "apk": "ChargeLog.apk", "sha256": "…", "notes": "…" }
 *
 * "apk" may be relative to the manifest URL or absolute. Android itself refuses an APK that is
 * not signed with the same key as the installed app, so a tampered file can't be installed.
 */
object Updater {
    const val GITHUB_URL = "https://github.com/AfroUSApl/ChargeLog/releases/latest/download/update.json"
    const val ACTION_INSTALL = "com.afrousapl.chargelab.INSTALL_UPDATE"
    const val ACTION_CHECK = "com.afrousapl.chargelab.CHECK_UPDATE"
    const val ACTION_WHATS_NEW = "com.afrousapl.chargelab.WHATS_NEW"
    private const val CH = "updates"
    private const val NOTIF_ID = 20

    class Info(val code: Long, val name: String, val apkUrl: String, val sha256: String, val notes: String, val size: Long = 0)

    class Cancelled : Exception("Download cancelled")

    @Volatile
    var status = ""
    /** 0–100 while downloading, -1 otherwise (shown in the overlay badge) */
    @Volatile
    var downloadPct = -1
    @Volatile
    var cancelRequested = false

    /** The install that is running, or -1. */
    @Volatile
    var session = -1
    /** Android is showing its own "Update this app?" question. */
    @Volatile
    var asked = false
    /** Set while the install window is open: gets the error text when the install fails. */
    @Volatile
    var onFailed: ((String) -> Unit)? = null

    fun currentCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (_: Exception) {
        0L
    }

    fun currentName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    /** Opens a connection; supports https://user:pass@host/… (e.g. Nextcloud share token) as Basic auth. */
    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        var redirects = 0
        while (true) {
            val clean = if (u.userInfo != null) URL(u.protocol, u.host, u.port, u.file) else u
            val c = clean.openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "ChargeLog-Updater")
            u.userInfo?.let {
                val token = Base64.encodeToString(java.net.URLDecoder.decode(it, "UTF-8").toByteArray(), Base64.NO_WRAP)
                c.setRequestProperty("Authorization", "Basic $token")
            }
            val code = c.responseCode
            if (code in 300..399 && redirects < 6) {
                val loc = c.getHeaderField("Location") ?: throw Exception("Redirect without location")
                c.disconnect()
                u = URL(URL(clean.toString()), loc)   // cross-host redirects drop credentials
                redirects++
                continue
            }
            if (code !in 200..299) {
                c.disconnect()
                throw Exception("HTTP $code from ${clean.host}")
            }
            return c
        }
    }

    /**
     * Fetches the manifest. The GitHub repository was renamed ChargeLab → ChargeLog, so a saved old
     * address is moved to the new one, and if one name fails the other is tried.
     */
    fun fetch(manifestUrl: String, defaultApk: String = "ChargeLog.apk"): Info {
        val primary = manifestUrl.replace("/AfroUSApl/ChargeLab/", "/AfroUSApl/ChargeLog/")
        return try {
            fetchOne(primary, defaultApk)
        } catch (e: Exception) {
            val other = when {
                primary.contains("/AfroUSApl/ChargeLog/") -> primary.replace("/AfroUSApl/ChargeLog/", "/AfroUSApl/ChargeLab/")
                else -> null
            } ?: throw e
            try { fetchOne(other, defaultApk) } catch (_: Exception) { throw e }
        }
    }

    private fun fetchOne(manifestUrl: String, defaultApk: String): Info {
        val c = open(manifestUrl)
        val text = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        c.disconnect()
        val o = JSONObject(text)
        val apk = o.optString("apkUrl").ifBlank { o.optString("apk", defaultApk) }
        val base = URL(manifestUrl)
        val apkUrl = if (apk.startsWith("http")) apk else URL(base, apk).toString()
        return Info(
            o.optLong("versionCode", 0), o.optString("versionName", "?"), fixUserInfoUrl(apkUrl, base),
            o.optString("sha256", "").lowercase(), o.optString("notes", ""), o.optLong("size", 0L)
        )
    }

    private fun fixUserInfoUrl(url: String, base: URL): String {
        if (base.userInfo == null) return url
        val u = URL(url)
        if (u.userInfo != null || u.host != base.host) return url
        val port = if (u.port > 0) ":${u.port}" else ""
        return "${u.protocol}://${base.userInfo}@${u.host}$port${u.file}"
    }

    fun apkFile(ctx: Context) = File(ctx.cacheDir, "update.apk")

    /** Downloads and verifies the APK. Throws on error. */
    /** progress(doneBytes, totalBytes) – totalBytes may be 0 if unknown */
    fun download(ctx: Context, info: Info, dest: File? = null, progress: ((Long, Long) -> Unit)? = null): File {
        val f = dest ?: apkFile(ctx)
        cancelRequested = false
        downloadPct = 0
        val c = open(info.apkUrl)
        val total = c.contentLengthLong.takeIf { it > 0 } ?: info.size
        val md = MessageDigest.getInstance("SHA-256")
        c.inputStream.use { input ->
            f.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastPct = -1
                while (true) {
                    if (cancelRequested) {
                        c.disconnect(); downloadPct = -1
                        throw Cancelled()
                    }
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    md.update(buf, 0, n)
                    done += n
                    val pct = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else -1
                    if (pct != lastPct) {
                        lastPct = pct
                        downloadPct = pct.coerceAtLeast(0)
                        progress?.invoke(done, total)
                    }
                }
            }
        }
        c.disconnect()
        downloadPct = -1
        val hash = md.digest().joinToString("") { "%02x".format(it) }
        if (info.sha256.isNotEmpty() && hash != info.sha256) {
            f.delete()
            throw Exception("Checksum mismatch – download corrupted")
        }
        // with a checksum the file is known to be right, whatever its size (some apps are only ~70 KB)
        if (info.sha256.isEmpty() && f.length() < 100_000) {
            f.delete()
            throw Exception("Downloaded file is too small – check the update address")
        }
        return f
    }

    /**
     * Silent install through root. Runs detached, because Android stops ChargeLog while it is
     * being replaced. With reopen = true the app is started again once the install finishes.
     * Returns null when the install was started, or the error text.
     */
    fun installRoot(ctx: Context, f: File, reopen: Boolean): String? {
        val pkg = ctx.packageName
        val tmp = "/data/local/tmp/chargelab_update.apk"
        val log = "/data/local/tmp/chargelab_install.log"
        val after = if (reopen) "am start -n $pkg/.MainActivity -a $ACTION_WHATS_NEW >/dev/null 2>&1" else "true"
        val cmd = "cp '${f.absolutePath}' $tmp && chmod 644 $tmp && " +
            "(nohup sh -c 'pm install -r -i $pkg $tmp > $log 2>&1; rm -f $tmp; " +
            "if grep -q Success $log; then sleep 1; $after; fi' >/dev/null 2>&1 &) ; echo started"
        val out = Root.exec(cmd) ?: return "Root not available"
        return if (out.any { it.contains("started") }) null else out.joinToString(" ").ifBlank { "Could not start the installer" }
    }

    /** Reads the result of the last root install (when the app is still alive afterwards = it failed). */
    fun rootInstallLog(): String =
        Root.exec("cat /data/local/tmp/chargelab_install.log 2>/dev/null")?.joinToString(" ")?.trim() ?: ""

    /** True while Android still has this install open. */
    fun isOpen(ctx: Context, id: Int): Boolean = ctx.packageManager.packageInstaller.getSessionInfo(id) != null

    /** Gives up on an install that hangs. */
    fun abandon(ctx: Context, id: Int, why: String) {
        if (session == id) session = -1
        try {
            ctx.packageManager.packageInstaller.abandonSession(id)
            AppLog.i("Update", "install $id stopped: $why")
        } catch (e: Exception) {
            AppLog.w("Update", "could not stop install $id: ${e.message}")
        }
    }

    /** Standard Android installer (shows a confirmation the first time). Call from the foreground. Returns the install's number. */
    fun installSession(ctx: Context, f: File): Int {
        val pi = ctx.packageManager.packageInstaller
        // installs left over from an earlier try can hold up the new one
        for (old in pi.mySessions) abandon(ctx, old.sessionId, "left over from an earlier try")
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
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
                ctx, id, Intent(ctx, InstallReceiver::class.java).setPackage(ctx.packageName), flags
            )
            session = id
            asked = false
            AppLog.i("Update", "file handed to Android (install $id)")
            s.commit(pending.intentSender)
        }
        return id
    }

    // ---- background check (called from MonitorService) ----

    fun backgroundCheck(ctx: Context, prefs: Prefs) {
        val url = prefs.updateUrl
        if (!prefs.updateAuto || url.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - prefs.lastUpdateCheck < 12 * 3_600_000L) return
        prefs.lastUpdateCheck = now
        Thread {
            try {
                val info = fetch(url)
                AppLog.i("Update", "checked: latest ${info.name} (code ${info.code}), installed code ${currentCode(ctx)}")
                if (info.code <= currentCode(ctx)) {
                    status = "Up to date"
                    prefs.updateAvailCode = 0; prefs.updateAvailName = ""
                    return@Thread
                }
                prefs.updateAvailCode = info.code.toInt(); prefs.updateAvailName = info.name
                var lastShown = -10
                val f = download(ctx, info) { done, total ->
                    val pct = if (total > 0) (done * 100 / total).toInt() else -1
                    if (pct >= lastShown + 5 || pct == 100) {
                        lastShown = pct
                        progressNotify(ctx, "Downloading ChargeLog ${info.name}", pct, done, total)
                    }
                }
                if (prefs.updateAutoInstall && Root.available == true) {
                    progressNotify(ctx, "Installing ChargeLog ${info.name}…", -1, 0, 0)
                    val err = installRoot(ctx, f, reopen = false)
                    if (err != null) notify(ctx, "ChargeLog ${info.name} ready", "Auto-install failed – tap to install", true)
                } else {
                    notify(ctx, "ChargeLog ${info.name} is ready", "Tap to install" + if (info.notes.isNotBlank()) " · ${info.notes}" else "", true)
                }
                status = "Version ${info.name} downloaded"
            } catch (e: Cancelled) {
                cancelNotification(ctx)
                status = "Download cancelled"
            } catch (e: Exception) {
                downloadPct = -1
                status = "Last check failed: ${e.message}"
                AppLog.w("Update", "check failed: ${e.message}")
            }
        }.start()
    }

    /** Notification with a progress bar (pct -1 = indeterminate). */
    fun progressNotify(ctx: Context, title: String, pct: Int, done: Long, total: Long) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val text = if (total > 0) "${mb(done)} / ${mb(total)} · $pct%" else ""
        val n = Notification.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, pct.coerceAtLeast(0), pct < 0)
            .build()
        nm.notify(NOTIF_ID, n)
    }

    fun mb(bytes: Long): String = String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)

    fun cancelNotification(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }

    fun notify(ctx: Context, title: String, text: String, tapToInstall: Boolean) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(ctx, MainActivity::class.java).setAction(if (tapToInstall) ACTION_INSTALL else Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(ctx, 21, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(NOTIF_ID, n)
    }
}

/** Receives the installer result; opens the system confirmation screen when Android asks for it. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        AppLog.i("Update", "Android's answer for install $id: $st ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}")
        // about an earlier try, which can be reported long after the update worked
        if (id != Updater.session && (Updater.session != -1 || st == PackageInstaller.STATUS_FAILURE_ABORTED)) return
        when (st) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                Updater.asked = true
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    try {
                        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                        Updater.notify(context, "ChargeLog update ready", "Tap to install", true)
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.status = "Updated ✓"
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown error"
                Updater.session = -1
                Updater.status = "Install failed: $msg"
                val text = if (st == PackageInstaller.STATUS_FAILURE_ABORTED) "The install was cancelled. Your current version is still in place." else msg
                Updater.onFailed?.invoke(text) ?: Updater.notify(context, "ChargeLog update failed", text, false)
            }
        }
    }
}
