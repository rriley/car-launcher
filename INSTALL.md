# Installing Car Launcher

Car Launcher is a home screen for TopWay-based Android head units: volume, an offline map with GPS
speed, what's playing, and large tiles for Android Auto, Radio, Phone and all apps.

## What you need

- **A head unit running Android 9 or later.** The layout is made for a 1280×720 screen at 160 dpi.
- **TopWay firmware**, for the volume bar, the radio on the now-playing card, Bluetooth music
  buttons and the day/night colours. These units have stock apps whose package names start with
  `com.tw.`, such as `com.tw.radio`. On other units those parts do nothing, and the screen stays dark.
- **A USB stick.** ADB is not needed.

It has only been tested on one unit: a TopWay "T13" (Allwinner A133) that reports Android 12 but is
really Android 10. Other firmware versions may behave differently, so try it while parked, starting
at a low volume.

## Get the APK

Download `car-launcher.apk` from the
[latest release](https://github.com/rriley/car-launcher/releases/latest) and go on to "Install it". The
next two sections are only for building it yourself. An APK you build is signed with your own key, so it
can't update a downloaded one, or the other way round, without uninstalling first.

## Make the map

The map is not in the repository, because it is about 40 MB and changes completely with every update.
Make it once, and again whenever you want newer roads. The downloads are about 1.2 GB, and the script
needs Python 3 and several GB of memory. It takes a few minutes. The commands are at the top of
[tools/build_map.py](tools/build_map.py); the result is `app/src/main/assets/gcc.map`.

For another part of the world, use another [Geofabrik](https://download.geofabrik.de/) extract with its
`.poly` file. The app shows Doha until the GPS first finds the car.

## Build the APK

You need the Android SDK and Java. Gradle runs on JDK 21, and downloads it if you don't have it.

    ./gradlew testDebugUnitTest assembleRelease

The APK is `app/build/outputs/apk/release/app-release.apk`. It is signed with your own
`~/.android/debug.keystore`. Keep a backup of that file: Android refuses an update signed with a
different key until the old version is uninstalled.

## Install it

1. Copy the APK to the USB stick and plug it into the unit.
2. Open the APK in the unit's file manager. If asked, allow installing unknown apps.
3. Open **Car Launcher** from the stock launcher's app list and look around. Until you make it the
   Home app, Back takes you out of it.

## Update it

With the unit online, open All apps > **Check for updates**. If there is a new version, it shows what
changed; tap **Download and install**, which downloads about 40 MB. The first time, Android asks you to
allow Car Launcher to install apps: turn that on, go back and tap the button again. Your settings stay.
If the stock launcher shows afterwards, press Home.

Versions before 0.6.3 don't have that button. Update those from a USB stick, by installing the new APK
over the old version. That also works for a unit without internet.

An APK you built yourself can't be updated this way, because of its different key. Raise `versionCode`
in `app/build.gradle.kts`, build again, and install over the old version.

## Set it up

1. **Map and speed:** allow location when asked, choosing Precise and "While using the app" if offered.
2. **Song info:** tap the now-playing card and turn on Car Launcher under Notification access. If the
   switch is greyed out, go to Settings > Apps > Car Launcher > ⋮ > Allow restricted settings. The
   play and skip buttons work without this.
3. **Tiles:** the launcher guesses which apps are Android Auto, Radio and Phone. Long-press a tile to
   choose another app.
4. **Home app:** open All apps > List my apps > Home app and choose Car Launcher.

**Do not uninstall or disable the stock launcher.** Other car apps may depend on it. It may appear
briefly at start-up; press Home if it stays.

## Using it

- **Volume:** drag the round knob, or press − and +, which repeat while held. Tapping elsewhere on the
  bar does nothing, so a stray touch can't make it loud. Tap the number to mute or unmute. Changing
  the volume also unmutes.
- **Radio:** with the radio on, the skip buttons step through your saved stations. Hold one to search
  for the next station.
- **Day and night:** the screen is sand-coloured by day and dark while the unit is in night mode,
  which normally follows the headlights.
- **Map:** it turns so that the direction you are driving in is always up. When the car stops, it keeps
  the last direction. After a start, north is up until the car moves. Press + and − to zoom. Drag the
  map to look around; the round button, or 15 seconds without touching it, takes it back to the car.
  A faded arrow means the GPS has lost the car, and the map shows its last known place.
- **Speed:** tap it to change between km/h and mph. It comes from GPS, needs a view of the sky, and can
  take a few minutes to appear the first time. It is not a replacement for the car's speedometer.

## If something doesn't work

- **"Can't reach GitHub".** The unit needs internet, from Wi-Fi or a phone's hotspot, for example. A wrong
  date or time also stops it.
- **The card shows no song title.** Check Notification access. Some apps, including some Android Auto
  apps, don't share song info with Android, so there is nothing to show.
- **The map is empty.** "No map in this build" means the APK was built without the map file. "Outside
  the map's area" means the car is outside the six Gulf countries, or the GPS is wrong.
- **The volume shows "–".** The unit hasn't reported its volume. If it stays that way, the firmware
  probably isn't TopWay's, or works differently.
- **The stock launcher comes back.** Set the Home app again (see "Set it up").

For more detail, open All apps > **List my apps**, which shows the real Android version, the screen,
the installed apps and what the firmware answered. First visit the home screen with the radio or
music playing, because the firmware is only checked while that is showing. **Save to Downloads** writes
it all to a `car-launcher-….txt` file. It lists every app on the unit, so read it before posting it
publicly.

To go back to the stock launcher, choose it under All apps > List my apps > Home app, then uninstall
Car Launcher.
