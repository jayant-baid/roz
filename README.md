# Roz

A personal daily task and focus app for Android. It works offline, has no internet permission, and keeps everything on the phone.

- **Today:** your tasks in your own order, with three marked as main. Hold and slide to reorder, swipe right to complete. The day resets at 4 AM, and yesterday can be fixed for one day.
- **Focus timer:** a 5-4-3-2-1 start, with chosen apps blocked until the timer ends.
- **Quiet times:** chosen apps stay closed each morning and night. The morning can open early when a task is done.
- **Hard moment:** closes the chosen apps for 15 minutes.
- **Affirmations, notes for later, progress, reminders and a home screen widget.**

## Install

Download `Roz.apk` from the latest release and open it on an Android 8 or newer phone. Blocking apps needs Usage access and Display over other apps.

## Build

Needs JDK 17 and the Android SDK.

```
./gradlew assembleRelease
node --test test/*.cjs
```

Releases are signed with one PC's Android key. A build from another PC won't install over them, so save a backup in Settings first.

Icons: [Phosphor](https://phosphoricons.com) (MIT).
