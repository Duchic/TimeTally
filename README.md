# TimeTally

Android app starter for tracking time by task and project. The interface is in English and follows the approved Tasks / Timeline / Reports / Settings design.

## Open and run

Open this folder in Android Studio, let Gradle sync, then run the `app` configuration on an Android emulator or device (Android 8.0 / API 26 or newer). Install Android SDK Platform 36 if prompted.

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
