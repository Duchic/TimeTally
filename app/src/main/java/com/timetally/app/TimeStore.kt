package com.timetally.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale

data class Project(val id: Long, val name: String, val color: Int, val sortOrder: Long = 0)
data class WorkTask(val id: Long, val projectId: Long?, val name: String, val color: Int,
    val hourlyRateCents: Long, val sortOrder: Long = 0)
enum class BillingStatus { Unbilled, Billed, Paid }
data class WorkSession(
    val id: Long,
    val taskId: Long,
    val startMillis: Long,
    val endMillis: Long,
    val description: String,
    val billingStatus: BillingStatus,
    val hourlyRateCents: Long,
)
data class RunningTimer(val taskId: Long, val startMillis: Long)
data class WorkSnapshot(
    val projects: List<Project> = emptyList(),
    val tasks: List<WorkTask> = emptyList(),
    val sessions: List<WorkSession> = emptyList(),
    val running: RunningTimer? = null,
)

/** All writes are transactions. Only one timer may exist at a time. */
class TimeStore(context: Context, dbName: String = "timetally.db") :
    SQLiteOpenHelper(context, dbName, null, 2) {
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE projects (id INTEGER PRIMARY KEY, name TEXT NOT NULL, color INTEGER NOT NULL, sort_order INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE tasks (id INTEGER PRIMARY KEY, project_id INTEGER REFERENCES projects(id), name TEXT NOT NULL, color INTEGER NOT NULL, hourly_rate_cents INTEGER NOT NULL CHECK(hourly_rate_cents >= 0), sort_order INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE sessions (id INTEGER PRIMARY KEY, task_id INTEGER NOT NULL REFERENCES tasks(id), start_millis INTEGER NOT NULL, end_millis INTEGER NOT NULL CHECK(end_millis > start_millis), description TEXT NOT NULL DEFAULT '', billing_status TEXT NOT NULL CHECK(billing_status IN ('Unbilled','Billed','Paid')), hourly_rate_cents INTEGER NOT NULL CHECK(hourly_rate_cents >= 0))")
        db.execSQL("CREATE INDEX sessions_start ON sessions(start_millis)")
        db.execSQL("CREATE INDEX sessions_task ON sessions(task_id)")
        db.execSQL("CREATE TABLE running_timer (slot INTEGER PRIMARY KEY CHECK(slot = 1), task_id INTEGER NOT NULL REFERENCES tasks(id), start_millis INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion != 1 || newVersion != 2) error("No database migration is defined for $oldVersion → $newVersion")
        db.execSQL("ALTER TABLE projects ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE tasks ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0")
        orderedIds(db, "projects", null, emptyArray(), "name COLLATE NOCASE, id")
            .forEachIndexed { index, id -> setSortOrder(db, "projects", id, index.toLong()) }
        orderedIds(db, "tasks", null, emptyArray(), "name COLLATE NOCASE, id")
            .forEachIndexed { index, id -> setSortOrder(db, "tasks", id, index.toLong()) }
    }

    fun snapshot(): WorkSnapshot {
        val db = readableDatabase
        val projects = mutableListOf<Project>()
        db.rawQuery("SELECT id, name, color, sort_order FROM projects ORDER BY sort_order, name COLLATE NOCASE, id", null).use { c ->
            while (c.moveToNext()) projects += Project(c.getLong(0), c.getString(1), c.getInt(2), c.getLong(3))
        }
        val tasks = mutableListOf<WorkTask>()
        db.rawQuery("SELECT id, project_id, name, color, hourly_rate_cents, sort_order FROM tasks ORDER BY sort_order, name COLLATE NOCASE, id", null).use { c ->
            while (c.moveToNext()) tasks += WorkTask(c.getLong(0), if (c.isNull(1)) null else c.getLong(1), c.getString(2), c.getInt(3), c.getLong(4), c.getLong(5))
        }
        val sessions = mutableListOf<WorkSession>()
        db.rawQuery("SELECT id, task_id, start_millis, end_millis, description, billing_status, hourly_rate_cents FROM sessions ORDER BY start_millis DESC", null).use { c ->
            while (c.moveToNext()) sessions += WorkSession(c.getLong(0), c.getLong(1), c.getLong(2), c.getLong(3), c.getString(4), BillingStatus.valueOf(c.getString(5)), c.getLong(6))
        }
        val running = db.rawQuery("SELECT task_id, start_millis FROM running_timer WHERE slot = 1", null).use { c ->
            if (c.moveToFirst()) RunningTimer(c.getLong(0), c.getLong(1)) else null
        }
        return WorkSnapshot(projects, tasks, sessions, running)
    }

    fun addProject(name: String, color: Int) {
        require(name.isNotBlank())
        val db = writableDatabase
        db.insertOrThrow("projects", null, ContentValues().apply {
            put("name", name.trim()); put("color", color)
            put("sort_order", nextSortOrder(db, "projects"))
        })
    }

    fun addTask(name: String, projectId: Long?, color: Int, hourlyRateCents: Long) {
        require(name.isNotBlank() && hourlyRateCents >= 0)
        val db = writableDatabase
        db.insertOrThrow("tasks", null, ContentValues().apply {
            put("name", name.trim()); put("project_id", projectId); put("color", color)
            put("hourly_rate_cents", hourlyRateCents); put("sort_order", nextSortOrder(db, "tasks"))
        })
    }

    fun updateProject(id: Long, name: String, color: Int) {
        require(name.isNotBlank())
        val changed = writableDatabase.update("projects", ContentValues().apply {
            put("name", name.trim()); put("color", color)
        }, "id = ?", arrayOf(id.toString()))
        check(changed == 1)
    }

    fun updateTask(id: Long, name: String, projectId: Long?, color: Int, hourlyRateCents: Long) {
        require(name.isNotBlank() && hourlyRateCents >= 0)
        val db = writableDatabase
        val oldProjectId = db.rawQuery("SELECT project_id FROM tasks WHERE id = ?", arrayOf(id.toString())).use { c ->
            check(c.moveToFirst()) { "Task no longer exists" }
            if (c.isNull(0)) null else c.getLong(0)
        }
        val changed = db.update("tasks", ContentValues().apply {
            put("name", name.trim()); put("project_id", projectId); put("color", color)
            put("hourly_rate_cents", hourlyRateCents)
            if (oldProjectId != projectId) put("sort_order", nextSortOrder(db, "tasks"))
        }, "id = ?", arrayOf(id.toString()))
        check(changed == 1)
    }

    fun moveProject(id: Long, direction: Int) = transaction { db ->
        move(db, "projects", id, direction, null, emptyArray())
    }

    fun moveTask(id: Long, direction: Int) = transaction { db ->
        val projectId = db.rawQuery("SELECT project_id FROM tasks WHERE id = ?", arrayOf(id.toString())).use { c ->
            check(c.moveToFirst()) { "Task no longer exists" }
            if (c.isNull(0)) null else c.getLong(0)
        }
        val where = if (projectId == null) "project_id IS NULL" else "project_id = ?"
        move(db, "tasks", id, direction, where,
            if (projectId == null) emptyArray() else arrayOf(projectId.toString()))
    }

    fun deleteTask(id: Long) = transaction { db ->
        val args = arrayOf(id.toString())
        db.delete("running_timer", "task_id = ?", args)
        db.delete("sessions", "task_id = ?", args)
        check(db.delete("tasks", "id = ?", args) == 1) { "Task no longer exists" }
    }

    fun deleteProject(id: Long) = transaction { db ->
        val args = arrayOf(id.toString())
        val children = "task_id IN (SELECT id FROM tasks WHERE project_id = ?)"
        db.delete("running_timer", children, args)
        db.delete("sessions", children, args)
        db.delete("tasks", "project_id = ?", args)
        check(db.delete("projects", "id = ?", args) == 1) { "Project no longer exists" }
    }

    fun start(taskId: Long, atMillis: Long) = transaction { db ->
        finishRunning(db, atMillis)
        db.insertOrThrow("running_timer", null, ContentValues().apply {
            put("slot", 1); put("task_id", taskId); put("start_millis", atMillis)
        })
    }

    fun stop(atMillis: Long) = transaction { db -> finishRunning(db, atMillis) }

    private fun finishRunning(db: SQLiteDatabase, atMillis: Long) {
        db.rawQuery("SELECT task_id, start_millis FROM running_timer WHERE slot = 1", null).use { c ->
            if (!c.moveToFirst()) return@use
            val taskId = c.getLong(0)
            val start = c.getLong(1)
            if (atMillis > start) {
                val rate = db.rawQuery("SELECT hourly_rate_cents FROM tasks WHERE id = ?", arrayOf(taskId.toString())).use { rateCursor ->
                    check(rateCursor.moveToFirst()); rateCursor.getLong(0)
                }
                db.insertOrThrow("sessions", null, ContentValues().apply {
                    put("task_id", taskId); put("start_millis", start); put("end_millis", atMillis)
                    put("description", ""); put("billing_status", BillingStatus.Unbilled.name)
                    put("hourly_rate_cents", rate)
                })
            }
        }
        db.delete("running_timer", "slot = 1", null)
    }

    fun updateSession(session: WorkSession) {
        require(session.endMillis > session.startMillis)
        val count = writableDatabase.update("sessions", ContentValues().apply {
            put("task_id", session.taskId); put("start_millis", session.startMillis)
            put("end_millis", session.endMillis); put("description", session.description)
            put("billing_status", session.billingStatus.name)
            put("hourly_rate_cents", session.hourlyRateCents)
        }, "id = ?", arrayOf(session.id.toString()))
        check(count == 1)
    }

    fun addSession(taskId: Long, startMillis: Long, endMillis: Long,
        description: String, billingStatus: BillingStatus) {
        require(endMillis > startMillis)
        transaction { db ->
            val rate = db.rawQuery("SELECT hourly_rate_cents FROM tasks WHERE id = ?",
                arrayOf(taskId.toString())).use { cursor ->
                require(cursor.moveToFirst()) { "Task no longer exists" }
                cursor.getLong(0)
            }
            db.insertOrThrow("sessions", null, ContentValues().apply {
                put("task_id", taskId); put("start_millis", startMillis)
                put("end_millis", endMillis); put("description", description)
                put("billing_status", billingStatus.name); put("hourly_rate_cents", rate)
            })
        }
    }

    fun deleteSession(id: Long) { writableDatabase.delete("sessions", "id = ?", arrayOf(id.toString())) }

    fun importTimemator(csv: TimematorCsv): TimematorPreview {
        val current = snapshot()
        val preview = previewTimematorImport(current, csv)
        val pending = pendingTimematorEntries(current, csv)
        if (pending.isEmpty()) return preview
        val colors = timePalette
        val projectIds = current.projects.associate { it.name.trim().lowercase(Locale.ROOT) to it.id }
            .toMutableMap()
        val projectColors = current.projects.associate { it.id to it.color }.toMutableMap()
        val projectNameById = current.projects.associate { it.id to it.name }
        val taskIds = current.tasks.associate { task ->
            ImportPath(task.projectId?.let(projectNameById::get), task.name).normalized() to task.id
        }.toMutableMap()
        val latestRates = csv.entries.groupBy { it.path.normalized() }.mapValues { (_, entries) ->
            entries.maxBy { it.startMillis }.hourlyRateCents
        }
        transaction { db ->
            pending.forEach { entry ->
                val projectId = entry.path.project?.let { projectName ->
                    val key = projectName.lowercase(Locale.ROOT)
                    projectIds[key] ?: run {
                        val color = colors[projectIds.size % colors.size]
                        val id = db.insertOrThrow("projects", null, ContentValues().apply {
                            put("name", projectName); put("color", color)
                            put("sort_order", nextSortOrder(db, "projects"))
                        })
                        projectIds[key] = id
                        projectColors[id] = color
                        id
                    }
                }
                val path = entry.path.normalized()
                val taskId = taskIds[path] ?: run {
                    val color = projectId?.let(projectColors::get) ?: colors[taskIds.size % colors.size]
                    val id = db.insertOrThrow("tasks", null, ContentValues().apply {
                        put("project_id", projectId); put("name", entry.path.task)
                        put("color", color); put("hourly_rate_cents", latestRates.getValue(path))
                        put("sort_order", nextSortOrder(db, "tasks"))
                    })
                    taskIds[path] = id
                    id
                }
                db.insertOrThrow("sessions", null, ContentValues().apply {
                    put("task_id", taskId); put("start_millis", entry.startMillis)
                    put("end_millis", entry.endMillis); put("description", entry.notes)
                    put("billing_status", entry.billingStatus.name)
                    put("hourly_rate_cents", entry.hourlyRateCents)
                })
            }
        }
        return preview
    }

    fun restoreBackup(backup: TimeBackup) = transaction { db ->
        db.delete("running_timer", null, null)
        db.delete("sessions", null, null)
        db.delete("tasks", null, null)
        db.delete("projects", null, null)
        backup.projects.forEach { project -> db.insertOrThrow("projects", null, ContentValues().apply {
            put("id", project.id); put("name", project.name); put("color", project.color)
            put("sort_order", project.sortOrder)
        }) }
        backup.tasks.forEach { task -> db.insertOrThrow("tasks", null, ContentValues().apply {
            put("id", task.id); put("project_id", task.projectId); put("name", task.name)
            put("color", task.color); put("hourly_rate_cents", task.hourlyRateCents)
            put("sort_order", task.sortOrder)
        }) }
        backup.sessions.forEach { session -> db.insertOrThrow("sessions", null, ContentValues().apply {
            put("id", session.id); put("task_id", session.taskId)
            put("start_millis", session.startMillis); put("end_millis", session.endMillis)
            put("description", session.description); put("billing_status", session.billingStatus.name)
            put("hourly_rate_cents", session.hourlyRateCents)
        }) }
    }

    private fun nextSortOrder(db: SQLiteDatabase, table: String): Long =
        db.rawQuery("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM $table", null).use { c ->
            check(c.moveToFirst()); c.getLong(0)
        }

    private fun orderedIds(db: SQLiteDatabase, table: String, where: String?, args: Array<String>,
        order: String = "sort_order, name COLLATE NOCASE, id"): List<Long> =
        db.query(table, arrayOf("id"), where, args, null, null, order).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }

    private fun setSortOrder(db: SQLiteDatabase, table: String, id: Long, value: Long) {
        db.update(table, ContentValues().apply { put("sort_order", value) },
            "id = ?", arrayOf(id.toString()))
    }

    private fun move(db: SQLiteDatabase, table: String, id: Long, direction: Int,
        where: String?, args: Array<String>) {
        require(direction == -1 || direction == 1)
        val ids = orderedIds(db, table, where, args).toMutableList()
        val from = ids.indexOf(id)
        check(from >= 0) { "Item no longer exists" }
        val to = from + direction
        if (to !in ids.indices) return
        java.util.Collections.swap(ids, from, to)
        ids.forEachIndexed { index, itemId -> setSortOrder(db, table, itemId, index.toLong()) }
    }

    private inline fun transaction(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try { block(db); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
}
