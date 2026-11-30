package com.timetally.app

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import org.json.JSONObject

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
                    }
                } finally { testContext.deleteDatabase(testDatabase) }
                "Backup round trip, validation and transaction rollback passed"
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
