# Roz

A personal daily task and focus app for Android. It works offline, has no internet permission, and keeps everything on the phone.

- **Today:** your tasks in your own order, with three marked as main. Hold and slide to reorder, swipe right to complete. The day resets at 4 AM, and yesterday can be fixed for one day.
- **Focus timer:** a 5-4-3-2-1 start, with chosen apps blocked until the timer ends.
- **Quiet times:** chosen apps stay closed each morning and night. The morning can open early when a task is done: tasks with minutes need their timer, others open the apps after 10 minutes.
- **Hard moment:** closes the chosen apps for 15 minutes.
- **Widgets:** one for each task. A tap ticks it, adds one or starts its timer with your apps blocked, and Roz stays closed. There is also one for Hard moment and one for today's list.
- **Reminders:** a time for each task, with a button that starts it, plus morning and evening ones.
- **Automatic backup:** weekly, monthly or quarterly, to one file you choose, which can be in Google Drive.
- **Affirmations, notes for later and progress.**

## Install

Download `Roz.apk` from the latest release and open it on an Android 8 or newer phone. Blocking apps needs Usage access and Display over other apps.

## Build

Needs JDK 17 and the Android SDK.

```
./gradlew assembleRelease testDebugUnitTest
node --test test/*.cjs
```

Releases are signed with one PC's Android key. A build from another PC won't install over them, so save a backup in Settings first.

Icons: [Phosphor](https://phosphoricons.com) (MIT).
