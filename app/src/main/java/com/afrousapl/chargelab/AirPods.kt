package com.afrousapl.chargelab

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * AirPods battery from Apple's "proximity pairing" Bluetooth LE broadcast (the data an iPhone
 * uses for its pop-up). Manufacturer id 76 (Apple), message type 0x07:
 *
 *   [0]=0x07 type · [1]=length · [2]=0x01 · [3..4]=model · [5]=status (bit 0x20: left/right order)
 *   [6]=pod batteries (two nibbles, 0–10 → ×10 %, 15 = unknown)
 *   [7]=high nibble charging flags (1 = first pod, 2 = second pod, 4 = case) · low nibble case battery
 */
object AirPods {
    @Volatile var left = -1
    @Volatile var right = -1
    @Volatile var case = -1
    @Volatile var chargingL = false
    @Volatile var chargingR = false
    @Volatile var chargingCase = false
    @Volatile var model = ""
    @Volatile var lastSeen = 0L
    @Volatile var caseSeen = 0L
    @Volatile var rssi = -999
    /** only these model ids are accepted (null = any) – set from your connected AirPods or your choice */
    @Volatile var allowed: Set<Int>? = null
    /** Accept broadcasts only while your own AirPods / Beats are connected to this phone (or just after). */
    @Volatile var onlyConnected = true
    /** last time AirPods / Beats were connected to this phone */
    @Volatile var ownConnectedAt = 0L
    private const val GRACE_MS = 3 * 60_000L      // catch the case reading after putting the buds away

    private fun ownConnected(): Boolean = Headsets.connectedNames.any {
        it.contains("AirPods", true) || it.contains("Beats", true) || it.contains("Powerbeats", true)
    }

    /** model id of the last ignored packet (someone else's headphones), for the detection test */
    @Volatile var lastIgnored = ""

    val FAMILY_PRO = setOf(0x0E20, 0x1420, 0x2420)
    val FAMILY_MAX = setOf(0x0A20, 0x1F20)
    val FAMILY_STD = setOf(0x0220, 0x0F20, 0x1320, 0x1920, 0x1B20)
    val FAMILY_BEATS = setOf(0x0320, 0x0B20, 0x0520, 0x1020, 0x0620, 0x0920, 0x1120, 0x1720, 0x1220)

    /** Choices for "My headphones" (0 = auto from the connected name). */
    val CHOICES = listOf(0, 0x0E20, 0x1420, 0x2420, 0x0220, 0x0F20, 0x1320, 0x1920, 0x1B20, 0x0A20)
    fun choiceLabel(id: Int): String = if (id == 0) "Auto" else MODELS[id] ?: "Model %04X".format(id)

    /** Which models to accept, from the setting or the name of the connected headphones. */
    fun updateAllowed(choice: Int, connectedNames: List<String>) {
        if (choice != 0) { allowed = setOf(choice); return }
        val n = connectedNames.firstOrNull { it.contains("AirPods", true) || it.contains("Beats", true) || it.contains("Powerbeats", true) }
        allowed = when {
            n == null -> allowed            // keep the last known family while not connected
            n.contains("Max", true) -> FAMILY_MAX
            n.contains("Pro", true) && n.contains("AirPods", true) -> FAMILY_PRO
            n.contains("AirPods", true) -> FAMILY_STD
            else -> FAMILY_BEATS
        }
    }

    /** called (main thread not guaranteed) when new data arrives */
    @Volatile var onUpdate: (() -> Unit)? = null

    /** recent broadcast, or an open direct connection (which only sends when a level changes) */
    val fresh: Boolean
        get() = lastSeen > 0 && (System.currentTimeMillis() - lastSeen < 60_000 ||
            (source == "direct" && AapClient.state.startsWith("Connected")))

    private val MODELS = mapOf(
        0x0220 to "AirPods", 0x0F20 to "AirPods (2nd gen)", 0x1320 to "AirPods (3rd gen)",
        0x1920 to "AirPods 4", 0x1B20 to "AirPods 4 (ANC)",
        0x0E20 to "AirPods Pro", 0x1420 to "AirPods Pro 2", 0x2420 to "AirPods Pro 2 (USB-C)",
        0x0A20 to "AirPods Max", 0x1F20 to "AirPods Max (USB-C)",
        0x0320 to "Powerbeats3", 0x0B20 to "Powerbeats Pro", 0x0520 to "BeatsX",
        0x1020 to "Beats Flex", 0x0620 to "Beats Solo3", 0x0920 to "Beats Studio3",
        0x1120 to "Beats Studio Buds", 0x1720 to "Beats Studio Pro", 0x1220 to "Beats Fit Pro",
    )

    private fun level(n: Int): Int = if (n in 0..10) n * 10 else -1

    /** Apple packs several messages into one broadcast: return the proximity-pairing one (type 0x07). */
    fun findProximity(d: ByteArray): ByteArray? {
        var i = 0
        while (i + 1 < d.size) {
            val type = d[i].toInt() and 0xFF
            val len = d[i + 1].toInt() and 0xFF
            if (type == 0x07) return d.copyOfRange(i, minOf(d.size, i + 2 + len))
            if (len == 0) break
            i += 2 + len
        }
        return null
    }

    /** Message types in one Apple broadcast, e.g. [0x10, 0x07] (for the detection test). */
    fun types(d: ByteArray): List<Int> {
        val out = ArrayList<Int>()
        var i = 0
        while (i + 1 < d.size && out.size < 6) {
            out.add(d[i].toInt() and 0xFF)
            val len = d[i + 1].toInt() and 0xFF
            if (len == 0) break
            i += 2 + len
        }
        return out
    }

    /** Parses one Apple broadcast. Returns true when accepted (and the values were updated). */
    fun parse(raw: ByteArray, signal: Int, now: Long = System.currentTimeMillis()): Boolean {
        val d = findProximity(raw) ?: return false
        if (d.size < 9) return false
        fun b(i: Int) = d[i].toInt() and 0xFF
        val modelId = (b(3) shl 8) or b(4)
        val name = MODELS[modelId] ?: return false          // not a known headphone
        if (ownConnected()) ownConnectedAt = now
        if (onlyConnected && now - ownConnectedAt > GRACE_MS) {   // yours aren't connected: someone else's
            lastIgnored = "$name (%d dBm, yours not connected)".format(signal)
            return false
        }
        val ok = allowed
        if (ok != null && modelId !in ok) {                 // someone else's pair nearby
            lastIgnored = "$name (%d dBm)".format(signal)
            return false
        }
        // ignore weaker signals (other people's AirPods) while we have a strong recent one
        val recentStrong = now - lastSeen < 30_000 && rssi > signal + 8
        if (recentStrong) return false
        if (signal < -75 && now - lastSeen < 60_000) return false
        val flip = (b(5) and 0x20) == 0
        val hi = b(6) shr 4
        val lo = b(6) and 0x0F
        val chg = b(7) shr 4
        val c = level(b(7) and 0x0F)
        left = level(if (flip) hi else lo)
        right = level(if (flip) lo else hi)
        chargingL = (chg and (if (flip) 0x2 else 0x1)) != 0
        chargingR = (chg and (if (flip) 0x1 else 0x2)) != 0
        if (c >= 0) {
            case = c
            chargingCase = (chg and 0x4) != 0
            caseSeen = now
        }
        model = name
        rssi = signal
        lastSeen = now
        source = "broadcast"
        return true
    }

    /** "direct" (1 % steps from the AirPods connection) or "broadcast" (10 % steps) */
    @Volatile var source = ""

    /** Values from the direct connection (c = -2 means "no case info in this packet"). */
    fun applyDirect(l: Int, r: Int, c: Int, chL: Boolean, chR: Boolean, chC: Boolean, now: Long) {
        left = l; right = r; chargingL = chL; chargingR = chR
        if (c >= 0) { case = c; chargingCase = chC; caseSeen = now }
        val n = Headsets.connectedNames.firstOrNull { it.contains("AirPods", true) || it.contains("Beats", true) }
        model = when {
            n == null -> if (model.isBlank()) "AirPods" else model
            n.contains("Max", true) -> "AirPods Max"
            n.contains("Pro", true) && n.contains("AirPods", true) -> "AirPods Pro"
            n.contains("AirPods", true) -> "AirPods"
            else -> "Beats"
        }
        source = "direct"
        rssi = 0
        lastSeen = now
        onUpdate?.invoke()
    }

    fun pct(v: Int) = if (v < 0) "—" else "$v%"

    /** Short text for the status bar / overlay / notification, e.g. "🎧80/70"; falls back to other headphones. */
    fun short(withCase: Boolean = false, lowest: Boolean = false): String {
        if (!fresh) return Headsets.short()
        val cs = if (withCase && case >= 0) " ⌂$case" else ""
        if (lowest) {
            val m = listOf(left, right).filter { it >= 0 }.minOrNull() ?: return "🎧–$cs"
            return "🎧$m%$cs"
        }
        val l = if (left < 0) "–" else "$left"
        val r = if (right < 0) "–" else "$right"
        return "🎧$l/$r$cs"
    }

    fun hasPermission(ctx: Context): Boolean =
        (Build.VERSION.SDK_INT < 31 ||
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) &&
            hasLocation(ctx)

    /** Android only passes all Bluetooth broadcasts to apps that may use location. */
    fun hasLocation(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocation(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 29 ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
}

/** Low-power, filtered BLE scan for Apple proximity-pairing packets. Runs inside MonitorService. */
class AirPodsScanner(private val ctx: Context) {
    private var scanning = false
    private var startedAt = 0L
    private var failedAt = 0L
    @Volatile var state = "Off"

    companion object {
        /** packets received by the background scan (any Apple data) – shown in the card */
        @Volatile var seen = 0

        /** Apple manufacturer data, any content, at least 27 bytes (the AirPods status message's size) */
        fun appleFilter(): ScanFilter = ScanFilter.Builder().setManufacturerData(76, ByteArray(27), ByteArray(27)).build()

        /** balanced scan, results delivered in 4-second batches (lets the Bluetooth chip do the filtering) */
        fun batchSettings(): ScanSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .setReportDelay(4000L)
            .build()
    }

    private val cb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            val r = result ?: return
            val data = r.scanRecord?.getManufacturerSpecificData(76) ?: return
            seen++
            if (AirPods.parse(data, r.rssi)) AirPods.onUpdate?.invoke()
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>?) {
            results?.forEach { onScanResult(0, it) }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            failedAt = System.currentTimeMillis()
            state = "Scan failed (error $errorCode) – retrying in a minute"
            AppLog.w("Headphones", "Bluetooth scan failed, error $errorCode")
        }
    }

    /** Start/stop to match the setting; restarts every 20 min (Android limits long scans). */
    fun update(want: Boolean) {
        val now = System.currentTimeMillis()
        if (want && scanning && now - startedAt > 20 * 60_000L) stop()
        // after a failed scan, wait a minute before trying again
        if (want && !scanning && now - failedAt > 60_000L) start() else if (!want && scanning) stop()
        if (!want) state = "Off"
    }

    private fun start() {
        try {
            if (!AirPods.hasPermission(ctx)) { state = "Needs 'Nearby devices' + Location permission"; return }
            val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null || !adapter.isEnabled) { state = "Bluetooth is off"; return }
            val scanner = adapter.bluetoothLeScanner ?: run { state = "Bluetooth LE not available"; return }
            // Apple-only, batched: the Bluetooth chip does the filtering, so it costs very little battery
            scanner.startScan(listOf(appleFilter()), batchSettings(), cb)
            scanning = true
            startedAt = System.currentTimeMillis()
            state = "Listening ✓"
        } catch (e: SecurityException) {
            state = "Needs 'Nearby devices' permission"
        } catch (e: Exception) {
            state = "Error: ${e.message}"
        }
    }

    fun stop() {
        try {
            ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(cb)
        } catch (_: Exception) {
        }
        scanning = false
    }
}

/**
 * Any other Bluetooth headphones (Soundcore, Samsung Buds, Sony…): the single battery level the
 * headset reports to the phone over the normal Bluetooth connection – the same % shown in the
 * phone's Bluetooth settings. One value per device (usually the lower bud), no case.
 */
object Headsets {
    class Dev(val address: String, val name: String, val level: Int)

    @Volatile var devices: List<Dev> = emptyList()
    /** names of all connected headphones, with or without a battery % */
    @Volatile var connectedNames: List<String> = emptyList()
    @Volatile var connectedDevices: List<android.bluetooth.BluetoothDevice> = emptyList()

    /** The connected AirPods / Beats, if any. */
    private fun isApple(d: android.bluetooth.BluetoothDevice): Boolean {
        val n = try { d.name } catch (_: SecurityException) { null } ?: return false
        return n.contains("AirPods", true) || n.contains("Beats", true) || n.contains("Powerbeats", true)
    }

    @Volatile var appContext: Context? = null

    /** The connected AirPods / Beats, if any: from the audio profiles, else any paired AirPods with a live link. */
    fun appleDevice(): android.bluetooth.BluetoothDevice? {
        connectedDevices.firstOrNull { isApple(it) }?.let { return it }
        val ctx = appContext ?: return null
        return try {
            val bonded = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices ?: return null
            AapClient.exempt()
            bonded.firstOrNull { d ->
                isApple(d) && try {
                    d.javaClass.getMethod("isConnected").invoke(d) == true
                } catch (_: Throwable) { false }
            }
        } catch (_: SecurityException) { null } catch (_: Exception) { null }
    }

    /** Paired AirPods / Beats names, for the test report. */
    fun pairedApple(ctx: Context): List<String> = try {
        ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices
            ?.filter { isApple(it) }?.mapNotNull { it.name } ?: emptyList()
    } catch (_: Exception) { emptyList() }
    private var headset: android.bluetooth.BluetoothProfile? = null
    private var a2dp: android.bluetooth.BluetoothProfile? = null
    private var started = false
    private val cache = HashMap<String, Int>()
    private var receiver: android.content.BroadcastReceiver? = null

    const val ACTION_BATTERY = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    const val EXTRA_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

    fun hasPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Connect to the headset / audio profiles once (needs BLUETOOTH_CONNECT on Android 12+). */
    fun start(c: Context) {
        val ctx = c.applicationContext
        if (started || !hasPermission(ctx)) return
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val listener = object : android.bluetooth.BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: android.bluetooth.BluetoothProfile?) {
                if (profile == android.bluetooth.BluetoothProfile.HEADSET) headset = proxy
                if (profile == android.bluetooth.BluetoothProfile.A2DP) a2dp = proxy
            }

            override fun onServiceDisconnected(profile: Int) {
                if (profile == android.bluetooth.BluetoothProfile.HEADSET) headset = null
                if (profile == android.bluetooth.BluetoothProfile.A2DP) a2dp = null
            }
        }
        try {
            adapter.getProfileProxy(ctx, listener, android.bluetooth.BluetoothProfile.HEADSET)
            adapter.getProfileProxy(ctx, listener, android.bluetooth.BluetoothProfile.A2DP)
            // battery updates pushed by the Bluetooth stack
            val r = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context?, i: android.content.Intent?) {
                    val dev = if (Build.VERSION.SDK_INT >= 33)
                        i?.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE, android.bluetooth.BluetoothDevice::class.java)
                    else @Suppress("DEPRECATION") i?.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE)
                    val lvl = i?.getIntExtra(EXTRA_LEVEL, -1) ?: -1
                    if (dev != null) synchronized(cache) { cache[dev.address] = lvl }
                }
            }
            val f = android.content.IntentFilter(ACTION_BATTERY)
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED) else ctx.registerReceiver(r, f)
            receiver = r
            started = true
        } catch (_: Exception) {
        }
    }

    fun stop(ctx: Context) {
        try { receiver?.let { ctx.unregisterReceiver(it) } } catch (_: Exception) {}
        receiver = null
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        try {
            headset?.let { adapter?.closeProfileProxy(android.bluetooth.BluetoothProfile.HEADSET, it) }
            a2dp?.let { adapter?.closeProfileProxy(android.bluetooth.BluetoothProfile.A2DP, it) }
        } catch (_: Exception) {
        }
        headset = null; a2dp = null; started = false
        devices = emptyList()
    }

    private fun level(d: android.bluetooth.BluetoothDevice): Int {
        val v = try {
            d.javaClass.getMethod("getBatteryLevel").invoke(d) as Int
        } catch (_: Exception) {
            -1
        }
        if (v in 0..100) return v
        return synchronized(cache) { cache[d.address] } ?: -1
    }

    /** Re-read connected headphones. Returns true if anything changed. */
    fun refresh(ctx: Context): Boolean {
        appContext = ctx.applicationContext
        if (!hasPermission(ctx)) {
            val changed = devices.isNotEmpty(); devices = emptyList(); return changed
        }
        start(ctx)
        val found = LinkedHashMap<String, android.bluetooth.BluetoothDevice>()
        try {
            headset?.connectedDevices?.forEach { found[it.address] = it }
            a2dp?.connectedDevices?.forEach { found[it.address] = it }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
        // car kits (car audio / hands-free) aren't headphones
        found.values.removeAll { d ->
            try {
                val c = d.bluetoothClass?.deviceClass
                c == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
                    c == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
            } catch (_: Exception) { false }
        }
        connectedNames = found.values.mapNotNull { d -> try { d.name } catch (_: SecurityException) { null } }
        connectedDevices = found.values.toList()
        val list = found.values.mapNotNull { d ->
            val name = try { d.name } catch (_: SecurityException) { null } ?: "Headphones"
            val lvl = level(d)
            if (lvl < 0) null else Dev(d.address, name, lvl)
        }
        val changed = list.map { it.address + it.level } != devices.map { it.address + it.level }
        devices = list
        return changed
    }

    /** Devices to show (AirPods already shown in detail are left out). */
    fun others(): List<Dev> = devices.filter { !(AirPods.fresh && it.name.contains("AirPods", ignoreCase = true)) }

    fun short(): String {
        val d = others().firstOrNull() ?: return ""
        return "🎧${d.level}%"
    }
}


/** "Test headphone detection": what the phone actually receives, in plain words. */
object HeadphoneTest {
    fun run(ctx: Context, done: (String) -> Unit) {
        val sb = StringBuilder()
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        val lm = ctx.getSystemService(android.location.LocationManager::class.java)
        val locOn = try { if (Build.VERSION.SDK_INT >= 28) lm?.isLocationEnabled == true else true } catch (_: Exception) { false }
        sb.append("Bluetooth: ").append(if (adapter?.isEnabled == true) "on ✓" else "OFF ✗").append("\n")
        sb.append("Nearby devices – scan: ").append(if (AirPods.hasPermission(ctx)) "allowed ✓" else "NOT allowed ✗").append("\n")
        sb.append("Nearby devices – connect: ").append(if (Headsets.hasPermission(ctx)) "allowed ✓" else "NOT allowed ✗").append("\n")
        sb.append("Location permission: ").append(if (AirPods.hasLocation(ctx)) "allowed ✓" else "not allowed (only needed for broadcast scanning)")
            .append(if (AirPods.hasLocation(ctx) && !AirPods.hasBackgroundLocation(ctx)) " · while app is open only" else "").append("\n")
        sb.append("Direct connection: ").append(AapClient.state).append(if (AapClient.via.isNotEmpty()) " (via ${AapClient.via})" else "").append("\n")
        if (AapClient.lastPacket.isNotEmpty()) sb.append("  last packet: ").append(AapClient.lastPacket).append("\n")
        sb.append("Location services: ").append(if (locOn) "on" else "off (some phones then hide Bluetooth scans)").append("\n\n")

        Headsets.start(ctx)   // connect to the headset profiles now; read them at the end
        Headsets.refresh(ctx)
        val pr = Prefs(ctx)
        val apDev0 = Headsets.appleDevice()
        if (pr.apOn && pr.apDirect && apDev0 != null) { AapClient.retry(); AapClient.update(true, apDev0) }   // runs during the scan

        if (adapter?.isEnabled != true || !AirPods.hasPermission(ctx)) { done(sb.toString()); return }
        val scanner = adapter.bluetoothLeScanner ?: run { sb.append("Bluetooth LE scanner not available"); done(sb.toString()); return }
        var all = 0; var apple = 0; var prox = 0; var best = -999; var bestHex = ""
        val typeCount = java.util.TreeMap<Int, Int>()
        val addrs = HashSet<String>()
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult?) {
                r ?: return
                all++; addrs.add(r.device.address)
                val d = r.scanRecord?.getManufacturerSpecificData(76) ?: return
                apple++
                for (t in AirPods.types(d)) typeCount[t] = (typeCount[t] ?: 0) + 1
                val p = AirPods.findProximity(d)
                if (p != null) {
                    prox++
                    if (r.rssi > best) { best = r.rssi; bestHex = p.take(10).joinToString("") { "%02X".format(it) } }
                    AirPods.parse(d, r.rssi)
                }
            }
            override fun onScanFailed(errorCode: Int) { sb.append("Scan failed: error $errorCode\n") }
        }
        // second scan in the style that works for MaterialPods: Apple filter with a 27-byte mask, batched
        var fApple = 0; var fProx = 0; var fBatches = 0
        val fTypes = java.util.TreeMap<Int, Int>()
        val fcb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult?) {
                val d = r?.scanRecord?.getManufacturerSpecificData(76) ?: return
                fApple++
                for (x in AirPods.types(d)) fTypes[x] = (fTypes[x] ?: 0) + 1
                if (AirPods.findProximity(d) != null) {
                    fProx++
                    if (r.rssi > best) { best = r.rssi; bestHex = AirPods.findProximity(d)!!.take(10).joinToString("") { "%02X".format(it) } }
                    AirPods.parse(d, r.rssi)
                }
            }
            override fun onBatchScanResults(results: MutableList<ScanResult>?) { fBatches++; results?.forEach { onScanResult(0, it) } }
        }
        try {
            scanner.startScan(listOf(AirPodsScanner.appleFilter()), AirPodsScanner.batchSettings(), fcb)
        } catch (e: Exception) { sb.append("Filtered scan could not start: ${e.message}\n") }
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        } catch (e: Exception) {
            sb.append("Scan could not start: ${e.message}"); done(sb.toString()); return
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try { scanner.stopScan(cb) } catch (_: Exception) {}
            try { scanner.flushPendingScanResults(fcb) } catch (_: Exception) {}
            try { scanner.stopScan(fcb) } catch (_: Exception) {}
            sb.append("Filtered scan (MaterialPods style): Apple $fApple · AirPods $fProx · batches $fBatches")
            if (fTypes.isNotEmpty()) sb.append(" · types " + fTypes.entries.joinToString(", ") { "%02X×%d".format(it.key, it.value) })
            sb.append("\n")
            prox += fProx
            sb.append("Open scan, 20 s:\n")
            sb.append("  Bluetooth LE packets: $all from ${addrs.size} devices\n")
            sb.append("  Apple packets: $apple\n")
            sb.append("  AirPods/Beats packets: $prox\n")
            if (typeCount.isNotEmpty()) sb.append("  Apple message types: " +
                typeCount.entries.joinToString(", ") { "%02X×%d".format(it.key, it.value) } + "\n")
            Headsets.refresh(ctx)
            if (AirPods.lastIgnored.isNotEmpty()) sb.append("  Ignored (not your model): ${AirPods.lastIgnored}\n")
            sb.append("  Connected Bluetooth audio: ").append(Headsets.connectedNames.joinToString().ifEmpty { "none" }).append("\n")
            sb.append("  Paired AirPods/Beats: ").append(Headsets.pairedApple(ctx).joinToString().ifEmpty { "none" }).append("\n")
            val apDev = Headsets.appleDevice()
            sb.append("  AirPods connected now: ").append(apDev?.let { d -> try { d.name } catch (_: SecurityException) { null } ?: "yes" } ?: "no").append("\n")
            if (pr.apOn && pr.apDirect && apDev != null) {
                AapClient.update(true, apDev)
                sb.append("  Direct connection now: ").append(AapClient.state).append("\n")
                AapClient.log().forEach { sb.append("    ").append(it).append("\n") }
                if (AapClient.lastPacket.isNotEmpty()) sb.append("    last packet: ").append(AapClient.lastPacket).append("\n")
            }
            sb.append("  Connected headphones reporting a %: ")
            sb.append(if (Headsets.devices.isEmpty()) "none" else Headsets.devices.joinToString { "${it.name} ${it.level}%" }).append("\n")
            if (prox > 0) {
                sb.append("  Strongest: $best dBm · data $bestHex\n")
                sb.append("  Decoded: ${AirPods.model} · L ${AirPods.pct(AirPods.left)} · R ${AirPods.pct(AirPods.right)} · case ${AirPods.pct(AirPods.case)}\n")
            } else if (all == 0) {
                sb.append("\nNothing at all was received – Bluetooth scanning is blocked for apps on this phone right now. " +
                    (if (!locOn) "Try turning Location on and test again." else "Try turning Bluetooth off and on."))
            } else {
                sb.append("\nOther Bluetooth devices were seen but no AirPods broadcast. Open the case lid right next to the phone during the test.")
            }
            done(sb.toString())
        }, 20_000)
    }
}

/**
 * Direct connection to connected AirPods / Beats over Apple's accessory protocol (AAP), the same
 * channel an iPhone and MaterialPods use: an L2CAP connection to PSM 0x1001. After a handshake the
 * AirPods push battery packets with 1 % precision:
 *
 *   04 00 04 00 04 00 <count> { <component> 01 <level 0-100> <status> 01 } × count
 *   component: 01 single · 02 right · 04 left · 08 case     status: 01 charging · 02 not · 04 disconnected
 */
object AapClient {
    private const val PSM = 0x1001
    private val HANDSHAKE = byteArrayOf(0, 0, 4, 0, 1, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0)
    private val FEATURES = byteArrayOf(4, 0, 4, 0, 0x4D, 0, 0xFF.toByte(), 0, 0, 0, 0, 0, 0, 0)
    private val NOTIFY = byteArrayOf(4, 0, 4, 0, 0x0F, 0, 0xFF.toByte(), 0xFF.toByte(), 0xFE.toByte(), 0xFF.toByte())

    @Volatile var state = "Off"
    @Volatile var lastPacket = ""
    /** true when Android refused the hidden Bluetooth call (root can unlock it) */
    @Volatile var blocked = false
    private val events = ArrayDeque<String>()
    private var lastState = ""
    private var misses = 0

    /** last few connection events, for the detection test */
    fun log(): List<String> = synchronized(events) { events.toList() }

    private fun note(msg: String) {
        synchronized(events) {
            if (msg == lastState) return
            lastState = msg
            val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.UK).format(java.util.Date())
            events.addLast("$t $msg")
            while (events.size > 12) events.removeFirst()
        }
    }
    @Volatile private var want = false
    @Volatile private var gaveUpFor: String? = null

    /** Forget an earlier give-up (detection test, or the AirPods reconnecting). */
    fun retry() { gaveUpFor = null }
    @Volatile private var device: android.bluetooth.BluetoothDevice? = null
    private var thread: Thread? = null
    @Volatile private var socket: android.bluetooth.BluetoothSocket? = null

    /** Called every reading: keep a session to the connected AirPods while enabled. */
    fun update(enabled: Boolean, dev: android.bluetooth.BluetoothDevice?) {
        if (!enabled) {
            if (want) stop()
            state = "Off"; misses = 0
            return
        }
        if (dev == null) {
            // the audio profiles can briefly miss the AirPods; only give up after ~30 s
            if (want && thread?.isAlive == true && ++misses < 3) return
            if (want) { stop(); note("AirPods disconnected") }
            gaveUpFor = null
            state = "Waiting for AirPods to connect"
            return
        }
        misses = 0
        if (gaveUpFor == dev.address) return
        if (thread?.isAlive == true && device?.address == dev!!.address) return
        stop()
        want = true
        device = dev
        thread = Thread({ loop(dev!!) }, "ChargeLogAAP").apply { isDaemon = true; start() }
    }

    fun stop() {
        want = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        thread?.interrupt()
        thread = null
    }

    @Volatile private var exempted = false
    @Volatile var via = ""

    /** Lift Android's hidden-API block for this app only (LSPosed HiddenApiBypass, no root needed). */
    fun exempt() {
        if (exempted) return
        exempted = true
        try {
            val c = Class.forName("org.lsposed.hiddenapibypass.HiddenApiBypass")
            c.getMethod("addHiddenApiExemptions", Array<String>::class.java).invoke(null, arrayOf("L") as Any)
        } catch (_: Throwable) {}
    }

    private val METHODS = listOf("createInsecureL2capSocket", "createL2capSocket", "socket")
    private var attempt = 0

    /** One socket per attempt, rotating through the ways Android can make an L2CAP socket. */
    private fun open(dev: android.bluetooth.BluetoothDevice): android.bluetooth.BluetoothSocket? {
        exempt()
        var anyFound = false
        for (k in METHODS.indices) {
            val name = METHODS[(attempt + k) % METHODS.size]
            try {
                val s: android.bluetooth.BluetoothSocket? = if (name == "socket") {
                    // BluetoothSocket's own constructor, type 3 = L2CAP
                    val ctor = android.bluetooth.BluetoothSocket::class.java.declaredConstructors
                        .firstOrNull { it.parameterTypes.size == 7 && it.parameterTypes[0] == Int::class.javaPrimitiveType }
                    ctor?.let { it.isAccessible = true; it.newInstance(3, -1, false, false, dev, PSM, null) as android.bluetooth.BluetoothSocket }
                } else {
                    dev.javaClass.getMethod(name, Int::class.javaPrimitiveType).invoke(dev, PSM) as android.bluetooth.BluetoothSocket
                }
                if (s != null) {
                    anyFound = true
                    attempt = (attempt + k + 1) % METHODS.size   // next attempt starts with the next method
                    blocked = false; via = name
                    return s
                }
            } catch (_: NoSuchMethodException) {
            } catch (e: java.lang.reflect.InvocationTargetException) {
                anyFound = true
                note("$name: ${e.cause?.javaClass?.simpleName}: ${e.cause?.message ?: ""}")
            } catch (e: Throwable) {
                note("$name: ${e.javaClass.simpleName}")
            }
        }
        blocked = !anyFound
        return null
    }


    private fun loop(dev: android.bluetooth.BluetoothDevice) {
        var backoff = 2000L
        var tries = 0
        var everConnected = false
        while (want) {
            try {
                state = "Connecting…"
                val s = open(dev)
                if (s == null) {
                    if (blocked) { state = "Blocked by Android – use 'Unlock with root'"; note(state) }
                    else state = "Could not open a socket"
                    Thread.sleep(if (blocked) 60_000 else backoff)
                    continue
                }
                socket = s
                note("Connecting via $via")
                val dog = Thread {
                    try { Thread.sleep(7_000); if (!s.isConnected) { note("$via: no answer in 7 s"); s.close() } } catch (_: Exception) {}
                }.apply { isDaemon = true; start() }
                s.connect()
                dog.interrupt()
                everConnected = true
                state = "Connected ✓"; note("Connected (via $via) – asking for battery")
                backoff = 2000L; tries = 0
                val out = s.outputStream
                val inp = s.inputStream
                out.write(HANDSHAKE); out.flush(); Thread.sleep(250)
                out.write(FEATURES); out.flush(); Thread.sleep(150)
                out.write(NOTIFY); out.flush()
                val buf = ByteArray(1024)
                while (want) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    handle(buf, n)
                }
                state = "Connection closed"; note(state)
            } catch (_: InterruptedException) {
                break
            } catch (e: SecurityException) {
                state = "Needs 'Nearby devices' permission"; note(state)
            } catch (e: Exception) {
                state = "Not connected – retrying"; note("Not connected: ${e.javaClass.simpleName}: ${e.message ?: ""}")
            }
            try { socket?.close() } catch (_: Exception) {}
            socket = null
            if (!want) break
            try { Thread.sleep(backoff) } catch (_: InterruptedException) { break }
            if (tries + 1 >= METHODS.size * 2 && !everConnected) {
                // every method failed twice: this phone's Bluetooth won't open the link – stop until the AirPods reconnect
                gaveUpFor = dev.address
                state = "Phone refuses the link"
                note("Gave up after ${tries + 1} tries – retries when the AirPods reconnect")
                want = false
                break
            }
            if (++tries >= METHODS.size) backoff = minOf(backoff * 2, 60_000L)   // try each method quickly first
        }
    }

    /** Parse one packet; battery packets update AirPods. Public for tests. */
    fun handle(b: ByteArray, n: Int, now: Long = System.currentTimeMillis()): Boolean {
        lastPacket = (0 until minOf(n, 24)).joinToString("") { "%02X".format(b[it]) }
        if (n < 7 || b[0] != 4.toByte() || b[1] != 0.toByte() || b[2] != 4.toByte() || b[3] != 0.toByte() ||
            b[4] != 4.toByte() || b[5] != 0.toByte()
        ) return false
        val count = b[6].toInt() and 0xFF
        var l = AirPods.left; var r = AirPods.right; var c = -2
        var chL = AirPods.chargingL; var chR = AirPods.chargingR; var chC = AirPods.chargingCase
        var i = 7
        repeat(count) {
            if (i + 3 >= n) return@repeat
            val comp = b[i].toInt() and 0xFF
            val lvl = b[i + 2].toInt() and 0xFF
            val st = b[i + 3].toInt() and 0xFF
            val level = if (st == 0x04 || lvl > 100) -1 else lvl
            val chg = st == 0x01
            when (comp) {
                0x04 -> { l = level; chL = chg }
                0x02 -> { r = level; chR = chg }
                0x01 -> { l = level; r = level; chL = chg; chR = chg }   // single battery (AirPods Max)
                0x08 -> { c = level; chC = chg }
            }
            i += 5
        }
        AirPods.applyDirect(l, r, c, chL, chR, chC, now)
        return true
    }

    /** Root: allow the hidden Bluetooth call for all apps, then restart ChargeLog. */
    fun unlockWithRoot(ctx: Context): Boolean {
        val pkg = ctx.packageName
        val out = Root.exec(
            "settings put global hidden_api_policy 1; settings put global hidden_api_policy_p_apps 1; " +
                "settings put global hidden_api_policy_pre_p_apps 1; " +
                "(nohup sh -c 'sleep 1; am force-stop $pkg; sleep 1; am start -n $pkg/.MainActivity' >/dev/null 2>&1 &); echo ok"
        )
        return out?.any { it.contains("ok") } == true
    }
}
