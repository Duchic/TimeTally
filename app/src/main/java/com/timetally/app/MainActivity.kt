package com.timetally.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF141517)
private val Panel = Color(0xFF292A2E)
private val Accent = Color(0xFF5CDDD9)
private val Orange = Color(0xFFFF981C)
private val Purple = Color(0xFFC64BEB)
private val Blue = Color(0xFF369AF6)
private val Green = Color(0xFF77D397)
private val Muted = Color(0xFFADB0B8)

private enum class Tab { Tasks, Timeline, Reports, Settings }
private enum class Period { Day, Week, Month, Year }
private enum class BillingStatus { Unbilled, Billed, Paid }
private data class Task(val id: Int, val name: String, val project: String?, val color: Color)
private data class Session(
    val taskId: Int,
    val date: String,
    val start: String,
    val end: String,
    val minutes: Int,
    val description: String,
    val billing: BillingStatus,
)

private val sampleTasks = listOf(
    Task(1, "Side Project", null, Accent),
    Task(2, "Website Design", null, Blue),
    Task(3, "Learn Coding", null, Purple),
    Task(4, "Email Marketing", null, Green),
    Task(5, "UI Design", "Client Work", Blue),
    Task(6, "Development", "Client Work", Orange),
    Task(7, "Client Meeting", "Client Work", Green),
    Task(8, "Article Draft", "Writing", Purple),
)
private val sampleSessions = listOf(
    Session(5, "MONDAY, NOVEMBER 30", "09:00", "10:30", 90, "Homepage layout and responsive states", BillingStatus.Unbilled),
    Session(7, "MONDAY, NOVEMBER 30", "10:45", "11:30", 45, "Review of the first design round", BillingStatus.Billed),
    Session(8, "MONDAY, NOVEMBER 30", "11:45", "12:45", 60, "Draft introduction and outline", BillingStatus.Paid),
    Session(6, "TUESDAY, NOVEMBER 24", "09:00", "12:00", 180, "Build reusable components", BillingStatus.Billed),
    Session(5, "THURSDAY, MARCH 12", "09:00", "14:00", 300, "First design direction", BillingStatus.Paid),
    Session(6, "FRIDAY, MARCH 13", "09:00", "15:30", 390, "Implement the landing page", BillingStatus.Paid),
    Session(8, "THURSDAY, JANUARY 15", "09:00", "10:00", 60, "Article outline", BillingStatus.Paid),
    Session(5, "WEDNESDAY, APRIL 8", "09:00", "13:00", 240, "Mobile layouts", BillingStatus.Paid),
    Session(2, "THURSDAY, MAY 14", "09:00", "10:30", 90, "Visual exploration", BillingStatus.Paid),
    Session(8, "TUESDAY, JUNE 16", "09:00", "10:00", 60, "Write project case study", BillingStatus.Billed),
    Session(6, "FRIDAY, AUGUST 21", "09:00", "11:30", 150, "Accessibility updates", BillingStatus.Billed),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Background,
                surface = Background,
                surfaceContainer = Panel,
                primary = Accent,
                onPrimary = Background,
            )) { TimeTallyApp() }
        }
    }
}

@Composable
private fun TimeTallyApp() {
    var tab by remember { mutableStateOf(Tab.Tasks) }
    var activeTask by remember { mutableStateOf<Int?>(null) }
    Scaffold(
        containerColor = Background,
        topBar = {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("TIMETALLY", color = Muted, fontSize = 11.sp)
                    Text(tab.name, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                }
                Icon(Icons.Default.Timer, contentDescription = null, tint = Accent)
            }
        },
        bottomBar = {
            Column {
                if (activeTask != null) {
                    val task = sampleTasks.first { it.id == activeTask }
                    Row(
                        Modifier.fillMaxWidth().background(Accent).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { activeTask = null }) {
                            Icon(Icons.Default.Pause, "Stop timer", tint = Background)
                        }
                        Text(task.name, color = Background, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text("TRACKING", color = Background, fontSize = 11.sp)
                    }
                }
                NavigationBar(containerColor = Panel) {
                    Tab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { tab = item },
                            icon = {
                                Icon(
                                    when (item) {
                                        Tab.Tasks -> Icons.Default.PlayArrow
                                        Tab.Timeline -> Icons.Default.CalendarToday
                                        Tab.Reports -> Icons.Default.Assessment
                                        Tab.Settings -> Icons.Default.Settings
                                    }, item.name,
                                )
                            },
                            label = { Text(item.name) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.Tasks -> TasksScreen(activeTask) { activeTask = if (activeTask == it) null else it }
                Tab.Timeline -> TimelineScreen()
                Tab.Reports -> ReportsScreen()
                Tab.Settings -> SettingsScreen()
            }
        }
    }
}

@Composable
private fun TasksScreen(activeTask: Int?, onToggle: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(setOf<String>()) }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item { Text("ALL TASKS", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 10.dp)) }
        items(sampleTasks.filter { it.project == null }) { task -> TaskRow(task, activeTask == task.id, onToggle) }
        item { Spacer(Modifier.height(16.dp)) }
        for (project in listOf("Client Work", "Writing")) {
            item {
                val minutes = sampleSessions.filter { session -> sampleTasks.first { it.id == session.taskId }.project == project }.sumOf { it.minutes }
                Row(
                    Modifier.fillMaxWidth().clickable {
                        expanded = if (project in expanded) expanded - project else expanded + project
                    }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = if (project == "Writing") Purple else Orange)
                    Spacer(Modifier.width(12.dp))
                    Text(project, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text(formatMinutes(minutes), color = Muted, fontSize = 12.sp)
                    Text(if (project in expanded) "  ▾" else "  ›", color = Muted)
                }
            }
            if (project in expanded) {
                items(sampleTasks.filter { it.project == project }) { task ->
                    Box(Modifier.padding(start = 18.dp)) { TaskRow(task, activeTask == task.id, onToggle) }
                }
            }
        }
    }
}

@Composable
private fun TaskRow(task: Task, active: Boolean, onToggle: (Int) -> Unit) {
    val minutes = sampleSessions.filter { it.taskId == task.id }.sumOf { it.minutes }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .background(if (active) Accent else Panel, RoundedCornerShape(10.dp))
            .padding(end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onToggle(task.id) }) {
            Icon(if (active) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (active) "Stop ${task.name}" else "Start ${task.name}",
                tint = if (active) Background else task.color)
        }
        Text(task.name, color = if (active) Background else Color.White, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text(formatMinutes(minutes), color = if (active) Background else Muted, fontSize = 12.sp)
    }
}

@Composable
private fun TimelineScreen() {
    val today = sampleSessions.filter { it.date == "MONDAY, NOVEMBER 30" }
    LazyColumn(contentPadding = PaddingValues(16.dp)) {
        item { Text("Monday, November 30", color = Muted) }
        item { Spacer(Modifier.height(20.dp)) }
        items(today) { session ->
            val task = sampleTasks.first { it.id == session.taskId }
            Row(Modifier.fillMaxWidth().height((session.minutes / 2).coerceAtLeast(64).dp)) {
                Text(session.start, color = Muted, fontSize = 11.sp, modifier = Modifier.width(52.dp))
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(4.dp, 42.dp).background(task.color))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(task.name, color = task.color, fontWeight = FontWeight.SemiBold)
                            Text("${session.start}–${session.end} · ${session.description}",
                                maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportsScreen() {
    var period by remember { mutableStateOf(Period.Year) }
    var project by remember { mutableStateOf<String?>(null) }
    var selectedTask by remember { mutableStateOf<Int?>(null) }
    var included by remember { mutableStateOf(setOf("Client Work", "Writing", "Standalone tasks")) }
    val visible = sampleSessions.filter { session ->
        val task = sampleTasks.first { it.id == session.taskId }
        val group = task.project ?: "Standalone tasks"
        (project == null || task.project == project) &&
            (selectedTask == null || task.id == selectedTask) &&
            (project != null || group in included) &&
            (period != Period.Day || session.date == "MONDAY, NOVEMBER 30") &&
            (period != Period.Week || session.date == "MONDAY, NOVEMBER 30") &&
            (period != Period.Month || session.date == "MONDAY, NOVEMBER 30" || session.date == "TUESDAY, NOVEMBER 24")
    }
    val groups = if (project == null) listOf("Client Work", "Writing", "Standalone tasks")
        else sampleTasks.filter { it.project == project }.map { it.name }

    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Period.entries.forEach { option ->
                    FilterChip(
                        selected = period == option,
                        onClick = { period = option },
                        label = { Text(option.name) },
                    )
                }
            }
        }
        item {
            Text(if (period == Period.Year) "2026" else "November 2026",
                modifier = Modifier.padding(vertical = 14.dp), fontSize = 20.sp)
        }
        if (project != null) {
            item {
                Text("All tasks & projects  ›  $project${selectedTask?.let { "  ›  ${sampleTasks.first { t -> t.id == it }.name}" } ?: ""}",
                    color = Blue, modifier = Modifier.clickable { project = null; selectedTask = null }.padding(vertical = 8.dp))
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Time Tracked", color = Muted, fontSize = 12.sp)
                    Text(formatMinutes(visible.sumOf { it.minutes }), fontSize = 28.sp)
                }
                Column {
                    Text(if (period == Period.Year) "Monthly Avg." else "Daily Avg.", color = Muted, fontSize = 12.sp)
                    Text(formatMinutes(visible.sumOf { it.minutes } / if (period == Period.Year) 12 else 1), fontSize = 28.sp)
                }
            }
        }
        item { ReportChart(period, visible, project) }
        item {
            Text(if (project == null) "BY TASKS AND PROJECTS" else "BY TASKS",
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
        }
        items(groups) { group ->
            val groupSessions = if (project == null) visible.filter { sampleTasks.first { t -> t.id == it.taskId }.project == group ||
                (group == "Standalone tasks" && sampleTasks.first { t -> t.id == it.taskId }.project == null) }
                else visible.filter { sampleTasks.first { t -> t.id == it.taskId }.name == group }
            val color = when (group) { "Client Work" -> Orange; "Writing" -> Purple; "Standalone tasks" -> Blue
                else -> sampleTasks.first { it.name == group }.color }
            Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(8.dp)).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (project == null) {
                    Switch(checked = group in included, onCheckedChange = {
                        included = if (it) included + group else included - group
                    }, modifier = Modifier.size(44.dp, 28.dp))
                } else {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = color)
                }
                Spacer(Modifier.width(8.dp))
                Row(Modifier.weight(1f).clickable {
                    if (project == null && group != "Standalone tasks") project = group
                    else if (project != null) selectedTask = sampleTasks.first { it.name == group }.id
                }, verticalAlignment = Alignment.CenterVertically) {
                    Text(group, modifier = Modifier.weight(1f))
                    Text(formatMinutes(groupSessions.sumOf { it.minutes }), color = color)
                    Text("  ›", color = Muted)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        item { Text("Sessions", fontSize = 22.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)) }
        var lastDate = ""
        visible.sortedByDescending { sessionSortKey(it) }.forEach { session ->
            if (session.date != lastDate) {
                item { Text(session.date, color = Muted, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 16.dp, bottom = 7.dp)) }
                lastDate = session.date
            }
            item { SessionRow(session) }
        }
        if (visible.isEmpty()) item { Text("No sessions in this period.", color = Muted) }
    }
}

@Composable
private fun ReportChart(period: Period, sessions: List<Session>, project: String?) {
    val labels = when (period) {
        Period.Year -> listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
        Period.Month -> listOf("1", "5", "10", "15", "20", "25", "30")
        Period.Week -> listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
        Period.Day -> listOf("00", "04", "08", "12", "16", "20")
    }
    val categories = if (project == null) listOf("Client Work", "Writing", "Standalone tasks")
        else sampleTasks.filter { it.project == project }.map { it.name }
    val bucketMinutes = labels.mapIndexed { index, label ->
        categories.map { category ->
            sessions.filter { session ->
                val task = sampleTasks.first { it.id == session.taskId }
                val belongs = if (project == null) (task.project ?: "Standalone tasks") == category
                    else task.name == category
                val inBucket = when (period) {
                    Period.Year -> session.date.contains(label, ignoreCase = true)
                    Period.Month -> ((session.date.substringAfterLast(" ").toIntOrNull() ?: 0) - 1) / 5 == index
                    Period.Week -> session.date.startsWith(label, ignoreCase = true)
                    Period.Day -> (session.start.substringBefore(":").toIntOrNull() ?: 0) / 4 == index
                }
                belongs && inBucket
            }.sumOf { it.minutes }
        }
    }
    val maximum = bucketMinutes.maxOfOrNull { it.sum() }?.coerceAtLeast(1) ?: 1
    Row(Modifier.fillMaxWidth().height(215.dp).padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        labels.forEachIndexed { index, label ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom) {
                Column(Modifier.fillMaxWidth(0.78f), verticalArrangement = Arrangement.Bottom) {
                    bucketMinutes[index].forEachIndexed { groupIndex, minutes ->
                        if (minutes > 0) {
                            val color = if (project == null) when (categories[groupIndex]) {
                                "Client Work" -> Orange
                                "Writing" -> Purple
                                else -> Blue
                            } else sampleTasks.first { it.name == categories[groupIndex] }.color
                            Box(Modifier.fillMaxWidth()
                                .height((minutes.toFloat() / maximum * 160).coerceAtLeast(3f).dp)
                                .background(color))
                        }
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(label, fontSize = 9.sp, color = Muted, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SessionRow(session: Session) {
    val task = sampleTasks.first { it.id == session.taskId }
    val statusColor = when (session.billing) {
        BillingStatus.Unbilled -> Muted
        BillingStatus.Billed -> Orange
        BillingStatus.Paid -> Green
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).background(Panel, RoundedCornerShape(14.dp))
        .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text(session.start, color = Muted, fontSize = 11.sp)
            Text(session.end, color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(3.dp, 45.dp).background(task.color))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(task.name, color = task.color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(session.description, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
        }
        Icon(Icons.Default.CheckCircle, contentDescription = session.billing.name,
            tint = statusColor, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(formatMinutes(session.minutes), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SettingsScreen() {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("Language", color = Muted)
        Text("English", fontSize = 18.sp)
        HorizontalDivider(Modifier.padding(vertical = 18.dp))
        Text("Currency", color = Muted)
        Text("CZK", fontSize = 18.sp)
        HorizontalDivider(Modifier.padding(vertical = 18.dp))
        Text("Default billing status", color = Muted)
        Text("Unbilled", fontSize = 18.sp)
    }
}

private fun formatMinutes(minutes: Int): String = "%d:%02d".format(minutes / 60, minutes % 60)

private fun sessionSortKey(session: Session): Int {
    val months = listOf("JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE",
        "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER")
    val month = months.indexOfFirst { session.date.contains(it) }
    val day = session.date.substringAfterLast(" ").toIntOrNull() ?: 0
    return (month + 1) * 100_000 + day * 1_000 + session.start.substringBefore(":").toInt() * 60 +
        session.start.substringAfter(":").toInt()
}
