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
- Long-press a task or project in Tasks for Edit, Move up, Move down, and Delete. Order is saved across restarts and backups. Deleting a project also deletes its tasks and their saved sessions; any affected running timer stops.
- Start one timer. Stopping it or starting a different task saves the completed session. The running timer survives app restarts.
- While a timer runs, Android shows a silent ongoing notification with the task name, live elapsed time and a Stop action. Android can promote it to a Live Update, but Samsung may still exclude TimeTally from Now Bar's app list. Settings links to TimeTally's notification settings and explains the Samsung developer option for all apps when needed. On Android 13+, grant notification permission when prompted on the first timer start.
- Review sessions in Timeline and Reports. Edit their task, description, start, end and billing status, or delete them.
- Add a session manually from Timeline or Reports.
- Switch Reports between Day, Week, Month and Year, browse periods, filter groups and drill down from a project to its tasks. Only projects and tasks with sessions in the selected period appear as filters. Totals and chart bars come from saved sessions.
- Export the current report selection as a PDF and open Android's share sheet to send it to a client.
- Export a JSON backup from Settings and restore it after reviewing the project, task and session counts. Restore replaces local data in one database transaction. Stop the timer before either action.
- Import Timemator CSV from Settings with a preview. Missing projects and tasks are created, historical rates and billing statuses are kept per session, and matching task/time ranges are skipped on repeat import. Empty hourly rates are imported as 0 CZK and flagged in the preview. The import adds data in one transaction.
- All data stays on the device in SQLite. A session saves the task's hourly rate at the time it was recorded.

Next: CSV export, task/project archiving, and more detailed report totals.

The HTML design explorations remain in `design/` for reference.
