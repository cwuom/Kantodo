# Kantodo

English | [中文](./README.md)

A to-do app for Android with a sleep guard: at bedtime the screen turns gray and locks itself at intervals, and it goes back to normal when it is time to get up.

<p align="center">
  <img src="./docs/screenshots/en/today.webp" width="24%" alt="Today">
  <img src="./docs/screenshots/en/add.webp" width="24%" alt="Add a task">
  <img src="./docs/screenshots/en/plan.webp" width="24%" alt="Plan">
  <img src="./docs/screenshots/en/focus.webp" width="24%" alt="Focus">
</p>
<p align="center">
  <img src="./docs/screenshots/en/stats.webp" width="24%" alt="Statistics">
  <img src="./docs/screenshots/en/sleep.webp" width="24%" alt="Sleep">
  <img src="./docs/screenshots/en/hold.webp" width="24%" alt="Forced lock">
  <img src="./docs/screenshots/en/lock.webp" width="24%" alt="Lock screen">
</p>

## Features

- Add tasks by typing one line in everyday language
- Interface and text recognition in English, Simplified and Traditional Chinese, Japanese, Korean, Spanish, French, German, Portuguese and Russian
- Repeat rules that skip, postpone or move up when they hit workdays, days off or holidays
- Tasks with a duration are checked in first and completed when the time is up
- Pop-up reminders that wake the screen and repeat if ignored
- Change today's time only, optionally shifting everything after it
- Focus timer that pauses when you leave the app
- Statistics for missed tasks, sleep and app usage, kept on the device
- Import and export as ics, csv or plain text

Examples of what gets recognised:

| Input | Title | When |
| :--- | :--- | :--- |
| `remind me to call mom every Friday at 6pm` | call mom | Fridays at 18:00 |
| `water the plants every 3 days at 8pm for 15 min #home` | water the plants | every 3 days at 20:00, 15 min |
| `take vitamins at 8am and 8pm` | take vitamins | 8:00 and 20:00, added as two tasks |
| `毎週月曜 19時 ジム 1時間` | ジム | Mondays at 19:00, 1 h |

## Sleep tracking

<p align="center">
  <img src="./docs/screenshots/en/night.webp" width="24%" alt="One night in detail">
  <img src="./docs/screenshots/en/trend.webp" width="24%" alt="Sleep trend">
  <img src="./docs/screenshots/en/advice.webp" width="24%" alt="Tonight's schedule and advice">
  <img src="./docs/screenshots/en/measures.webp" width="24%" alt="Sleep measures">
</p>
<p align="center">
  <img src="./docs/screenshots/en/nights.webp" width="24%" alt="Every night">
  <img src="./docs/screenshots/en/naps.webp" width="24%" alt="Naps">
  <img src="./docs/screenshots/en/use.webp" width="24%" alt="App usage breakdown">
  <img src="./docs/screenshots/en/apps.webp" width="24%" alt="Time per app">
</p>

There is no band to wear and nothing to start by hand. The app works out when you fell asleep and woke up from screen, unlock and app records.

- Each night is scored on length, bedtime, interruptions and phone use before bed, with the time and cause of every wake-up
- Averages, sleep debt, regularity, weekend jet lag and sleep type
- Shows which apps keep you up, and how a short night affects the next day
- Suggests when to lie down tonight, moving a little earlier each night if you are far off
- Naps are recorded too, and the app asks when it is not sure
- A wrong night can be corrected or left out of the statistics

With the guard module installed, it also checks whether the phone moved or the screen was touched, so falling asleep to a video is recognised. Leaving the phone aside to watch TV can still look like sleep.

The data in the screenshots is made up.

## Install

Get the APK from [Releases](https://github.com/cwuom/Kantodo/releases). It needs an arm64 phone with Android 12 or later. With KernelSU, you can also flash the guard module and reboot.

## Sleep guard

The guard runs in one of two ways. The app picks one by itself, and the rules are the same.

| | KernelSU module | Without root |
| :--- | :--- | :--- |
| Runs as | a system daemon | an accessibility service in the app |
| Gray screen | color correction | see below |
| Screen lock, forced lock | yes | yes, with the accessibility service on |
| When the app is stopped | keeps going | stops |

Without root, the way the screen turns gray depends on what has been granted:

| Method | Needs | Result |
| :--- | :--- | :--- |
| Color correction | one command from a computer | black and white |
| System mode | Android 15+, Do Not Disturb access | black and white, notifications still come through |
| Gray overlay | nothing | faded colors |

The command for color correction:

```sh
adb shell pm grant moe.ouom.kantodo android.permission.WRITE_SECURE_SETTINGS
```

The accessibility service only receives window changes, to tell which app is in front. It has no permission to read the screen.

- When installed from a file on Android 13+, allow restricted settings first, from the menu at the top right of App info
- Some systems turn accessibility services off by themselves. The app posts a notification when that happens; exempting it from battery optimization helps
- Phones with Android Advanced Protection on may not allow this kind of accessibility service
- If the app is force-stopped while the screen is gray, open it once to restore the colors. With color correction, do not uninstall the app while the screen is gray, or you will have to turn color correction off in system settings

## Build

Requires JDK 17+ and Android SDK 37.

```sh
./gradlew :androidApp:assembleRelease
```

The guard module needs the Android NDK. Output goes to `guard/android-ksu/build/`:

```sh
sh guard/android-ksu/pack.sh
```

## Test

```sh
./gradlew :core:test
python3 guard/android-ksu/test/sim-test.py
```

Android uses a different regex engine; `core/android-test.sh <serial>` runs the `core` tests on a device as well.

`guard/android-ksu/emulator.sh <serial>` runs the guard script on an emulator without root, for use with debug builds. Without it the app uses the rootless guard.

## Layout

| Path | Contents |
| :--- | :--- |
| `core` | Tasks, repeat rules, text parsing, statistics and sleep detection in plain Kotlin |
| `androidApp` | Android app |
| `guard/android-ksu` | KernelSU module |
| `guard/macos` | macOS grayscale prototype |

## Notes

- Android 12 or later, arm64. The glass effect needs Android 13
- The mainland China holiday calendar can be switched on or off in settings. When off, workdays are Monday to Friday
- The gray screen cannot be ended early, except for two nights in any seven days
- If the module misbehaves, press volume down more than three times once the boot animation appears to enter KernelSU safe mode, which disables modules
