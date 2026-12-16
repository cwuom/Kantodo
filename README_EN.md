# Kantodo

English | [中文](./README.md)

A to-do app for Android with a sleep guard: at bedtime the screen turns gray and locks itself at intervals, and it goes back to normal when it is time to get up.

## Features

- Add tasks by typing one line, e.g. `water the plants every 3 days at 8pm for 15 min #home`
- Repeat rules that skip, postpone or move up when they hit workdays, days off or holidays
- Tasks with a duration are checked in first and completed when the time is up
- Pop-up reminders that wake the screen and repeat if ignored
- Change today's time only, optionally shifting everything after it
- Focus timer that pauses when you leave the app
- Statistics for missed tasks, sleep and app usage, kept on the device
- Import and export as ics, csv or plain text

The sleep guard needs root and runs as a KernelSU module. Everything else works without it.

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

`guard/android-ksu/emulator.sh <serial>` runs the guard script on an emulator without root, for use with debug builds.

## Layout

| Path | Contents |
| :--- | :--- |
| `core` | Tasks, repeat rules, text parsing, statistics and sleep detection in plain Kotlin |
| `androidApp` | Android app |
| `guard/android-ksu` | KernelSU module |
| `guard/macos` | macOS grayscale prototype |

## Notes

- Android 12 or later, arm64. The glass effect needs Android 13
- Workdays and holidays follow the mainland China calendar
- The gray screen cannot be ended early, except for two nights in any seven days
- If the module misbehaves, press volume down more than three times once the boot animation appears to enter KernelSU safe mode, which disables modules
