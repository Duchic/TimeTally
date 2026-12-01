package com.timetally.app

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.Manifest
import android.content.pm.PackageManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import org.json.JSONObject
import java.io.File

/** Uses a separate temporary database, leaving the user's timetally.db untouched. */
class BackupInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        Thread {
            val result = Bundle()
            if (arguments?.getString("mode") == "liveUpdate") {
                try {
                    probeLiveUpdate(targetContext, result)
                    finish(-1, result)
                } catch (error: Exception) {
                    result.putString("error", error.toString())
                    finish(0, result)
                }
                return@Thread
            }
            val status = try {
                val testContext = targetContext
                verifyOrderingMigration(testContext)
                arguments?.getString("migrationCopy")?.let { name ->
                    val databasePath = testContext.getDatabasePath(name).absolutePath
                    val before = SQLiteDatabase.openDatabase(databasePath, null,
                        SQLiteDatabase.OPEN_READONLY).use { db ->
                        check(db.version == 1)
                        listOf("projects", "tasks", "sessions", "running_timer").map { table ->
                            db.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
                                check(c.moveToFirst()); c.getInt(0)
                            }
                        }
                    }
                    TimeStore(testContext, name).use { store ->
                        val after = store.snapshot()
                        check(before == listOf(after.projects.size, after.tasks.size,
                            after.sessions.size, if (after.running == null) 0 else 1))
                        result.putString("migration", "preserved $before")
                    }
                }
                val testDatabase = "backup-instrumentation.db"
                testContext.deleteDatabase(testDatabase)
                try {
                    TimeStore(testContext, testDatabase).use { store ->
                    store.addProject("Client", -12345)
                    val projectId = store.snapshot().projects.single().id
                    store.addTask("Design", projectId, -54321, 125_000)
                    val taskId = store.snapshot().tasks.single().id
                    store.addSession(taskId, 1_700_000_000_000, 1_700_000_090_000,
                        "Initial work", BillingStatus.Billed)
                    val original = store.snapshot()
                    val parsed = parseTimeBackup(backupToJson(original))
                    check(parsed.projects == original.projects)
                    check(parsed.tasks == original.tasks)
                    check(parsed.sessions == original.sessions)

                    store.addTask("Temporary", null, -1, 0)
                    store.restoreBackup(parsed)
                    check(store.snapshot() == original)

                    val invalid = JSONObject(backupToJson(original))
                    invalid.getJSONArray("sessions").getJSONObject(0).put("taskId", 999_999)
                    check(runCatching { parseTimeBackup(invalid.toString()) }.isFailure)
                    check(store.snapshot() == original)

                    val duplicateProject = parsed.copy(projects = parsed.projects + parsed.projects.first())
                    check(runCatching { store.restoreBackup(duplicateProject) }.isFailure)
                    check(store.snapshot() == original)

                    val csvText = """unix_begin;unix_end;folder;task;hourly_rate;billing_status;notes
1700000200;1700000260;"Client ";"Design ";1500.00;paid;"Review; approved"
1700000300;1700000360;Client;Build;900.00;billed;"Line one
Line two"""".trimIndent()
                    val csv = parseTimematorCsv(csvText)
                    val plan = previewTimematorImport(store.snapshot(), csv)
                    check(plan.newProjects.isEmpty() && plan.newTasks.size == 1 &&
                        plan.newSessions == 2 && plan.duplicates == 0)
                    store.importTimemator(csv)
                    val imported = store.snapshot()
                    check(imported.projects.size == 1 && imported.tasks.size == 2 && imported.sessions.size == 3)
                    check(imported.tasks.first { it.name == "Design" }.hourlyRateCents == 125_000L)
                    check(imported.tasks.first { it.name == "Build" }.hourlyRateCents == 90_000L)
                    check(imported.sessions.first { it.description == "Review; approved" }
                        .hourlyRateCents == 150_000L)
                    check(imported.sessions.any { it.description == "Line one\nLine two" })
                    val withEmptyGroups = imported.copy(
                        projects = imported.projects + Project(999, "Empty project", -1),
                        tasks = imported.tasks + WorkTask(999, null, "Empty task", -1, 0),
                    )
                    check(reportGroups(withEmptyGroups, imported.sessions, null, null)
                        .map { it.second } == listOf("Client"))
                    val designSessions = imported.sessions.filter { it.taskId == taskId }
                    check(reportGroups(withEmptyGroups, designSessions, projectId, null)
                        .map { it.second } == listOf("Design"))
                    check(reportGroups(withEmptyGroups, emptyList(), null, null).isEmpty())
                    val repeated = store.importTimemator(csv)
                    check(repeated.newSessions == 0 && repeated.duplicates == 2)
                    check(store.snapshot() == imported)

                    val noRate = parseTimematorCsv("""unix_begin;unix_end;folder;task;hourly_rate;billing_status;notes
1700000400;1700000460;Client;Unrated;;;
""".trimIndent())
                    check(noRate.entries.single().hourlyRateCents == 0L)
                    check(noRate.entries.single().billingStatus == BillingStatus.Unbilled)
                    check(noRate.warnings.any { "no hourly rate" in it })

                    store.addTask("Standalone", null, -1, 0)
                    val standaloneId = store.snapshot().tasks.first { it.name == "Standalone" }.id
                    store.addSession(standaloneId, 1_700_000_400_000, 1_700_000_460_000,
                        "Temporary", BillingStatus.Unbilled)
                    store.start(standaloneId, System.currentTimeMillis())
                    store.deleteTask(standaloneId)
                    check(store.snapshot() == imported)

                    store.start(taskId, System.currentTimeMillis())
                    store.deleteProject(projectId)
                    val afterProjectDelete = store.snapshot()
                    check(afterProjectDelete.projects.isEmpty() && afterProjectDelete.tasks.isEmpty())
                    check(afterProjectDelete.sessions.isEmpty() && afterProjectDelete.running == null)
                    }
                    if (testContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED) {
                        val notificationManager = testContext.getSystemService(NotificationManager::class.java)
                        val running = WorkSnapshot(
                            tasks = listOf(WorkTask(1, null, "Notification check", -1, 0)),
                            running = RunningTimer(1, System.currentTimeMillis() - 60_000),
                        )
                        val userSnapshot = TimeStore(testContext).use { it.snapshot() }
                        try {
                            TimerNotification.sync(testContext, running)
                            var notification = notificationManager.activeNotifications
                                .firstOrNull { it.id == 1 }?.notification
                            repeat(20) {
                                if (notification == null) {
                                    Thread.sleep(100)
                                    notification = notificationManager.activeNotifications
                                        .firstOrNull { it.id == 1 }?.notification
                                }
                            }
                            check(notification != null)
                            check(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
                            check(notification.`when` == running.running!!.startMillis)
                            check(notification.actions?.singleOrNull()?.title == "Stop")
                        } finally {
                            TimerNotification.sync(testContext, userSnapshot)
                        }
                    }
                    val exportNames = listOfNotNull(arguments?.getString("csv1"), arguments?.getString("csv2"))
                    if (exportNames.isNotEmpty()) {
                        val csvDatabase = "csv-instrumentation.db"
                        testContext.deleteDatabase(csvDatabase)
                        try {
                            TimeStore(testContext, csvDatabase).use { store ->
                                val exports = exportNames.map { name ->
                                    File(testContext.filesDir, name).inputStream().use { input ->
                                        parseTimematorCsv(readTimematorCsvText(input))
                                    }
                                }
                                exports.forEach { csv -> store.importTimemator(csv) }
                                val importedSessions = store.snapshot().sessions.size
                                check(importedSessions == exports.sumOf { it.entries.size })
                                exports.forEach { csv -> check(store.importTimemator(csv).newSessions == 0) }
                                result.putString("realCsv", "${exports.size} files, $importedSessions sessions")
                            }
                        } finally { testContext.deleteDatabase(csvDatabase) }
                    }
                } finally { testContext.deleteDatabase(testDatabase) }
                "Backup, Timemator import and deletion checks passed"
            } catch (e: Throwable) {
                result.putString("error", e.stackTraceToString())
                finish(Activity.RESULT_CANCELED, result)
                return@Thread
            }
            result.putString("result", status)
            finish(Activity.RESULT_OK, result)
        }.start()
    }
}

private fun verifyOrderingMigration(context: Context) {
    val dbName = "ordering-instrumentation.db"
    context.deleteDatabase(dbName)
    try {
        context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE projects (id INTEGER PRIMARY KEY, name TEXT NOT NULL, color INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE tasks (id INTEGER PRIMARY KEY, project_id INTEGER REFERENCES projects(id), name TEXT NOT NULL, color INTEGER NOT NULL, hourly_rate_cents INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE sessions (id INTEGER PRIMARY KEY, task_id INTEGER NOT NULL REFERENCES tasks(id), start_millis INTEGER NOT NULL, end_millis INTEGER NOT NULL, description TEXT NOT NULL, billing_status TEXT NOT NULL, hourly_rate_cents INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE running_timer (slot INTEGER PRIMARY KEY, task_id INTEGER NOT NULL, start_millis INTEGER NOT NULL)")
            db.execSQL("INSERT INTO projects VALUES (1, 'Zulu', -1), (2, 'Alpha', -2)")
            db.execSQL("INSERT INTO tasks VALUES (10, 2, 'Review', -3, 0), (11, 2, 'Design', -4, 0), (12, 1, 'Other', -5, 0)")
            db.execSQL("INSERT INTO sessions VALUES (20, 11, 1700000000000, 1700000060000, 'Kept', 'Billed', 0)")
            db.version = 1
        }
        TimeStore(context, dbName).use { store ->
            val migrated = store.snapshot()
            check(migrated.projects.map { it.name } == listOf("Alpha", "Zulu"))
            check(migrated.tasks.filter { it.projectId == 2L }.map { it.name } == listOf("Design", "Review"))
            check(migrated.sessions.single().description == "Kept")
            store.moveProject(1, -1)
            store.moveTask(10, -1)
            val reordered = store.snapshot()
            check(reordered.projects.map { it.name } == listOf("Zulu", "Alpha"))
            check(reordered.tasks.filter { it.projectId == 2L }.map { it.name } == listOf("Review", "Design"))
            check(reordered.tasks.single { it.projectId == 1L }.name == "Other")
            val backup = parseTimeBackup(backupToJson(reordered))
            store.restoreBackup(backup)
            check(store.snapshot() == reordered)
        }
        TimeStore(context, dbName).use { store ->
            check(store.snapshot().projects.first().name == "Zulu")
            check(store.snapshot().tasks.first { it.projectId == 2L }.name == "Review")
        }
    } finally { context.deleteDatabase(dbName) }
}
