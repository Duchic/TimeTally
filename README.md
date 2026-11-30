# TimeTally

Android app starter for tracking time by task and project. The interface is in English and follows the approved Tasks / Timeline / Reports / Settings design.

## Build

Android Studio is optional. With a configured Android SDK, build the debug APK from PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The app supports Android 8.0 / API 26 or newer. It compiles against SDK 37.0 and targets SDK 36.

On this development machine, `local.properties` points to the SDK used by the earlier ChildTimer project. To use its offline dependency mirror, run:

```powershell
.\gradlew.bat :app:assembleDebug --offline --init-script .local-build/offline.init.gradle
```

## Current scope

- Create and edit projects and tasks with a color and hourly rate. Existing sessions retain their saved hourly rate when a task's rate changes.
- Start one timer. Stopping it or starting a different task saves the completed session. The running timer survives app restarts.
- Review sessions in Timeline and Reports. Edit their task, description, start, end and billing status, or delete them.
- Add a session manually from Timeline or Reports.
- Switch Reports between Day, Week, Month and Year, browse periods, filter groups and drill down from a project to its tasks. Totals and chart bars come from saved sessions.
- Export the current report selection as a PDF and open Android's share sheet to send it to a client.
- All data stays on the device in SQLite. A session saves the task's hourly rate at the time it was recorded.

Next: CSV export, backups, and Android device testing.

The HTML design explorations remain in `design/` for reference.
