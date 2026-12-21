# Project brief: custom launcher for my Android car head unit

## Goal
Build a lightweight, custom Android home-screen launcher for an aftermarket Chinese Android head unit in my car. It must run well on a low-spec device (2 GB RAM, 1280×720) and be easier and nicer to use than the stock launcher or third-party car launchers (FCC, AGAMA, CarWebGuru).

## The car
- 2008 Toyota Land Cruiser Prado (J120 / 120 series)
- Strong sun, so a dark, high-contrast UI is needed

## The head unit (from its System Info screen)
| Field | Value |
|---|---|
| Boot version | GB0xLH0_M8_JYY09K720L35QH07_90_241030 |
| MCU version | T13.1.1-100-10-A6939D-250505(6) |
| Application version | V13_20251121.114703_APP-THEME1 |
| System version | V13.1.1_20251121.115731_OS-EN |
| Android version (reported) | 12 (may be inflated, which is common on budget units) |
| Screen | 1280×720 |
| RAM / storage | 2 GB / 32 GB |
| CarSetting version | master.20251016_1453 |
| CAN version | Unknown (no CAN decoder detected; normal for a J120) |

**Likely platform:** a generic "T13" Chinese head unit, probably on the **Allwinner A133** SoC (quad-core Cortex-A53, entry-level GPU). Other owners with the same T13.1.1-…-A6939D MCU string and V13.1.1 system describe units sold as "T100" / "T196B-T100". The stock launcher is reportedly called "infinite launcher". Other units in this family are reported to use a QN8035 radio chip and a PT2313 audio chip (not confirmed on mine).

Known performance limit: struggles to multitask (e.g., video and GPS at the same time). The launcher must be light: no heavy animations or live wallpapers.

## Access and unlock codes that worked on this unit
- **Developer options password:** `7890`
- **USB debugging password:** `john@tw-desktop`
- USB debugging is now **enabled**, but the device's USB ports don't allow a debugging connection.
- Factory settings password: not yet confirmed. Common ones for these units are 8888, 1617, 126, 3368.

## ADB status: not working
- There is **no Wireless debugging** option in Developer options.
- `adb connect <ip>:5555` over a phone hotspot was **refused**, so the unit isn't listening on the network.
- ADB over USB has not worked so far. Untested:
  - a **USB-A to USB-A** cable on each of the unit's USB leads
  - a "USB mode: Host/Device/OTG" toggle in factory settings
  - a port scan (e.g., the Fing app) for ADB on a port other than 5555
- **Plan assumes no ADB.** The APK will be installed from a USB stick using the unit's file manager, then set as the home app under Settings → Apps → Default apps → Home app.

## Launcher requirements (draft, to be confirmed with me)
- **Home screen:** big tiles for the apps I use most (CarPlay/Android Auto app, Radio, Phone/Bluetooth), a large clock and date, and the current speed as calculated by GPS.
- **Media card:** now-playing info and play/pause/next/previous for any app (via NotificationListenerService / MediaSession). Needs Notification access.
- **App drawer:** every installed app, including the stock Radio, Bluetooth, EQ and car settings apps.
- **"List my apps" debug screen:** shows package and activity names of all installed apps. This replaces `adb shell pm list packages`, so we can find the stock apps' names and open them directly.
- **Nice-to-haves:** a GPS speedometer, automatic night mode at sunset, swipeable pages.
- Landscape only, designed for 1280×720, large touch targets for use while driving.

## Constraints and known limits
- Radio tuning, CAN, the MCU and steering-wheel buttons are controlled by the manufacturer's private code. The launcher can **open** the stock Radio app, but it can't tune stations itself.
- On these units, the stock launcher may briefly appear at boot even when another launcher is the default. Pressing Home switches to the custom one. Without ADB, `cmd package set-home-activity` isn't available to work around this.
- **Don't uninstall or disable the stock launcher.** The car apps depend on it.
- Use minSdk compatible with Android 12 (API 31), and possibly lower in case the reported Android version is inflated. Consider minSdk 26–28 for safety.

## Build and delivery
- Native Android app (Kotlin), producing a signed, installable **APK** (a debug-signed APK is fine for sideloading).
- I'll copy the APK to a USB stick and install it on the head unit.

## Open questions for the next chat
1. Exactly which apps go on the main screen?
2. Look and feel: a minimal flat design, or something that resembles a car dashboard?
3. Any extras from the nice-to-have list?