package com.timetally.app

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import org.json.JSONObject
import java.io.File

/** Uses a separate temporary database, leaving the user's timetally.db untouched. */
class BackupInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        Thread {
            val result = Bundle()
            val status = try {
                val testContext = targetContext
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
                            val notification = notificationManager.activeNotifications
                                .firstOrNull { it.id == 1 }?.notification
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
