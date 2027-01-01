# ⚡ ChargeLog

> Formerly **ChargeLab** – renamed in v3.8.1 (December 2026).

**ChargeLog – live charging & battery monitor for Android.** Tuned for Samsung Galaxy phones and tablets, works on other Android 10+ phones too, with extra detail on rooted devices.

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
| **Version** | 3.18 |
| **Package** | `com.afrousapl.chargelab` |
| **Size** | ~2.2 MB |
| **Made for** | Galaxy Note 20 Ultra – SM-N9860 (One UI 5.1, rooted) · Galaxy Tab A9 – SM-X110 (One UI 8 / Android 16, no root) |
| **Requires** | Android 10 – 16 (targets Android 16) · root (Magisk) optional |
| **Permissions** | Notifications, run at boot, foreground service, ignore battery optimisation; optional: display over other apps (overlay / status bar text), nearby devices (headphones; Location only for the optional broadcast scanning – never read or stored), accessibility (smart placement) |
| **Internet** | Only to check the update address **you** set (Settings → App updates). Nothing is collected or sent. |

---

## 🆕 Latest version: 3.18
- **📈 Graph time ranges:** Now, 1h, 6h, 12h and 24h on the Live graph, with clock times.
- **🎧 Only your AirPods:** other people's AirPods nearby are ignored – ChargeLog reads them only while yours are connected.
- **🔋 Battery replaced?** Mark the date in Health, and health is measured only from charges with the new battery.
- **📮 Report ID:** each anonymous report gets its own ID to quote when you describe the problem.
- **♥ More reliable health:** measured capacity ignores time spent plugged in at 100 % and leaves out impossible results.
- **🟢 Simple mode:** a switch at the top of Settings hides the detailed screens and settings. New installs start Simple – turn on **Advanced** for everything.
- **❓ Help & troubleshooting:** Settings → About answers common problems, explains logs and reporting, and lists ADB commands you can copy.
- **📱 More apps:** Settings → About lists my other free apps (Watch9, Vacuum, Polperro 30L) and installs or updates them.
- **⬆ Updates without root:** a window shows that Android is installing, tries once more by itself if Android hangs, and offers Try again.
- **✅ Permissions & setup:** one page in Settings shows every permission, whether it's allowed, and why it's needed.
- **🎧 AirPods in the background:** with Location "Allow all the time", AirPods keep updating with the screen off; old readings are shown faded.
- **📮 Anonymous reports** and **📊 optional usage stats** (asked once, off unless you tap Yes) – see [Privacy](#-privacy).
- **🪵 Logs** that explain what the app did and why, for quick bug fixing.

📜 **All changes:** each release on the **[Releases](../../releases)** page lists what changed in that version. Inside the app: *Settings → App updates → What's new · version history*. Full list: [`changelog.md`](app/src/main/res/raw/changelog.md).

---

## ✨ Features

### ⚡ Live
- **Charging power** in watts inside a ring showing battery %, time to full and charger type (*Fast 15 W / Super Fast 25 W / 45 W / wireless / USB*)
- **Charging phase** explained – CC or CV, and why charging slows above ~80 %
- **Live tiles:** voltage, current, DC input, battery / charger / CPU temperature
- **On battery:** discharge power, time left, and drain since unplugging (average, screen on, screen off)
- **Graph** on a real time axis: W, A, V, °C and % – this charge or the last 1 / 6 / 12 / 24 hours; pinch, pan, tap for values

### ☰ History & cost
- **Every charge saved** automatically: mAh, Wh, peak and average watts, max temperature, electricity cost
- **Survives restarts:** the charge in progress is saved every minute, so an app update or restart doesn't lose it
- **Charger comparison:** name your chargers and see which one (and which cable) is fastest; alert when one gets slower
- **Weekly report** notification · **CSV export**

### ♥ Battery health
- **Real capacity measured from your own charges**, not the 100 % many apps show, with a capacity trend over time; mark a **battery replacement** date to start fresh
- **Cycle count**, design capacity, Samsung's fuel-gauge health (`fg_asoc`, root)
- **Diagnostics:** raw battery values, every power supply and live samples – with or without root

### 🌙 Charge control (root)
- **Charge limit** (Samsung "Protect battery", 85 %)
- **Smart overnight charging:** holds the battery lower from **bedtime**, then finishes to 100 % just before your alarm – daytime charging stays normal

### 📶 On your screen
- **Status bar text**, e.g. `6.6W · 🔋80% · 🖥46°`: choose the values and icons (black & white in the text colour, or colour), position, size, colour, Smart placement around icons
- **Floating overlay** bubble · **Quick Settings tile**
- **Home screen widget:** Bar, Ring (battery % around, watts inside), Tiles or Text only; dark / light / see-through / colour background, shapes, and the values you pick

### 🎧 Headphones
- **AirPods & Beats:** left, right and case from their Bluetooth broadcast (10 % steps), or just the lower bud – in the app, status bar, bubble and notification
- **Other Bluetooth earbuds** (Soundcore, Galaxy Buds…): one combined %, like the phone's Bluetooth settings; car kits are ignored
- **Low headphone battery alert**

### 🔔 Alerts
- Battery temperature, target % (e.g. 80 %), battery full, cable / port problems, slower-than-usual charger

### ⚙ App
- **Simple or Advanced mode:** Simple shows just the essentials; Advanced shows every detail and setting
- **Settings menu** with a page per topic, **swipe** between tabs, AMOLED dark / light / Material You themes
- **Permissions & setup** page · **This device** card (model, Android / One UI, chipset, battery, root)
- **Logs**, **anonymous reports** and **in-app updates** from GitHub
- **Help & troubleshooting** page with ADB commands
- **More apps:** install or update my other apps – Watch9, Vacuum, Polperro 30L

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
2. Rooted? When **Magisk** asks, tap **Grant**. The badge at the top right shows **ROOT ✓** (or **NO ROOT**, which is fine too).
3. Open **Settings → ✅ Permissions & setup** and tap **Allow** on anything without a ✓ – most importantly **Battery: Unrestricted**, so Android doesn't close ChargeLog in the background.
4. Plug in a charger, and a session starts automatically.

### Updating
ChargeLog checks GitHub for updates and can install them itself (**Settings → App updates**). You can also download the newer APK and install it over the old one. All builds use the same signing key, so your history and settings are kept.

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
| **🌙 Night** | Smart overnight charging: bedtime, ready-by time or alarm, and tonight's plan (root). |
| **⚙ Settings** | A menu of pages: Permissions & setup, monitoring, alerts, chargers & cost, charge control, status bar text, overlay, widget, headphones, appearance, backup, updates, system & logs. |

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
- **Language:** Kotlin, Android framework views only. The graph, ring, widget and status bar icons are drawn with custom Canvas code. One small library: LSPosed's *HiddenApiBypass* (for the experimental AirPods direct connection).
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
- Tuned on the **Galaxy Note 20 Ultra** (root) and **Galaxy Tab A9** (Android 16, no root); also tested on a Galaxy S5 (LineageOS 13), Galaxy S9 (custom One UI) and a MediaTek phone. Other phones work, sometimes with fewer details.
- Some older kernels report current without a sign or in unusual units – ChargeLog detects most cases; if amps look 1000× off, set **Settings → Monitoring → Current unit**.
- Charger-type labels come from `hv_charger_status` and may differ on some firmware. `fg_asoc` isn't on every kernel – then health comes from measured charges.
- AirPods report battery in 10 % steps; the case only while open. The 1 % *direct connection* (Advanced) is blocked by an Android Bluetooth bug on most phones.
- Battery-side power is lower than wall power (charger and conversion losses).
- Android may still stop ChargeLog if **Battery: Unrestricted** isn't allowed.

## 🗺 Roadmap
- Battery-health trend in the weekly report
- Loose-cable warning after repeated short disconnects
- Per-app battery drain

## 🐞 Reporting a problem
First look at **Settings → About → ❓ Help & troubleshooting** – it covers the most common problems and has ADB commands for things Android hides in menus.

The easiest way: **Settings → System → Logs → Send anonymous report**. It sends the latest log lines and battery diagnostics straight to the developer – no account needed, and Bluetooth device names and your phone's name are removed first. After sending you get a **report ID** (e.g. `927A00FA`) – mention it in your issue or message so the right report can be found.

You can also open an **Issue** with your phone model, a screenshot and the output of **Health → Diagnostics → Show raw sysfs → Copy** (or **Logs → Share logs**).

---

## 🔒 Privacy

ChargeLog has no ads, no accounts and no tracking. Only these ever leave your phone:

| What | When | What's sent |
|---|---|---|
| **Update check** | Automatically, to GitHub | A download of the small `update.json` file – nothing about you |
| **📊 Usage stats** | **Only if you tap "Yes, count me"** – asked once, after the first "What's new" | App version, Android version and phone model, once after installing and once after each update – nothing else |
| **📱 More apps** | Only when you open *Settings → About → More apps* | Downloads each app's small `update.json` from GitHub (and the APK if you tap Install) – nothing about you |
| **📮 Anonymous report** | Only when you tap **Send anonymous report** | Latest log lines and battery diagnostics, with Bluetooth device names and your phone's name removed |

The usage-stats question reads: *"Help count ChargeLog users? Sends app version, Android version and phone model once after installing and once after each update – nothing else."* Change your answer any time in **Settings → System → Logs → Count me in usage stats**. The diagnostic log itself stays on your phone unless you share or send it.

**Location permission** is asked only if you use AirPods / Beats battery: Android lets apps hear Bluetooth broadcasts (like the AirPods' battery) only with Location allowed – "all the time" for updates in the background. ChargeLog never reads or stores your location. Every permission and its reason is listed in **Settings → Permissions & setup**.

---

## ⚖️ Disclaimer

ChargeLog reads system files and can change one Samsung battery setting (Protect battery) using root. Use it at your own risk. The author isn't responsible for any damage to your device or battery. Not affiliated with or endorsed by Samsung.

## 📄 License

Released under the **MIT License**. See [LICENSE](LICENSE).

Made by **[AfroUSApl](https://github.com/AfroUSApl)**, built with help from Claude.
