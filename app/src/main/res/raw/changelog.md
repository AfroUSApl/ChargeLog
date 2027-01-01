## 3.18 (code 76)
- 📈 Live graph: new time ranges – Now (this charge or since unplugging, as before), 1h, 6h, 12h and 24h. The hour views show charging and battery time together, with clock times on the axis (14:00, 15:00…)
- ChargeLog keeps the last 24 hours of readings (one every 30 s); the first time, it fills in from your recent charges
- Gaps where the monitor wasn't running are left empty instead of joined with a straight line

## 3.17.1 (code 75)
- 🎧 Fixed: other people's AirPods nearby (e.g. at an airport) could show up as yours. New setting Headphones → "Only my connected AirPods" (on): AirPods are read only while yours are connected to this phone, and for 3 minutes after, so the case reading still arrives when you put them away
- A stronger nearby pair is now preferred for 30 s instead of 10 s, so readings don't jump between pairs

## 3.17 (code 74)
- 🔋 New "I replaced the battery" button in Health → Capacity trend: choose today or any date. From then on health, the capacity trend, the weekly report and Bedtime charging count only charges with the new battery – older charges stay in History. Change or remove the date any time

## 3.16.1 (code 73)
- 📮 Every anonymous report now gets its own report ID (e.g. 927A00FA). It's shown after sending with a Copy button, and under Send anonymous report – mention it when you describe a problem

## 3.16 (code 72)
- Fixed: impossible battery health (e.g. 1399 %, 39 000 mAh on a 2800 mAh battery). Measured capacity now only counts charging until the battery first reads 100 % – hours kept plugged in at 100 % no longer count
- Charges that give an impossible result (below 40 % or above 130 % of the design capacity) are left out of health, the capacity trend, the weekly report and Bedtime charging estimates
- Phones that report the same current all the time (e.g. some older kernels) are recognised: Health explains that capacity can't be measured instead of showing a wrong number
- Your saved charges are re-checked automatically – no reset needed

## 3.15.2 (code 71)
- More apps: Vacuum downloads its new file name (Vacuum.apk), with the old name as a fallback

## 3.15.1 (code 70)
- More apps: Vacuum now comes from its renamed GitHub page (AfroUSApl/Vacuum)

## 3.15 (code 69)
- 🟢 New Simple mode – switch at the top of Settings. Shows only what most people need: watts, battery %, time to full, temperatures, the current charge, history, health, AirPods, alerts, widget, theme and updates
- Hidden in Simple mode: the graph, voltage / current tiles, quick settings, the Night tab, health details and diagnostics, and the advanced settings (monitoring, chargers & cost, charge control, status bar text, overlay, backup, system & logs, device info). Hidden settings keep working as they are
- New installs start in Simple mode; if you're updating, nothing changes (Advanced)
- More apps: S5 Vacuum is now called Vacuum

## 3.14 (code 68)
- ❓ New Settings → About → Help & troubleshooting: answers to common problems (monitoring stops, wrong watts, health, AirPods, status bar text, root, updates, "App not installed", your data), each with a button to the right setting
- 🪵 How to send logs and report a problem, in one place
- 💻 ADB commands for advanced users – tap to copy: install, stop Android closing ChargeLog, background location, unlock the accessibility service, battery values, crash report

## 3.13.1 (code 67)
- Fixed: More apps couldn't install small apps (S5 Vacuum, Polperro 30L) – "Downloaded file is too small". The checksum already proves the file is right
- Tablets: settings pages with one card now use the full width

## 3.13 (code 66)
- 📱 New Settings → About → More apps: my other free apps – Watch9 (smartwatch companion), S5 Vacuum (Roborock remote) and Polperro 30L (dehumidifier remote) – with a short description, the installed and latest version, and Install / Update / Open buttons. Downloads come from GitHub and are checked before Android installs them

## 3.12 (code 65)
- ⬆ Updating without root: a window now stays open while Android installs, so you can see it's working. If Android hangs, ChargeLog tries once more by itself, then offers Try again
- Android 12+: ChargeLog can now update itself without the extra "Update this app?" question (Play Protect may still ask)
- Fixed: installs left over from an earlier try are cleared, and a late message about an old try no longer shows as "update failed"
- 🪵 Logs: each step of an update is recorded

## 3.11 (code 64)
- ✅ New Settings → Permissions & setup: every permission ChargeLog uses in one list – ✓ when allowed, an Allow button when not, and a plain explanation of why it's needed (e.g. Location is only how Android lets apps hear the AirPods' battery – your location is never read)

## 3.10.1 (code 63)
- Fixed: "Allow all the time" was missing from ChargeLog's Location options, so AirPods could only update while the app was open. Tap "Allow AirPods updates in the background" (or the AirPods card) and choose it

## 3.10 (code 62)
- 🎧 AirPods: old readings are shown faded, so a level from hours ago isn't mistaken for the current one
- When AirPods only update while ChargeLog is open (Location not "Allow all the time"), the card says so – tap it to fix; the log records it too

## 3.9.9 (code 61)
- 🪵 Logs: an app update is now recorded as "app updated" instead of a warning about the app being killed
- Headphones log line says whether Apple signals are arriving and if a nearby model was ignored – to find out why AirPods show no reading

## 3.9.8 (code 60)
- Fixed (Android 12+, mostly Android 16): with "Waiting for charger" switched off, unplugging could make Android refuse ChargeLog's notification change and then stop the monitor ~10 minutes later. Charging and on-battery notifications now use separate IDs, so switching never needs a restart

## 3.9.7 (code 59)
- 📊 Optional usage stats: after "What's new" you're asked once – "Help count ChargeLog users?". With Yes, the app version, Android version and phone model are sent once after installing and once after each update – nothing else. Change it any time in Settings → System → Logs

## 3.9.6 (code 58)
- 📮 Anonymous reports keep the phone's model name (it was replaced when the phone's name equals its model)
- Reports and "Show raw sysfs" now include battery diagnostics on phones without root too (Android's values, readable battery files, live samples)
- Logs say what started the monitor (app opened, Live tab, tile, boot / update), to explain unexpected starts and stops

## 3.9.5 (code 57)
- 📮 Settings → System → Logs → "Send anonymous report": sends the latest log and battery diagnostics to the developer in one tap – no account needed; Bluetooth device names and the phone's name are removed first

## 3.9.4 (code 56)
- Fixed: Galaxy S5 (and similar older Samsung kernels) showed 0.00 W – its "batt_current_ua_now" holds milliamps, not microamps; when it matches current_now, current_now is used instead

## 3.9.3 (code 55)
- 🔋 Galaxy S5 and similar kernels: current reported without a minus sign is now given the right direction from the charging state (e.g. "Not charging" on a weak USB port shows as drain, not charging)
- Android's own current value gets its own mA/µA detection, so it can't confuse the kernel's value

## 3.9.2 (code 54)
- 🔍 Health → Diagnostics → Show raw sysfs now also lists every power supply's current and voltage, five live samples and what ChargeLog reads – to fix current readings on unusual phones

## 3.9.1 (code 53)
- Fixed: on phones that report one current in mA and another in µA (Galaxy S5), charging showed ~0.01 W after 3.9 – the unit is now detected for each source separately

## 3.9 (code 52)
- 🔋 Older phones that report 0 mA while on battery (e.g. Galaxy S5): ChargeLog now finds the real discharge current in another battery node (or the average current) – discharge watts, drain stats and time left work again
- The log says which current source was picked

## 3.8.9 (code 51)
- 🛡 If Android had already closed ChargeLog, a leftover "Stop" from the old notification (or a watch) no longer switches monitoring off for hours – it keeps monitoring
- Logs record when Android refuses to keep ChargeLog running in the background

## 3.8.8 (code 50)
- 🪵 Logs explain why monitoring stopped: which button (notification, Live tab, quick tile), restarts by Android, and when Android killed the app – plus whether ChargeLog's battery use is "Unrestricted"

## 3.8.7 (code 49)
- 💾 The charge in progress is saved every minute – an app update or restart no longer loses it: within 10 minutes it simply continues, otherwise it's filed in History
- 🚗 Car kits (car audio / hands-free) are no longer treated as headphones

## 3.8.6 (code 48)
- 🔋 Battery design capacity is now known on more phones: Galaxy S5 added, and any other phone falls back to the capacity its own system reports (works on LineageOS too) – better health and time estimates

## 3.8.5 (code 47)
- 🔋 AirPods scanning stays Apple-only and batched all the time – the old "unfiltered" fallback (which listened to every Bluetooth device nearby) is gone, saving battery
- If a Bluetooth scan fails, it waits a minute before trying again instead of retrying every few seconds
- Old headphone readings show "5 h ago" / "2 days ago" instead of thousands of minutes
- Logs: clearer lines (first reading, which notification is shown or hidden, AirPods levels) and update checks are recorded

## 3.8.4 (code 46)
- 🔔 Notifications: the two "Hide" buttons are now on/off switches that show whether 'Waiting for charger' and 'Live charging' are shown (they open Android's setting, which only you can change)

## 3.8.3 (code 45)
- Fixed: the notification could freeze on the last charging reading after unplugging, when "Waiting for charger" notifications were hidden
- 🪵 New: Settings → System → Logs – view, copy or share a diagnostic log for bug reports (plug / unplug, notifications, headphones, errors and crashes)
- A failing widget or tile update can no longer stop the notification from updating

## 3.8.2 (code 44)
- 👆 Swipe left / right to change tab; swipe right on a settings page to go back (Settings → Appearance to turn off)
- Back gesture now steps back inside the app – settings page → Settings → Live – and only closes it from the Live tab
- Updates now come from the renamed GitHub repository (ChargeLog), with the old address as a fallback

## 3.8.1 (code 43)
- ✨ Final new name: **ChargeLog** – a log of every charge, live. Settings, history and backups carry over; ChargeLab and ChargeScope backups can still be restored
- Exports and backups now go to Download/ChargeLog

## 3.8 (code 42)
- ✨ ChargeLab is now **ChargeScope** – new name, same app. Settings, history and backups carry over; older ChargeLab backups can still be restored
- Exports and backups now go to Download/ChargeScope

## 3.7 (code 41)
- 🧩 New widget look: Bar, Ring (battery % around, watts and temperature inside), Tiles or Text only
- Background Dark, Light, See-through or a colour, with opacity; shapes Rounded, Pill, Square or Circle
- Choose what it shows: watts, %, battery and CPU temperature, current, voltage, headphones, status
- Live preview in Settings → Widget & quick tile; the widget redraws itself when you resize it (can now be 1×1)

## 3.6.2 (code 40)
- ⚙ Settings: new "This device" card – device name, model, Android & One UI version, security patch, chipset, battery design capacity, root – tap to copy (handy for bug reports)

## 3.6.1 (code 39)
- 🔒 The ChargeLab widget now tells Android it can be placed on the lock screen too (Android 16 lock screen widgets, Good Lock LockStar)

## 3.6 (code 38)
- 🌙 Smart overnight charging: new Bedtime (default 22:00) – the plan only runs from bedtime until your alarm or ready-by time, so daytime and evening charging stay normal
- Daytime alarms no longer start the overnight plan

## 3.5.2 (code 37)
- Fixed: the headphones card title broke into several lines on the tablet ("AIR POD S")

## 3.5.1 (code 36)
- ⚙ Display settings: Status bar text, Floating overlay and Widget & quick tile are now separate menu items
- Back from "Customise overlay" returns to the Floating overlay page

## 3.5 (code 35)
- ⚙ Settings is now a tidy menu – Charging & battery, Display and App – each item opens its own page
- 🔋 Status bar icons: new black & white style (default) drawn in the text colour – battery with its charge level, battery with thermometer, CPU chip, bolt, hourglass, headphones. Colour emoji still available

## 3.4 (code 34)
- 🔋 Status bar text: tiny icons in front of each value – choose them one by one (⚡ watts, 🔋 battery %, 🌡 battery temperature, 🖥 CPU, ⏳ time to full, 🎧 headphones)
- New status bar value: CPU temperature
- Headphones can be switched on from the status bar settings too
- 🎧 Headphones have their own settings page (Settings → Headphone settings ›)

## 3.3.1 (code 33)
- 🎧 "Lowest bud only": status bar, bubble and notification show one number – the lower of the two buds (e.g. 🎧70%)

## 3.3 (code 32)
- 🎧 AirPods & Beats: broadcast scanning is back as the main method, rebuilt to scan the way MaterialPods does (Apple filter + 4-second batches handled by the Bluetooth chip) – on by default
- Direct connection moved to Advanced, off by default: most phones' Bluetooth refuses it because of an Android bug
- "Allow AirPods updates in the background" button is back
- Detection test runs both scan styles side by side

## 3.2.5 (code 31)
- 🎧 Direct connection stops retrying after two failed rounds (tries again when the AirPods reconnect or you run the detection test) – no endless attempts in the background
- AirPods card status stays on one line; full details are in the detection test

## 3.2.4 (code 30)
- 🎧 Direct connection tries each of Android's three ways to open the AirPods link, gives up on a silent one after 7 s and moves to the next
- Detection test logs every attempt

## 3.2.3 (code 29)
- 🎧 Direct connection keeps going when Android's audio list briefly misses the AirPods
- Detection test starts the direct connection at the beginning and lists what happened (connect, errors, packets)

## 3.2.2 (code 28)
- 🎧 Finds your AirPods even when Android's audio profiles don't list them yet (checks paired AirPods with a live link)
- Detection test shows connected audio devices, paired AirPods and starts the direct connection straight away

## 3.2.1 (code 27)
- 🎧 AirPods direct connection no longer needs root: ChargeLab now lifts Android's block for itself
- "Unlock with root" button now shows on rooted phones even before root was first used
- Detection test shows which connection method worked

## 3.2 (code 26)
- 🎧 AirPods & Beats – direct connection (experimental): left, right and case in 1% steps, read over the AirPods' own connection like MaterialPods; keeps updating while you listen
- Rooted phones: "Unlock direct connection with root" if Android blocks it
- Broadcast scanning is now an Advanced option, off by default – Location permission is only asked for if you turn it on
- Detection test shows the direct connection state and last packet

## 3.1.4 (code 25)
- AirPods: Bluetooth scanning now works like MaterialPods / PodsBattery – with Location permission Android passes all AirPods broadcasts to ChargeLab (your location is never read, stored or sent)
- Button to allow AirPods updates in the background
- Detection test shows the Location permission state

## 3.1.3 (code 24)
- AirPods: the battery message is now found anywhere in Apple's broadcast (it isn't always the first part)
- Detection test lists the types of Apple signals received, to pin down any remaining problem

## 3.1.2 (code 23)
- AirPods: only your own pair is shown – the model is matched to your connected AirPods' name (e.g. "AirPods Pro …"), other people's AirPods nearby are ignored
- New "My AirPods" choice (Auto or a specific model)
- Detection test also lists ignored nearby headphones

## 3.1.1 (code 22)
- Fix: after updating from 3.0, ChargeLab now asks for the Bluetooth "connect" permission needed for the combined headphone %
- AirPods: if the phone's Bluetooth chip drops filtered scans, ChargeLab switches to an unfiltered scan after 90 s
- New "Test headphone detection" button (Settings → Headphones) shows exactly what the phone receives
- The AirPods card shows how many signals have arrived

## 3.1 (code 21)
- 🎧 Other Bluetooth headphones: Soundcore, Galaxy Buds, Sony and most others – one combined %, the same value your phone's Bluetooth settings show
- Shown in the same Headphones card, status bar text, overlay and notification (e.g. 🎧72%)
- Low battery alert now covers all headphones
- Settings → Headphones: choose AirPods & Beats and/or other headphones

## 3.0 (code 20)
- 🎧 AirPods & Beats battery: left, right and case %, with charging status
- Read straight from the AirPods' own Bluetooth broadcast (like the iPhone pop-up) – no root, no extra app
- Live tab card, plus optional status bar text, overlay bubble and notification (e.g. 🎧80/70 ⌂45)
- Low battery alert for the earbuds
- Asks for "Nearby devices" once – never used for location

## 2.9 (code 19)
- Status bar text: new "Centre" position on phones and tablets without a camera in the middle (Camera = None)
- Smart placement (optional): an Accessibility service reads only the status bar layout, so the text stays clear of the clock, notification icons and system icons and moves aside as they change
- Camera choice now updates the Where list straight away

## 2.8.2 (code 18)
- Shorter dropdown choices (Default, White, Green, Amber, Black, Auto · After clock, Before icons…)
- All dropdown buttons have the same size, so text no longer squeezes on tablets
- "Default" colour = green while charging, amber on battery (now first in the list)

## 2.8.1 (code 17)
- Fix: status bar text could disappear for good after a full-screen app (video, game, camera) – it now always comes back when the status bar does
- Extra safety check that restores the text if Android misses an update

## 2.8 (code 16)
- Status bar text background: colour pill (black text), dark pill or light pill – readable on any status bar
- Auto colour (root): black text on light status bars, green/amber on dark ones – checked every 2 seconds
- Preview can show a light status bar to compare both looks

## 2.7 (code 15)
- Update screen shows the new version, its size and what's new before you download
- Live progress bar while downloading, with Cancel – also in a notification for automatic updates
- The overlay badge shows the download percentage (⬆ 52%)
- Rooted phones: ChargeLab reopens itself after a silent update
- "What's new" appears after every update, including versions you skipped
- Settings → App updates → Version history shows all changes

## 2.6 (code 14)
- Numbers use − / + buttons that stop at the ends (no more looping)
- Text choices (colour, position, shape…) open a dropdown list
- Settings → Notifications: hide "Waiting for charger" / "Live charging"
- Guide to hide Android's "displaying over other apps" notice
- Camera setting for status bar text: auto-detect, centre punch-hole or none

## 2.5 (code 13)
- Status bar text: after the clock, beside the camera or before the icons
- Fine-tune position, font size, colour, bold, shadow and content
- Hides in full-screen apps
- Option: watts as the notification icon

## 2.4 (code 12)
- Overlay customisation page with live preview
- Shapes, sizes, opacity, colours, one-line layout, content options
- Hide when full or in landscape, lock position, tap-through

## 2.3.1 (code 11)
- "How is this time calculated?" explanation with tonight's real numbers
- More accurate overnight timing (pauses and time at 100% no longer counted)

## 2.3 (code 10)
- New 🌙 Night tab: fast when low → slow mode → pause → full by your alarm
- Slow-mode and pause tests

## 2.2 (code 9)
- Custom charge limit (root)
- "Why is it slow?" explanations on the Live tab
- Cable / port and slower-than-usual charger alerts
- Weekly report and electricity cost
- Update badge on the overlay, tablet side rail

## 2.1.2 (code 8)
- Neutral example address in update settings

## 2.1.1 (code 7)
- Signing key moved to GitHub Secrets

## 2.1 (code 6)
- Overlay stays on screen after rotation
- In-app updates from GitHub, your website or Nextcloud

## 2.0.1 (code 5)
- Overlay status and Test overlay button

## 2.0 (code 4)
- Floating overlay, home-screen widget and Quick Settings tile
- Charger comparison, battery drain tracking, speed-by-% graph
- Capacity trend, backup & restore, themes incl. Material You
- Targets Android 16

## 1.2 (code 3)
- Health measured from real charging instead of the charge counter

## 1.1 (code 2)
- Tablet / landscape layout and more data without root

## 1.0 (code 1)
- First release
