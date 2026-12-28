# Car Launcher

A simple, fast home screen for Android car head units built on TopWay firmware. The controls are large,
and the screen changes colours with the headlights.

| Day | Night |
|---|---|
| ![Day screen, in sand and teal](docs/day.png) | ![Night screen, in black and amber](docs/night.png) |

## Features

- **Volume** bar that controls the head unit's real volume, with mute.
- **Now playing** card for the radio, Bluetooth music, Android Auto and other media apps, with skip and
  play/pause buttons. On the radio, skip steps through your saved stations, and holding it searches for
  the next one.
- **Offline map** showing where the car is, with its GPS speed in km/h or mph. It covers Qatar, Saudi
  Arabia, the UAE, Bahrain, Kuwait and Oman, and never needs the internet. It turns so that
  the direction of travel is up. It shows roads and places, but has no route directions or search.
- **Tiles** for Android Auto, Radio, Phone and all apps. You choose which app each of the first three
  opens.
- **Day and night colours** that follow the unit's night mode, which normally follows the headlights.
- **Updates on request:** "Check for updates" looks for a new version on GitHub and installs it. The app
  goes online only while that screen is open.
- **Light on the hardware:** plain Android Views, no animations and no third-party libraries in the app.

## Will it work on my unit?

It has been tested on one unit only: a TopWay "T13" (Allwinner A133, Android 10, 1280×720) in a 2008
Toyota Land Cruiser Prado. Units whose stock apps have package names starting with `com.tw.` are the
most likely to work. The map and "Check for updates" are newer, and have only been tested on emulators so
far.

On other units with Android 9 or later, the map, speed, tiles and media controls should still work,
but the volume bar, the radio on the card and the day colours need TopWay firmware.

## Getting started

Download the APK from the [latest release](https://github.com/rriley/car-launcher/releases/latest) and
install it from a USB stick. It includes the map.

To build it yourself, make the map first, as [INSTALL.md](INSTALL.md) explains; without it the app says
"No map in this build". Then:

    ./gradlew assembleRelease

[INSTALL.md](INSTALL.md) covers building, installing, setting up and using it. Keep the stock launcher
installed, because other car apps may depend on it.

## How it works

On these units, a separate controller (the MCU) handles the volume, the radio and the headlight signal,
and Android's normal APIs can't control them. The launcher talks to it through a class in the firmware,
`android.tw.john.TWUtil`.

There seems to be no official documentation for that interface. What the launcher uses was worked out
from other people's radio apps (see Credits), from reading the stock apps, and by testing in a car.
[CLAUDE.md](CLAUDE.md) has the message numbers, the commands that must never
be sent, and a map of the code. It is written for AI coding agents, but is just as useful to people.
Debug builds include a fake MCU, so most of the app can be tried on an emulator.

## Credits

These projects showed how to talk to TopWay units:

- [tw-radio](https://github.com/dani860/tw-radio) by dani860
- [Radio-MST768](https://github.com/dipcore/Radio-MST768) by dipcore
- [CarRadio](https://github.com/ivvlev/CarRadio) by ivvlev
- [CarRadio](https://github.com/nikhil914/CarRadio) by nikhil914
- [TheCarLauncher](https://github.com/LazarC11/TheCarLauncher) by LazarC11, for Android Auto on these units

The map is made from [OpenStreetMap](https://www.openstreetmap.org/copyright) data, using extracts from
[Geofabrik](https://download.geofabrik.de/) and [osmdata.openstreetmap.de](https://osmdata.openstreetmap.de/).

## Disclaimer

This is an unofficial hobby project, with no connection to TopWay or any other manufacturer. It sends
undocumented commands to the head unit, so use it at your own risk. Set it up while parked. The speed
comes from GPS and does not replace the car's speedometer.

## Licence

Car Launcher is free software under the [GNU General Public License, version 3](LICENSE). It comes
with no warranty.

The map file is separate: it is © OpenStreetMap contributors, under the
[Open Database License](https://opendatacommons.org/licenses/odbl/). If you pass on an APK with the map in
it, keep the credit on the map visible.
