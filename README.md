# ⚡ ChargeLog

> Formerly **ChargeLab** – renamed in v3.8.1 (December 2026).

**A charging and battery monitor for Samsung Galaxy phones and tablets, with extra detail on rooted devices.**

ChargeLog shows exactly what happens while your phone charges: live watts, amps, voltage, temperatures and the charging phase, plus a time-based graph. It records every charging session automatically and reports your battery's *real* health, not the 100% that many apps show.

<p align="center">
  <img src="images/tablet-live.jpg" width="360" alt="ChargeLog Live tab on a Galaxy Tab A9">
  <br><sub>Live tab on a Galaxy Tab A9 (SM-X110) while charging, with the status bar text at the top</sub>
</p>

## 📸 Screenshots

### Tablet – Galaxy Tab A9 (SM-X110, no root) · v3.5.1

| Live – charging | Live – on battery |
|:---:|:---:|
| <img src="images/tablet-live.jpg" width="380" alt="Live tab while charging"> | <img src="images/tablet-battery.jpg" width="380" alt="Live tab on battery"> |
| Auto-started session, CV phase explained, graph, health, quick settings, headphones | Discharge power, time left, drain since unplug (screen on / off) |
| **History** | **Health** |
| <img src="images/tablet-history.jpg" width="380" alt="History tab"> | <img src="images/tablet-health.jpg" width="380" alt="Health tab"> |
| Monthly cost, weekly report, charger comparison, every charge saved | Real capacity measured from charging, capacity trend, cycles |
| **Settings** | **Light theme** |
| <img src="images/tablet-settings.jpg" width="380" alt="Settings menu"> | <img src="images/tablet-live-light.jpg" width="380" alt="Live tab in the light theme"> |
| Tidy menu: Charging & battery, Display, App – each opens its own page | Same Live tab in the light theme |

The status bar text **"1.9W · 22°"** (with a small black & white battery-temperature icon) at the top of every tablet screenshot is ChargeLog itself.

### Phone – Galaxy Note 20 Ultra (SM-N9860, rooted) · v2.9

| On battery | Charging | History | Night |
|:---:|:---:|:---:|:---:|
| <img src="images/phone-battery.jpg" width="200" alt="Live tab on battery"> | <img src="images/phone-charging.jpg" width="200" alt="Live tab while charging"> | <img src="images/phone-history.jpg" width="200" alt="History tab"> | <img src="images/phone-night.jpg" width="200" alt="Night tab"> |
| Waiting for charger, drain since unplug, screen on / off | Auto-started session, CC phase, overnight slow mode | Every charge with Samsung's charging type (root) | Smart overnight charging: fast → slow → pause 85 % → full by 07:00 |

On the phone, the status bar text (**"3.6W · 30°"**, or **"7.1W · 30° · 35m"** while charging) turns amber on battery and green when charging.

| | |
|---|---|
| **Version** | 3.11 |
| **Package** | `com.afrousapl.chargelab` |
| **Size** | ~2.2 MB |
| **Made for** | Galaxy Note 20 Ultra – SM-N9860 (One UI 5.1, rooted) · Galaxy Tab A9 – SM-X110 (One UI 8 / Android 16, no root) |
| **Requires** | Android 10 – 16 (targets Android 16) · root (Magisk) optional |
| **Permissions** | Notifications, run at boot, foreground service, ignore battery optimisation; optional: display over other apps (overlay / status bar text), nearby devices (headphones; Location only for the optional broadcast scanning – never read or stored), accessibility (smart placement) |
| **Internet** | Only to check the update address **you** set (Settings → App updates). Nothing is collected or sent. |

---

## 🆕 Latest version: 3.11
- **✅ Permissions & setup:** one page in Settings shows every permission, whether it's allowed, and why it's needed.
- **📊 Optional usage stats** (asked once, off unless you tap Yes): app version, Android version and phone model, sent once after installing and after each update – nothing else. See [Privacy](#-privacy).
- **📮 Anonymous reports:** found a problem? Settings → System → Logs → Send anonymous report.
- **🪵 Logs** (Settings → System): share a diagnostic log when reporting a problem.
- **👆 Swipe gestures:** swipe between tabs, swipe right (or use Back) to leave a settings page. Back closes the app only from the Live tab.
- **New name: ChargeLog** (formerly ChargeLab; briefly ChargeScope in 3.8). Same app, same settings and history – it updates over the old version as usual.
- **🧩 Widget looks:** Bar, Ring, Tiles or Text only, any background, shape and values.

📜 **All changes:** each release on the **[Releases](../../releases)** page lists what changed in that version. Inside the app: *Settings → App updates → What's new · version history*. Full list: [`changelog.md`](app/src/main/res/raw/changelog.md).

---

## ✨ Features

### Live screen
- **Big power reading:** live charging power in watts, inside a ring that shows battery %
- **Time to full**, charger type (*Fast 15 W / Super Fast 25 W / Super Fast 2.0 45 W / wireless / USB*)
- **Charging phase:** CC or CV, plus Samsung's direct-charging step
- **Live tiles:** voltage, current, DC input current, battery temperature, charger temperature, CPU temperature (amber when warm, red when hot)
- **Discharge mode:** when unplugged, shows the power the phone is using

### Session tracking
- **Auto-start:** a session starts automatically when you plug in and is saved when you unplug
- **Session stats:** duration, start %, % gained, **mAh added**, **Wh added**, peak and average watts

### Graph
- **Real time axis:** minutes since plug-in, not sample numbers
- **Series:** toggle **W**, **A**, **V**, **°C** and **%**, alone or overlaid; each series gets its own scale
- **Pinch** to zoom, **drag** to pan, **tap** to read exact values, **double-tap** to reset

### History
- **Saved sessions:** every charge over 1 minute is saved with its full graph
- **Per-session stats:** mAh, Wh, peak W, max temperature, and estimated battery capacity
- **CSV export** (one session or all) to `Download/ChargeLog/`
- **Delete** any session

### Battery health
- **Real health %** from Samsung's fuel gauge (`fg_asoc`)
- **Cycle count**, design capacity, estimated real capacity
- **Measured capacity:** calculated from your own charges (mAh added ÷ % gained, from sessions with ≥ 30 % gained)
- **Diagnostics:** a raw sysfs viewer with a copy button, useful for bug reports

### Alerts and controls
- **Alerts:** battery temperature (36–46 °C), target % (60–100 %), battery full
- **Protect battery:** toggles Samsung's 85 % charge limit (root)
- **Live notification:** e.g. `6.98 W · 1.62 A · 82%`, with a **Stop** button
- **Keep screen on** while the app is open
- **Refresh rate:** 0.5 s, 1 s, 2 s or 5 s
- **Fixes:** power smoothing and current-sign inversion
- **AMOLED black** theme

---

## 📥 Installation

### 1. Download
Go to **[Releases](../../releases/latest)** and download the latest APK on your phone or tablet.

### 2. Install
1. Open the downloaded APK.
2. If Android asks, allow **Install unknown apps** for your browser or file manager.
3. Tap **Install**. If Play Protect shows a warning, tap **More details → Install anyway**. The warning appears because the app isn't from the Play Store.

### 3. First launch
1. Open **ChargeLog** and allow **notifications**.
2. When **Magisk** asks, tap **Grant** for root access. The badge at the top right should show **ROOT ✓**.
3. Go to **Settings → Allow background running** and confirm. Without this, One UI may stop the background service and auto-start won't work.
4. Plug in a charger, and a session starts automatically.

### Updating
Download the newer APK and install it over the old one. All builds use the same signing key, so your history and settings are kept.

### Uninstalling
Uninstall it like any other app. Nothing is left behind except CSV files you exported to `Download/ChargeLog/`.

---

## 🔓 Root vs. no root

| Feature | With root | Without root |
|---|---|---|
| Power, voltage, current, % | ✅ precise (sysfs) | ✅ via Android API |
| Battery temperature | ✅ | ✅ |
| Charger / CPU temperature | ✅ | ⚠️ usually unavailable |
| DC input current, charging step | ✅ | ❌ |
| Charger type (15 / 25 / 45 W) | ✅ | ✅ from the charger's reported max W |
| Cycle count | ✅ | ✅ Android 14+ |
| Battery health | ✅ real (`fg_asoc`) | ⚠️ estimate (charge counter ÷ design capacity) |
| Protect battery toggle | ✅ | ❌ |
| Sessions, graph, history, alerts | ✅ | ✅ |

If you denied root by mistake, open Magisk → **Superuser** → enable ChargeLog, then use **Health → Retry root access**.

---

## 📖 How to use

| Tab | What it does |
|---|---|
| **⚡ Live** | Real-time readings, current session, graph, health summary, quick toggles. Use **Stop / Start** next to the status pill to control monitoring. |
| **☰ History** | Tap a session to open its graph, export it as CSV, or delete it. **Export all CSV** saves every session to one file. |
| **♥ Health** | Health %, cycles, capacities. **Show raw sysfs** lists every battery value the kernel reports. |
| **⚙ Settings** | Auto-start, refresh rate, alerts, protect battery, keep screen on, background permission. |

**CSV columns:** `session_start, time_s, percent, voltage_V, current_A, power_W, battery_temp_C, charger_temp_C`

---

## 🔬 Technical details

**Where the data comes from (root).** ChargeLog keeps one persistent `su` shell open and batch-reads these files in a single call per refresh:

`/sys/class/power_supply/battery/`

| Node | Used for | Unit |
|---|---|---|
| `voltage_now` | Voltage | µV |
| `batt_current_ua_now` / `current_now` | Current | µA / mA (auto-detected) |
| `capacity` | Battery % | % |
| `temp`, `chg_temp`, `usb_temp` | Temperatures | 0.1 °C |
| `direct_charging_iin` | DC input current | µA |
| `direct_charging_step` | Charging step | – |
| `time_to_full_now` | Time to full | s |
| `hv_charger_status` | Charger type | 1 = 15 W, 2 = 25 W, 3 = 45 W |
| `battery_cycle` | Cycle count | – |
| `fg_asoc` | Real health | % |
| `charge_full_design` | Design capacity | µAh |

**CPU temperature** is the highest value among the `cpu*` zones in `/sys/class/thermal/`.
**Protect battery** uses `settings put global protect_battery 0|1`.

**Why other apps show 100 % health:** on this kernel, `charge_full` and `charge_full_design` both report 4 500 000 µAh, so dividing them always gives 100 %. ChargeLog uses `fg_asoc` instead, and checks it against capacity measured from real charges.

**Formulas:**
- Power: `P = V × I` (battery side, i.e. the power going into the cell)
- mAh added: `Σ I × Δt`
- Wh added: `Σ P × Δt` (gaps over 60 s are ignored)
- Estimated capacity: `mAh added ÷ (% gained / 100)`

**Architecture:**
- **Language:** Kotlin, Android framework only. No third-party libraries; the graph and ring are custom Canvas views.
- **`MonitorService`:** a foreground service that samples, keeps the session, posts the notification and fires alerts. While unplugged it idles at a 10 s refresh.
- **`BootReceiver`:** restarts monitoring after a reboot or app update.
- **Storage:** history is JSON in the app's private storage (up to 4 000 points per session); settings are in SharedPreferences.

---

## 🛠 Building from source

Every push to `main` builds a signed APK with **GitHub Actions** and publishes it as a release (see `.github/workflows/build.yml`).

To build locally (JDK 17 and the Android SDK are required):

```bash
git clone https://github.com/AfroUSApl/ChargeLog.git
cd ChargeLog
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

The toolchain is AGP 8.10.1, Kotlin 2.1.20 and Gradle 8.11.1, with compileSdk 36, targetSdk 36 and minSdk 29.

> **Signing:** release APKs are signed in GitHub Actions with a private key stored in **GitHub Secrets** (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`). The key is not in this repository. Local builds and forks are signed with the standard debug key, so they can't install as an update over the official app.

---

## 📱 Galaxy Tab A9 (SM-X110) notes
- Works without root. The badge shows **NO ROOT**, which is normal.
- Charger and CPU temperatures aren't readable without root, so they show "—".
- If amps look 1000× too big or too small, set **Settings → Current unit** to mA or µA.
- Health is **measured from charging**: after about 30 % of total charging (for example, one 40 → 70 % charge), ChargeLog shows the real capacity compared with 5 100 mAh. The tablet's own charge counter under-reports by about 50 % on some units, so it's flagged ⚠ and not used.

## ⚠️ Known limitations

- Built and tuned for the **Note 20 Ultra (SM-N9860)**. Other Samsung models will probably work; non-Samsung phones work in basic mode.
- Charger-type labels come from `hv_charger_status` and may differ on some firmware.
- `fg_asoc` isn't available on every kernel. If it's missing, health shows "not reported", and the capacity measured from charging is still available.
- Battery-side power is lower than wall power, because of charger and conversion losses.
- One UI may still kill the service if background running isn't allowed.

## 🗺 Roadmap

- Per-app battery drain

## 🐞 Reporting a problem

The easiest way: **Settings → System → Logs → Send anonymous report**. It sends the latest log lines and battery diagnostics straight to the developer – no account needed, and Bluetooth device names and your phone's name are removed first.

You can also open an **Issue** with your phone model, a screenshot and the output of **Health → Diagnostics → Show raw sysfs → Copy** (or **Logs → Share logs**).

---

## 🔒 Privacy

ChargeLog has no ads, no accounts and no tracking. Only these ever leave your phone:

| What | When | What's sent |
|---|---|---|
| **Update check** | Automatically, to GitHub | A download of the small `update.json` file – nothing about you |
| **📊 Usage stats** | **Only if you tap "Yes, count me"** – asked once, after the first "What's new" | App version, Android version and phone model, once after installing and once after each update – nothing else |
| **📮 Anonymous report** | Only when you tap **Send anonymous report** | Latest log lines and battery diagnostics, with Bluetooth device names and your phone's name removed |

The usage-stats question reads: *"Help count ChargeLog users? Sends app version, Android version and phone model once after installing and once after each update – nothing else."* Change your answer any time in **Settings → System → Logs → Count me in usage stats**. The diagnostic log itself stays on your phone unless you share or send it.

**Location permission** is asked only if you use AirPods / Beats battery: Android lets apps hear Bluetooth broadcasts (like the AirPods' battery) only with Location allowed – "all the time" for updates in the background. ChargeLog never reads or stores your location. Every permission and its reason is listed in **Settings → Permissions & setup**.

---

## ⚖️ Disclaimer

ChargeLog reads system files and can change one Samsung battery setting (Protect battery) using root. Use it at your own risk. The author isn't responsible for any damage to your device or battery. Not affiliated with or endorsed by Samsung.

## 📄 License

Released under the **MIT License**. See [LICENSE](LICENSE).

Made by **[AfroUSApl](https://github.com/AfroUSApl)**, built with help from Claude.
