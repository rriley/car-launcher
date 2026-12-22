# Car Launcher

A lightweight Android home-screen launcher (Kotlin, plain Views) for an aftermarket head unit
in a 2008 Land Cruiser Prado. The home screen has a volume bar, clock/date, GPS speed,
a now-playing card, and tiles for Android Auto, Radio, Phone and All apps. The app drawer includes
a "List my apps" diagnostics screen that stands in for ADB. INSTALL.md is the guide for the car.

## The head unit (verified from its exports)

- TopWay "T13" unit, probably an Allwinner A133. It is really **Android 10 (API 29)**, although
  it reports 12. It is 32-bit armeabi-v7a, 1280×720 at **160 dpi**, with 2 GB RAM. It is slow,
  so avoid animations and background work.
- **No ADB** of any kind. Every change reaches the car as an APK on a USB stick. Each test cycle
  means the owner drives out, installs, tries it, then saves an export with "List my apps › Save to
  Downloads" and copies it into `from_car/`.
- Stock packages:
  - launcher `com.dofun.variety` (never uninstall or disable it: the car apps depend on it)
  - wireless Android Auto: Tlink5 `com.zjinnova.zlink`
  - radio `com.tw.radio`, Bluetooth `com.tw.bt`
  - system service `com.tw.service`, EQ `com.tw.eq`
- Developer options password: `7890`.

## Firmware facts (found by reverse-engineering the stock APKs; don't re-derive)

The stock apps talk to the MCU through `android.tw.john.TWUtil`. It exists only in the firmware,
so the launcher reaches it by reflection: `TWUtil(channel)`, `open(short[] ids[, speed])`,
`start()`, `addHandler(tag, Handler)`, `write(what, arg1[, arg2])`, `stop()`, `close()`.
- **Channel 1 (MCU) is shared safely.** RadioLink and VolumeLink each open it with `start()`.
- **Channel 8 is the Bluetooth module's serial port.** Open, write and close per command.
  **Never `start()` it**, because that reads messages away from com.tw.bt.
- **Channel 16 is com.tw.service's.** Write only, and never start it, or it steals the
  steering-wheel key messages.
- **Radio (channel 1):**
  - Queries: 769,255 / 1025,255 / 1028,255. 769 a1==1 means the radio is on. 1025 a1=2 gives the
    frequency in arg2 and the station name in obj. 1028 carries the RDS name.
  - Seek: 1025,1,0 (up) and 1025,1,1 (down).
  - Reports: 1025 with a1=1 is the band (0 and 1 FM, 2 AM), with a1=4 the tuned preset's index, and
    with a1=0 flags, where 0x80 means it is storing stations. 1026 is a preset: the low byte of
    arg1 is the index (0-17), arg2 the frequency, 0 for an empty place.
  - Tune to a preset: 1026,index,band. Proven in the car (22 Dec 2026). Send no other
    form of 1026.
  - The stock radio code is inside com.tw.bt (class `b.b.a.b.j.b.g`); `next()` and `ke()` are its
    next and previous preset.
  - **Never send 1025,0**: it auto-stores stations and erases the presets.
- **Bluetooth music (channel 8):** `open(ids, 115200)`, then write 20,0 (play/pause), 20,2 (next)
  or 20,3 (previous). com.tw.bt ignores Android media keys, and leaks MediaSessions, one of which
  stays stuck at "playing". SessionTracker records the last change per session to find the live one.
- **Volume:**
  - The MCU sets the real volume. com.tw.service pins Android's STREAM_MUSIC at a fixed level,
    so AudioManager is useless here.
  - Message 515 reports it: arg1 holds the level in its low byte plus a mute flag in the top bit,
    and the low byte of arg2 is the max (40). Write 515,255 to query it.
  - One step: the virtual keys 513,1,1 (up) or 513,1,2 (down) on channel 16. Proven in the car,
    but the firmware's own volume overlay pops up with them, and not with 515,1,level. So since
    0.5.5 the buttons set the level, and the keys are only used while the level is unknown.
  - Set the level: 515,1,level. Mute: 515,0,1, unmute: 515,0,0. Both on channel 16, as
    com.tw.service's own volume window sends them (classes `Va`, `Ua`, `Ta`). Proven in the car
    (22 Dec 2026). Setting a level while muted also unmutes.
- **Day or night (channel 1):** message 516, as SystemUI
  reads it. arg1 is 1 in night mode; arg2 has the day brightness in its low byte and the night
  brightness in the next. Query with 516,255. **Never send 516,0,n or 516,1,n**: they set the
  brightness. In the car (22 Dec 2026) it went 0, 1, 0 within 9 s during the headlight test, without
  being asked again, so since 0.5.2 it chooses between the light day
  screen and the dark night one. the owner saw that work in the car (22 Dec 2026). Both brightnesses were 10.
- **Android Auto (Tlink5):**
  - Its MediaSession has no metadata, but media keys sent to its session work.
  - It broadcasts the action `com.zjinnova.zlink` with an extra `status`: MAIN_AUDIO_START/STOP,
    CONNECTED, DISCONNECT, MAIN_PAGE_SHOW/HIDDEN.
- **Known and left alone: back to the launcher after start-up.** If an app is opened within
  seconds of start-up, the launcher comes back to the front a few seconds later. It arrives
  with com.tw.bt's "Pair success" toast, which is shown when the phone's hands-free link
  connects; that code opens no screens. Tlink5 logs "ENTER" about 4 s after boot. The
  firmware also kills and restarts the launcher's process now and then (paired "launcher
  started" events). The cause was never confirmed, and the owner chose not to chase it.
  One clue (22 Dec 2026): 3 s after "ENTER", com.tw.service itself brought the home screen to front.
  HomeActivity's arrival logging (`logArrival`, "home shown") was written for this, and it
  needs the event log switched on.
- `stock/` holds the stock APKs saved from the unit (kept locally, not in the repo):
  - com.tw.service, com.tw.bt, com.tw.eq, com.tw.core, com.tw.coreservice
  - SystemUI, which has the volume and status-bar code
  - com.dofun.carsetting
  Inspect them with `~/Android/Sdk/build-tools/*/dexdump -d` on each `classes*.dex`
  (jadx is not available). Unzip into the session scratchpad, not the repo.

## Code map (`app/src/main/java/info/vsecurity/carlauncher/`)

- `HomeActivity` handles the screen.
- `CarActivity` is the base of all three screens. It picks the day (`values/`) or night
  (`values-night/`) colours from `LauncherApp.night`, which HomeActivity sets from message 516. Use
  `@color/…` in layouts and icons, never fixed colours. The status bar stays dark in both, because
  nobody has checked whether the firmware's icons can turn dark. Without a report it stays dark.
- `MediaMonitor` + `NowPlaying` choose what the card shows and where its buttons go. NowPlaying is
  pure logic and unit-tested.
- `RadioLink`/`TunerState`, `BluetoothLink` and `VolumeLink`/`VolumeState` are the TWUtil wrappers.
- `Tiles`/`TileMatcher` assign tiles. `SpeedMonitor`/`SpeedFilter` handle GPS speed.
- `DiagnosticsActivity` is the export, and `EventLog` keeps the last 150 events for it. The
  event log is **off since 0.5.3** (`EventLog.ENABLED`), because everything it was watching is
  confirmed; the calls stay in place. **When adding behaviour that can only be tested in the
  car, set it to true and log to EventLog, or add a diagnostics
  row**, because the export is the only feedback channel.
- `app/src/debug/java/android/tw/john/TWUtil.java` is a fake MCU for debug builds. It provides
  the radio (98.5 FM "Car FM", four presets) and the volume (message 515), and logs to tag
  `FakeRadio`. `adb shell setprop debug.carlauncher.night 1` (or 0) works its
  headlights. It throws on a command we should never send.
  Release builds use the firmware's class.

## Build, test, deliver

- Build: `./gradlew testDebugUnitTest assembleRelease lintRelease`. The release APK is
  R8-minified and signed with `~/.android/debug.keystore`, which must stay the same key or
  updates won't install.
- Settings: minSdk 28, targetSdk 31, plain Android Views. The only dependency is junit; keep it
  that way.
- For each version:
  1. Bump `versionCode`/`versionName` in `app/build.gradle.kts`.
  2. Copy the release APK to `dist/car-launcher.apk`.
  3. Update INSTALL.md if anything changes for the owner.
- Emulator: the AVD `car29` (API 29, 1280×720) is the main test device. Start it with
  `~/Android/Sdk/emulator/emulator -avd car29 -port 5584 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect`,
  using `setsid nohup … &`. Stop it with `adb -s emulator-5584 emu kill`.
  - Install the debug APK, then check with screenshots (`adb exec-out screencap -p`) and with
    `uiautomator dump`, reading view ids such as `media_title` and `volume_level`.
  - Check the layout at the unit's 160 dpi; the sizes in `values/dimens.xml` are for that alone.
    If the AVD is set to another density, use `adb shell wm density 160`, then
    `wm density reset` afterwards.
  - `car28` and `car31` exist for API checks.

## Working with the owner

- The owner tests in the car and drops logs into `from_car/`. That folder is git-ignored: **never commit
  logs**. Stock APKs saved there belong in `stock/`.
- Commit only when asked, one commit per version, with a "(0.x.y)" suffix in the subject.
- When something can't be verified without the car, say so plainly and make the next export
  answer the open question.
