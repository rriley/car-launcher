# Car Launcher

A lightweight Android home-screen launcher (Kotlin, plain Views) for TopWay-based car head units. The
home screen has a volume bar, an offline map with GPS speed, a now-playing card, and tiles for Android
Auto, Radio, Phone and All apps. The app drawer includes a "List my apps" diagnostics screen that
stands in for ADB. [README.md](README.md) introduces it, and
[INSTALL.md](INSTALL.md) is the user's guide.

## The head unit

Everything here was checked on one unit, a TopWay "T13" with an Allwinner A133.

- It is really **Android 10 (API 29)**, although it reports 12. It is 32-bit armeabi-v7a, 1280×720 at
  **160 dpi**, with 2 GB RAM. It is slow, so avoid animations and background work.
- **It has no ADB.** Every change reaches the car as an APK on a USB stick, and the only feedback is
  the file that "List my apps › Save to Downloads" writes (the *export*). A test cycle is slow, so
  check everything possible on an emulator first.
- Stock packages:
  - launcher `com.dofun.variety` (never uninstall or disable it: the car apps depend on it)
  - wireless Android Auto: Tlink5 `com.zjinnova.zlink`
  - radio `com.tw.radio`, Bluetooth `com.tw.bt`
  - system service `com.tw.service`, EQ `com.tw.eq`
- Developer options password: `7890`.

## Firmware interface

Found by reading the stock APKs, and confirmed in the car unless noted.

The stock apps talk to the MCU through `android.tw.john.TWUtil`. It exists only in the firmware, so
the launcher reaches it by reflection: `TWUtil(channel)`, `open(short[] ids[, speed])`, `start()`,
`addHandler(tag, Handler)`, `write(what, arg1[, arg2])`, `stop()`, `close()`. Commands below are
written as `what,arg1,arg2`.

### Never do these

- **Never send `1025,0`.** It auto-stores stations and erases the presets.
- **Never send `516,0,n` or `516,1,n`.** They set the screen brightness.
- **Never send any form of `1026` except `1026,index,band`.**
- **Never `start()` channel 8 or 16.** That reads messages away from the stock apps: Bluetooth's on 8,
  and the steering-wheel keys on 16.

### Channels

- **1, the MCU:** can be shared. `RadioLink` and `VolumeLink` each open it with `start()`.
- **8, the Bluetooth module's serial port:** open, write and close for each command.
- **16, com.tw.service's own:** write only.

### Radio (channel 1)

- Queries: `769,255`, `1025,255`, `1028,255`.
- Commands: seek up `1025,1,0`, seek down `1025,1,1`, tune to a preset `1026,index,band`.
- Reports:

  | Message | Meaning |
  |---|---|
  | 769 | The radio is on when arg1 is 1 |
  | 1025, arg1 0 | Flags in arg2; `0x80` means it is storing stations |
  | 1025, arg1 1 | Band in arg2: 0 and 1 are FM, 2 is AM |
  | 1025, arg1 2 | Frequency in arg2, station name in obj |
  | 1025, arg1 4 | Index of the tuned preset in arg2 |
  | 1026 | A preset: index (0-17) in arg1's low byte, frequency in arg2, 0 when empty |
  | 1028 | RDS name |

- The stock radio code is inside com.tw.bt, class `b.b.a.b.j.b.g`; `next()` and `ke()` are its next
  and previous preset.

### Bluetooth music (channel 8)

- `open(ids, 115200)`, then write `20,0` (play/pause), `20,2` (next) or `20,3` (previous).
- com.tw.bt ignores Android media keys. It also leaks MediaSessions, one of which stays stuck at
  "playing", so `SessionTracker` records each session's last change to find the live one.

### Volume

- The MCU sets the real volume. com.tw.service pins Android's STREAM_MUSIC at a fixed level, so
  AudioManager is useless here.
- Message 515 reports it: arg1 has the level in its low byte and a mute flag in the top bit, and
  arg2's low byte is the maximum (40). Query it with `515,255` on channel 1.
- On channel 16: set the level with `515,1,level`, mute with `515,0,1`, unmute with `515,0,0`. These
  are what com.tw.service's own volume window sends (classes `Va`, `Ua`, `Ta`). Setting a level also
  unmutes.
- The virtual volume keys, `513,1,1` (up) and `513,1,2` (down) on channel 16, work too, but make the
  firmware's own volume overlay pop up. Use them only while the level is unknown.

### Day or night (channel 1)

- Message 516, which SystemUI also reads. arg1 is 1 in night mode. arg2 has the day brightness in its
  low byte and the night brightness in the next.
- Query it with `516,255`. It also reports by itself when the headlights go on or off.

### Android Auto (Tlink5)

- Its MediaSession has no metadata, but media keys sent to that session work.
- It broadcasts the action `com.zjinnova.zlink` with an extra `status`: MAIN_AUDIO_START/STOP,
  CONNECTED, DISCONNECT, MAIN_PAGE_SHOW/HIDDEN.

### Known issue: back to the launcher after start-up

If an app is opened within seconds of start-up, the launcher comes back to the front a few seconds
later. The cause is not confirmed, and this has been left alone on purpose. What is known:

- com.tw.service has been logged bringing the home screen to the front 3 to 8 s after Tlink5 reports
  the status "ENTER".
- It coincides with com.tw.bt's "Pair success" toast, shown when the phone's hands-free link connects,
  but that code opens no screens.
- The firmware also kills and restarts the launcher's process now and then, which shows as paired
  "launcher started" events.

`HomeActivity.logArrival` and the "home shown" event record this when the event log is on.

### Reading the stock APKs

These facts came from the unit's stock APKs. They belong to their makers, so they are not in the repo:
"Save stock apps" in "List my apps" copies them from a unit, and `stock/` is git-ignored for keeping
them locally. **Never commit them.** The useful ones are com.tw.service, com.tw.bt, com.tw.eq,
com.tw.core, com.tw.coreservice, com.dofun.carsetting, and SystemUI (volume and status bar). Read them
with `dexdump -d` from the Android SDK's build-tools. Unpack them outside the repo.

## Not yet checked in the car (as of 0.6.4)

The offline map (0.6.0 on) and updating (0.6.3 on) have only been tested on emulators. The next export
answers most of this. Delete each point once it is settled.

- **Map drawing speed:** the slowest draw took about 105 ms on the emulator, and the A133 is much slower.
  If names lean or edges stay blank in bends, look at `MAX_LEAN`, `SPARE` and `OVERSIZE` in `MapView`.
  See the "Map" row.
- **GPS direction:** turning the map needs fixes with a bearing. The "Map" row counts them. Without any,
  north stays up.
- **Updating:** whether the unit reaches GitHub, has the "Install unknown apps" screen, and lets
  `PackageInstaller` work. See the "Last update" row. A USB stick always remains as the way back.

## Code map (`app/src/main/java/info/vsecurity/carlauncher/`)

- `HomeActivity` is the home screen, `DrawerActivity` the app drawer, and `DiagnosticsActivity` "List
  my apps" and its export.
- `CarActivity` is the base of every screen. It picks the day (`values/`) or night (`values-night/`)
  colours from `LauncherApp.night`, which HomeActivity sets from message 516. Without a report the
  screen stays dark.
  - Use `@color/…` in layouts and icons, never fixed colours.
  - The status bar is dark in both modes, because it is not known whether the firmware's status icons
    can turn dark.
- `MediaMonitor` and `NowPlaying` choose what the card shows and where its buttons go. NowPlaying is
  pure logic and unit-tested.
- `RadioLink`/`TunerState`, `BluetoothLink` and `VolumeLink`/`VolumeState` wrap TWUtil.
- `Tiles`/`TileMatcher` assign apps to tiles. `SpeedMonitor`/`SpeedFilter` handle GPS speed, and
  SpeedMonitor also passes each position on to the map.
- `MapView` shows the offline map, with the direction of travel up. It has `MapRenderer` draw a bitmap
  larger than itself on a background thread, and only shifts and turns that while the car moves or a
  finger drags. It is redrawn after a turn of more than 8°, so that the names are level again. A dragged
  map stops turning, and goes back to the car after 15 s. `MapData` reads the file and `MapProjection`
  does the Web Mercator maths; both are pure Kotlin and unit-tested.
  - Below `HomeActivity.DIRECTION_KMH` the last direction stays, because a parked car's is random.
  - The map file, `app/src/main/assets/gcc.map`, is git-ignored and made by `tools/build_map.py`, which
    documents its format. Change the version byte in both when the format changes. Builds without the
    file work, but have no map: check it is there before making a release.
  - Don't fetch tiles from tile.openstreetmap.org instead: its policy forbids prefetching and offline use.
  - The credit "© OpenStreetMap contributors" must stay visible; the data's licence (ODbL) requires it.
  - The "Map" diagnostics row has draw times and whether GPS fixes have a direction. Keep positions out
    of it, because exports get passed around.
- `UpdateActivity` ("Check for updates" in the drawer) and `Updates` get the latest GitHub release, check
  its SHA-256 and pass it to Android's `PackageInstaller`. The app must go online only while that screen
  is open. The "Last update" diagnostics row says how it went.
  - After an update another launcher may show once, although Car Launcher is still the Home app: Android
    looks for a home screen while ours is being replaced. Pressing Home brings it back.
- `EventLog` keeps the last 150 events for the export. It is normally off (`EventLog.ENABLED`).
  **When adding behaviour that can only be tested in the car, switch it on and log to it, or add a
  diagnostics row.** Switch it off again once the behaviour is confirmed, leaving the calls in place.
- `app/src/debug/java/android/tw/john/TWUtil.java` is a fake MCU for debug builds. It has a radio
  with four presets, a volume and headlights (`adb shell setprop debug.carlauncher.night 1`, or 0). It
  logs to the tag `FakeRadio` and throws on commands that must never be sent. Release builds use the
  firmware's class.

## Build and test

- Build: `./gradlew testDebugUnitTest assembleDebug assembleRelease lintRelease`. Gradle itself runs
  on Java 21, set in `gradle/gradle-daemon-jvm.properties`. Don't raise that to 25: Gradle may then
  share the daemon of VS Code's Java extension, whose Java 25 has no `jlink`, and the build fails.
- The release APK is R8-minified and signed with `~/.android/debug.keystore`. The key must stay the
  same, or updates won't install.
- minSdk is 28 and targetSdk 31. The only dependency is junit, for tests; keep it that way.
- Test the debug APK on an API 29 emulator at 1280×720 and 160 dpi (`adb shell wm density 160`),
  because `values/dimens.xml` is sized for that alone. Use other API levels for compatibility checks.
- The emulator mixes its own position in the USA, and fixes without a speed, into positions sent with
  `adb emu geo nmea`, so the map jumps and the speed drops to 0 now and then. That is not the app.
- For a made-up drive, send GPGGA and GPRMC sentences about twice a second, each with its checksum. The
  emulator reads GPRMC's speed as m/s, not knots.
- Emulators keep their settings between sessions. If updating says "Can't reach GitHub", check that
  airplane mode isn't still on.
- Check with screenshots (`adb exec-out screencap -p`) and `uiautomator dump`, reading view ids such as
  `media_title` and `volume_level`.

## Releases and commits

- For each version, bump `versionCode` and `versionName` in `app/build.gradle.kts`, copy the release
  APK to `dist/car-launcher.apk` (git-ignored), and update README.md (with its
  screenshots in `docs/`) and INSTALL.md if anything changes for users.
- Installed copies find a version only once it is a GitHub release: tag `v` + `versionName`, not a draft or
  pre-release, with the APK attached as `car-launcher.apk`. Its notes are shown in the car as plain text,
  so start with what changed. Publish only when asked: push `main`, then
  `gh release create vX.Y.Z dist/car-launcher.apk --target <commit> --title "Car Launcher X.Y.Z" --notes-file <file>`.
  Download the APK again and compare its SHA-256 with the one in `dist/`.
- To test updating, build a release APK with a lower version than the published one and update from that.
- Commit only when asked: one commit per version, with the version in the subject, as in "(0.5.5)".
- **Never commit exports.** They list everything installed on a unit. Keep them in `from_car/`, which
  is git-ignored.
- When something can't be verified without the car, say so plainly, and make the next export answer
  the open question.
