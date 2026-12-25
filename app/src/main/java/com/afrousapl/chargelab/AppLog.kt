package com.afrousapl.chargelab

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small diagnostic log kept inside the app (Settings → System → Logs), so problems can be
 * reported without adb. Two files of ~256 KB each; the oldest is dropped.
 */
object AppLog {
    private const val MAX = 256 * 1024
    @Volatile private var dir: File? = null
    @Volatile var enabled = true
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.UK)
    private val lock = Any()
    private val lastByKey = HashMap<String, String>()

    fun init(ctx: Context) {
        if (dir == null) {
            dir = ctx.applicationContext.filesDir
            // crashes go into the log too
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                write("E", "Crash", "${t.name}: ${android.util.Log.getStackTraceString(e).take(3000)}")
                prev?.uncaughtException(t, e)
            }
        }
        enabled = Prefs(ctx).logOn
        readSystemDesignMah(ctx)
    }

    private fun file() = dir?.let { File(it, "chargelog.log") }
    private fun old() = dir?.let { File(it, "chargelog.1.log") }

    fun i(tag: String, msg: String) = write("I", tag, msg)
    fun w(tag: String, msg: String) = write("W", tag, msg)
    fun e(tag: String, msg: String, t: Throwable? = null) =
        write("E", tag, msg + (t?.let { " – ${it.javaClass.simpleName}: ${it.message}" } ?: ""))

    /** Logs only when the message for [key] changes (for values checked every few seconds). */
    fun change(tag: String, key: String, msg: String) {
        synchronized(lock) { if (lastByKey[key] == msg) return; lastByKey[key] = msg }
        i(tag, msg)
    }

    private fun write(level: String, tag: String, msg: String) {
        if (!enabled) return
        val f = file() ?: return
        val line = "${synchronized(fmt) { fmt.format(Date()) }} $level $tag: $msg\n"
        synchronized(lock) {
            try {
                if (f.length() > MAX) { old()?.delete(); f.renameTo(old()!!) }
                f.appendText(line)
            } catch (_: Exception) {}
        }
    }

    fun read(): String = synchronized(lock) {
        (old()?.takeIf { it.exists() }?.readText() ?: "") + (file()?.takeIf { it.exists() }?.readText() ?: "")
    }

    fun clear() = synchronized(lock) { file()?.delete(); old()?.delete(); lastByKey.clear() }

    fun size(): Long = (file()?.length() ?: 0L) + (old()?.length() ?: 0L)
}
