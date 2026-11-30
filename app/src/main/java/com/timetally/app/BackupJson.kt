package com.timetally.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

data class TimeBackup(
    val projects: List<Project>,
    val tasks: List<WorkTask>,
    val sessions: List<WorkSession>,
)

fun readBackupText(input: InputStream): String {
    val text = StringBuilder()
    val buffer = CharArray(8192)
    input.bufferedReader().use { reader ->
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            require(text.length + count <= 20_000_000) { "Backup file is too large" }
            text.append(buffer, 0, count)
        }
    }
    return text.toString()
}

fun backupToJson(snapshot: WorkSnapshot): String {
    require(snapshot.running == null) { "Stop the timer before creating a backup" }
    return JSONObject().apply {
        put("format", "TimeTally")
        put("version", 1)
        put("createdAtMillis", System.currentTimeMillis())
        put("projects", JSONArray().apply { snapshot.projects.forEach { project ->
            put(JSONObject().apply {
                put("id", project.id); put("name", project.name); put("color", project.color)
                put("sortOrder", project.sortOrder)
            })
        } })
        put("tasks", JSONArray().apply { snapshot.tasks.forEach { task ->
            put(JSONObject().apply {
                put("id", task.id); put("projectId", task.projectId ?: JSONObject.NULL)
                put("name", task.name); put("color", task.color)
                put("hourlyRateCents", task.hourlyRateCents)
                put("sortOrder", task.sortOrder)
            })
        } })
        put("sessions", JSONArray().apply { snapshot.sessions.forEach { session ->
            put(JSONObject().apply {
                put("id", session.id); put("taskId", session.taskId)
                put("startMillis", session.startMillis); put("endMillis", session.endMillis)
                put("description", session.description)
                put("billingStatus", session.billingStatus.name)
                put("hourlyRateCents", session.hourlyRateCents)
            })
        } })
    }.toString(2)
}

fun parseTimeBackup(json: String): TimeBackup {
    val root = JSONObject(json)
    require(root.getString("format") == "TimeTally" && root.getInt("version") == 1) {
        "Unsupported TimeTally backup"
    }
    val projectArray = root.getJSONArray("projects")
    val projects = (0 until projectArray.length()).map { i ->
        val value = projectArray.getJSONObject(i)
        Project(value.getLong("id"), value.getString("name"), value.getInt("color"),
            value.optLong("sortOrder", i.toLong()))
    }
    val taskArray = root.getJSONArray("tasks")
    val tasks = (0 until taskArray.length()).map { i ->
        val value = taskArray.getJSONObject(i)
        WorkTask(value.getLong("id"),
            if (value.isNull("projectId")) null else value.getLong("projectId"),
            value.getString("name"), value.getInt("color"), value.getLong("hourlyRateCents"),
            value.optLong("sortOrder", i.toLong()))
    }
    val sessionArray = root.getJSONArray("sessions")
    val sessions = (0 until sessionArray.length()).map { i ->
        val value = sessionArray.getJSONObject(i)
        WorkSession(value.getLong("id"), value.getLong("taskId"),
            value.getLong("startMillis"), value.getLong("endMillis"),
            value.getString("description"), BillingStatus.valueOf(value.getString("billingStatus")),
            value.getLong("hourlyRateCents"))
    }
    require(projects.all { it.id > 0 && it.name.isNotBlank() && it.sortOrder >= 0 } &&
        projects.map { it.id }.distinct().size == projects.size) { "Invalid projects in backup" }
    val projectIds = projects.map { it.id }.toSet()
    require(tasks.all { it.id > 0 && it.name.isNotBlank() && it.hourlyRateCents >= 0 && it.sortOrder >= 0 &&
        (it.projectId == null || it.projectId in projectIds) } &&
        tasks.map { it.id }.distinct().size == tasks.size) { "Invalid tasks in backup" }
    val taskIds = tasks.map { it.id }.toSet()
    require(sessions.all { it.id > 0 && it.taskId in taskIds && it.startMillis > 0 &&
        it.endMillis > it.startMillis && it.hourlyRateCents >= 0 } &&
        sessions.map { it.id }.distinct().size == sessions.size) { "Invalid sessions in backup" }
    return TimeBackup(projects, tasks, sessions)
}
