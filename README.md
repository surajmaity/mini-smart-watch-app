# Mini OnWear

A lightweight companion app for Realme and DIZO smartwatches that needs no location permission and no account.
Tested on the DIZO Watch 2 only.

A small replacement for the OnWear app (HTSmart wristband2 stack), in plain Android framework Java with no third-party libraries.

## Screenshots

<p>
  <img src="docs/screenshots/home.png" alt="Home" width="30%">
  <img src="docs/screenshots/watch.png" alt="Watch settings" width="30%">
  <img src="docs/screenshots/editor.png" alt="Face editor" width="30%">
</p>

<p>
  <img src="docs/screenshots/faces-modern.png" alt="Modern faces" width="30%">
  <img src="docs/screenshots/faces-retro-tech.png" alt="Retro tech faces" width="30%">
  <img src="docs/screenshots/faces-pixel-worlds.png" alt="Pixel worlds faces" width="30%">
</p>

## What it does

- **Home**: steps, heart rate, sleep, blood oxygen; day, week and month history
- **Workouts** recorded on the watch, with optional upload to Strava (your own API key)
- **Watch**: alarms, reminders, automatic measuring, do not disturb, raise to wake (always on), language, time format, weather,
  watch faces (ready-made, your own, or from files), camera remote, find watch, find phone, music control, restart, reset
- **You**: profile, goals, units
- "Stay connected" keeps the watch connected while the app is closed; off by default

Features your watch doesn't report are hidden.

## Build and install

Requirements: JDK 17+, Android SDK (platform 36, build-tools 36).

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
gradle assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release build is smaller and faster. `gradle assembleDebug` makes one that can be inspected with `adb shell run-as`; either installs
over the other and keeps the data.

Not affiliated with DIZO, realme or OnWear.

## Custom firmware (experimental)

The app doesn't need it. If you want to go further, [the custom firmware guide](docs/custom-firmware.md) explains how the watch could be opened,
backed up and flashed. **It is a plan that has not been tested on a real watch yet**, and it can break yours.

[![Video: flashing the watch, step by step](docs/firmware/poster.jpg)](docs/custom-firmware.md)

[Watch the video](docs/firmware/watch-flashing.mp4) (1:47)

## Watch faces

The ready-made faces are original designs. The background of "After Dark" is adapted from
[a laser show photograph](https://commons.wikimedia.org/wiki/File:Laserbeam_laser_show_during_the_Lampionfest_in_Bad_Westernkotten_2024-08-17_4.jpg)
by Nakonana ([CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/)), cropped and graded; that face is shared under the same licence.
The fonts Inter and Tourney are under the SIL Open Font License, see `app/src/main/assets`.
