# Installing Car Launcher on the head unit

## Install
1. Copy `dist/car-launcher.apk` to a USB stick and plug it into the unit.
2. Open the APK in the unit's file manager. If asked, allow installing unknown apps.
3. Open **Car Launcher** from the stock launcher's app list and look around. Until it is the
   Home app, Back takes you out of it.

## Set it up
1. **Location:** choose Precise and "While using the app". This is for the speed display.
2. **Song info:** tap the Now playing card and turn on Car Launcher.
   If the switch is greyed out, go to Settings > Apps > Car Launcher > ⋮ > Allow restricted settings.
   The play and skip buttons work even without this.
3. **Tiles:** it guesses which apps are Android Auto, Radio and Phone. Long-press a tile to change it.
4. **Home app:** All apps > List my apps > Home app, pick Car Launcher, then Set as default.
5. **Open at start-up:** the unit opens its own launcher when the car starts. To return to Car
   Launcher by itself: All apps > List my apps > Open at start-up, then turn on
   "Car Launcher: open at start-up". Android warns that such a service can observe your actions.
   This one only sees which app is in front, and acts for 45 seconds after the car starts.

Do not uninstall or disable the stock launcher: the car apps depend on it. It may flash up at
boot; press Home if it stays. You can also open it from All apps > List my apps, marked `[Home app]`.

## Bring back the app list
Save one file while the radio is playing and one while Android Auto music is playing. Go to the
Car Launcher home screen first each time: the radio is only checked while that is showing.
The file also lists what happened the last few times the car started.
All apps > List my apps > **Save to Downloads**. Copy the `car-launcher-….txt` file from Download
to the USB stick with the file manager, or photograph the screen. It gives the real names of the
stock apps, the Android version and the screen density.

## Check while parked, then with a passenger
- Is the screen readable in direct sun?
- Does the speed appear outdoors? The first GPS fix can take a few minutes.
- Do song info and the buttons work with Android Auto, Bluetooth and the Radio? Some stock apps do not
  share song info with Android, and then the card cannot show it.
- After switching the car off and on, does Car Launcher come back?
- Volume: the − and + buttons at the top press the head unit's own volume keys. With music
  playing, press + or − a few times. Once the launcher has worked out which message carries the
  volume level, the number appears and the slider can be dragged. If the slider ever shows a wrong
  number, hold the number to reset it, then press + or − a few times again.

## Building an update
    ./gradlew testDebugUnitTest assembleRelease
    cp app/build/outputs/apk/release/app-release.apk dist/car-launcher.apk

Raise `versionCode` in `app/build.gradle.kts` each time. Back up `~/.android/debug.keystore`:
updates signed with any other key are refused until the old version is uninstalled.
