package com.timetally.app

import java.io.InputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class ImportPath(val project: String?, val task: String) {
    fun normalized() = ImportPath(project?.trim()?.lowercase(Locale.ROOT), task.trim().lowercase(Locale.ROOT))
    fun label() = if (project == null) task else "$project / $task"
}

data class TimematorEntry(
    val path: ImportPath,
    val startMillis: Long,
    val endMillis: Long,
    val hourlyRateCents: Long,
    val billingStatus: BillingStatus,
    val notes: String,
)

data class TimematorCsv(val entries: List<TimematorEntry>, val warnings: List<String>)
data class TimematorPreview(
    val newProjects: List<String>,
    val newTasks: List<String>,
    val newSessions: Int,
    val duplicates: Int,
    val warnings: List<String>,
)

fun readTimematorCsvText(input: InputStream): String {
    val text = StringBuilder()
    val buffer = CharArray(8192)
    input.bufferedReader(Charsets.UTF_8).use { reader ->
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            require(text.length + count <= 20_000_000) { "CSV file is too large" }
            text.append(buffer, 0, count)
        }
    }
    return text.toString()
}

fun parseTimematorCsv(text: String): TimematorCsv {
    val clean = text.removePrefix("\uFEFF")
    val headerLine = clean.lineSequence().firstOrNull().orEmpty()
    val delimiter = listOf(';', ',', '\t').maxBy { candidate -> headerLine.count { it == candidate } }
    require(headerLine.count { it == delimiter } >= 2) { "Could not recognize the CSV delimiter" }
    val rows = csvRows(clean, delimiter)
    require(rows.size > 1) { "The CSV file has no time entries" }
    val headers = rows.first().map { it.trim().lowercase(Locale.ROOT) }
    require(headers.distinct().size == headers.size) { "The CSV has duplicate column names" }
    val columns = headers.withIndex().associate { it.value to it.index }
    listOf("unix_begin", "unix_end", "task").forEach { column ->
        require(column in columns) { "Missing required column: $column" }
    }
    val warnings = listOf("folder", "hourly_rate", "billing_status", "notes")
        .filter { it !in columns }.map { column ->
            when (column) {
                "folder" -> "No folder column: tasks will be created outside projects."
                "hourly_rate" -> "No hourly rate column: imported rates will be 0 CZK."
                "billing_status" -> "No billing status column: imported sessions will be Unbilled."
                else -> "No notes column: imported descriptions will be empty."
            }
        }
    val entries = rows.drop(1).mapIndexed { index, row ->
        val line = index + 2
        require(row.size == headers.size) { "CSV row $line has ${row.size} columns, expected ${headers.size}" }
        fun value(name: String) = columns[name]?.let { row[it] }.orEmpty()
        try {
            val task = value("task").trim()
            require(task.isNotEmpty()) { "Task is empty" }
            val project = value("folder").trim().ifEmpty { null }
            val start = Math.multiplyExact(value("unix_begin").trim().toLong(), 1_000L)
            val end = Math.multiplyExact(value("unix_end").trim().toLong(), 1_000L)
            require(start > 0 && end > start) { "End must be after start" }
            val rawRate = value("hourly_rate").trim()
            val rate = if (rawRate.isNotEmpty()) {
                BigDecimal(rawRate.replace(',', '.')).movePointRight(2)
                    .setScale(0, RoundingMode.HALF_UP).longValueExact()
            } else 0L
            require(rate >= 0) { "Hourly rate cannot be negative" }
            val billing = when (value("billing_status").trim().lowercase(Locale.ROOT)) {
                "", "unbilled" -> BillingStatus.Unbilled
                "billed" -> BillingStatus.Billed
                "paid" -> BillingStatus.Paid
                else -> error("Unknown billing status: ${value("billing_status")}")
            }
            TimematorEntry(ImportPath(project, task), start, end, rate, billing, value("notes"))
        } catch (e: Exception) { throw IllegalArgumentException("CSV row $line: ${e.message}", e) }
    }
    val blankRates = columns["hourly_rate"]?.let { column ->
        rows.drop(1).count { it[column].isBlank() }
    } ?: 0
    return TimematorCsv(entries, warnings + if (blankRates > 0) {
        listOf("$blankRates sessions have no hourly rate and will use 0 CZK.")
    } else emptyList())
}

private fun csvRows(text: String, delimiter: Char): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    val row = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var i = 0
    fun addRow() {
        row += field.toString()
        field.clear()
        if (row.any { it.isNotBlank() }) rows += row.toList()
        row.clear()
    }
    while (i < text.length) {
        val ch = text[i]
        when {
            ch == '"' && quoted && i + 1 < text.length && text[i + 1] == '"' -> {
                field.append('"'); i++
            }
            ch == '"' -> quoted = !quoted
            ch == delimiter && !quoted -> { row += field.toString(); field.clear() }
            (ch == '\r' || ch == '\n') && !quoted -> {
                addRow()
                if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
            }
            else -> field.append(ch)
        }
        i++
    }
    require(!quoted) { "CSV contains an unfinished quoted field" }
    if (field.isNotEmpty() || row.isNotEmpty()) addRow()
    return rows
}

private data class EntryKey(val path: ImportPath, val startMillis: Long, val endMillis: Long)
private fun TimematorEntry.key() = EntryKey(path.normalized(), startMillis, endMillis)

internal fun pendingTimematorEntries(snapshot: WorkSnapshot, csv: TimematorCsv): List<TimematorEntry> {
    val projectNameById = snapshot.projects.associate { it.id to it.name }
    val taskById = snapshot.tasks.associateBy { it.id }
    val existingKeys = snapshot.sessions.mapNotNull { session ->
        val task = taskById[session.taskId] ?: return@mapNotNull null
        EntryKey(ImportPath(task.projectId?.let(projectNameById::get), task.name).normalized(),
            session.startMillis, session.endMillis)
    }.toSet()
    return csv.entries.distinctBy { it.key() }.filter { it.key() !in existingKeys }
}

fun previewTimematorImport(snapshot: WorkSnapshot, csv: TimematorCsv): TimematorPreview {
    val projectsByName = snapshot.projects.groupBy { it.name.trim().lowercase(Locale.ROOT) }
    val projectNames = csv.entries.mapNotNull { it.path.project }.distinctBy { it.lowercase(Locale.ROOT) }
    require(projectNames.none { projectsByName[it.lowercase(Locale.ROOT)]?.size ?: 0 > 1 }) {
        "Multiple existing projects have the same name; rename them before importing"
    }
    val projectNameById = snapshot.projects.associate { it.id to it.name }
    val tasksByPath = snapshot.tasks.groupBy { task ->
        ImportPath(task.projectId?.let(projectNameById::get), task.name).normalized()
    }
    val incomingPaths = csv.entries.map { it.path }.distinctBy { it.normalized() }
    require(incomingPaths.none { tasksByPath[it.normalized()]?.size ?: 0 > 1 }) {
        "Multiple existing tasks have the same project and name; rename them before importing"
    }
    val newSessions = pendingTimematorEntries(snapshot, csv).size
    val variableRates = csv.entries.groupBy { it.path.normalized() }
        .filterValues { entries -> entries.map { it.hourlyRateCents }.distinct().size > 1 }
    return TimematorPreview(
        newProjects = projectNames.filter { it.lowercase(Locale.ROOT) !in projectsByName },
        newTasks = incomingPaths.filter { it.normalized() !in tasksByPath }.map(ImportPath::label),
        newSessions = newSessions,
        duplicates = csv.entries.size - newSessions,
        warnings = csv.warnings + if (variableRates.isNotEmpty())
            listOf("Some tasks have different historical rates. Each session keeps its own rate; " +
                "new tasks use the latest rate.") else emptyList(),
    )
}
