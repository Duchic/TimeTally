package com.timetally.app

import android.os.Bundle
import android.os.Build
import android.Manifest
import android.content.BroadcastReceiver
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ClipData
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private val bg = Color(0xFF141517)
private val panel = Color(0xFF292A2E)
private val accent = Color(0xFF5CDDD9)
private val orange = Color(0xFFFF981C)
private val purple = Color(0xFFC64BEB)
private val blue = Color(0xFF369AF6)
private val green = Color(0xFF77D397)
private val muted = Color(0xFFADB0B8)
private val palette = timePalette.map(::Color)
private enum class Tab { Tasks, Timeline, Reports, Settings }
private enum class Period { Day, Week, Month, Year }
private sealed interface DeleteTarget {
    data class Task(val task: WorkTask) : DeleteTarget
    data class Project(val project: com.timetally.app.Project) : DeleteTarget
}
private val editFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dayFormat = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)

class MainActivity : ComponentActivity() {
    private var refreshVersion by mutableIntStateOf(0)
    fun refreshTimer() { refreshVersion++ }
    private val timerChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { refreshVersion++ }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(timerChanged, IntentFilter(ACTION_TIMER_CHANGED), RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(timerChanged, IntentFilter(ACTION_TIMER_CHANGED))
        }
        setContent { MaterialTheme(colorScheme = darkColorScheme(
            background = bg, surface = bg, surfaceContainer = panel, primary = accent, onPrimary = bg,
        )) { TimeTallyApp(refreshVersion) } }
    }

    override fun onResume() {
        super.onResume()
        refreshVersion++
    }

    override fun onDestroy() {
        unregisterReceiver(timerChanged)
        super.onDestroy()
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun TimeTallyApp(refreshVersion: Int) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { TimeStore(context.applicationContext) }
    DisposableEffect(store) { onDispose { store.close() } }
    val scope = rememberCoroutineScope()
    val mutex = remember { Mutex() }
    var data by remember { mutableStateOf(WorkSnapshot()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(Tab.Tasks) }
    var add by remember { mutableStateOf<String?>(null) }
    var taskToEdit by remember { mutableStateOf<WorkTask?>(null) }
    var projectToEdit by remember { mutableStateOf<Project?>(null) }
    var deleteTarget by remember { mutableStateOf<DeleteTarget?>(null) }
    var menuTarget by remember { mutableStateOf<DeleteTarget?>(null) }
    var edit by remember { mutableStateOf<WorkSession?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) (context as? MainActivity)?.refreshTimer()
    }
    val now by produceState(System.currentTimeMillis()) {
        while (true) { value = System.currentTimeMillis(); delay(1_000) }
    }
    LaunchedEffect(store, refreshVersion) {
        try {
            data = withContext(Dispatchers.IO) { store.snapshot() }
            TimerNotification.sync(context, data)
        }
        catch (e: Exception) { error = e.message ?: "Could not open data" }
        finally { loading = false }
    }
    fun change(action: () -> Unit) {
        scope.launch {
            try {
                mutex.withLock { data = withContext(Dispatchers.IO) { action(); store.snapshot() } }
                TimerNotification.sync(context, data)
                error = null
            } catch (e: Exception) { error = e.message ?: "Could not save" }
        }
    }
    Scaffold(containerColor = bg, topBar = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("TIMETALLY", color = muted, fontSize = 11.sp)
                Text(tab.name, fontSize = 29.sp, fontWeight = FontWeight.Bold)
            }
            if (tab != Tab.Settings) IconButton(onClick = {
                if (tab == Tab.Tasks) add = "Task"
                else {
                    val task = data.tasks.firstOrNull()
                    if (task == null) error = "Create a task first"
                    else edit = WorkSession(-1, task.id, System.currentTimeMillis() - 3_600_000,
                        System.currentTimeMillis(), "", BillingStatus.Unbilled, task.hourlyRateCents)
                }
            }) { Text("+", color = blue, fontSize = 25.sp) }
        }
    }, bottomBar = {
        Column {
            data.running?.let { running ->
                Row(Modifier.fillMaxWidth().background(accent).padding(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { change { store.stop(System.currentTimeMillis()) } }) {
                        Text("Ⅱ", color = bg, fontSize = 20.sp)
                    }
                    Text(data.tasks.firstOrNull { it.id == running.taskId }?.name ?: "Task", color = bg)
                    Spacer(Modifier.weight(1f))
                    Text(timerDuration((now - running.startMillis).coerceAtLeast(0)), color = bg,
                        modifier = Modifier.padding(end = 12.dp))
                }
            }
            NavigationBar(containerColor = panel) {
                Tab.entries.forEach { item -> NavigationBarItem(tab == item, { tab = item },
                    icon = { Text(when (item) {
                        Tab.Tasks -> "▶"; Tab.Timeline -> "▤"
                        Tab.Reports -> "▥"; Tab.Settings -> "⚙"
                    }, fontSize = 18.sp) }, label = { Text(item.name) }) }
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (loading) Text("Loading…", Modifier.padding(20.dp))
            else when (tab) {
                Tab.Tasks -> TasksScreen(data, now, onToggle = { id ->
                    val starting = data.running?.taskId != id
                    change {
                        if (starting) store.start(id, System.currentTimeMillis())
                        else store.stop(System.currentTimeMillis())
                    }
                    if (starting && Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }, onAddProject = { add = "Project" },
                    onMenuTask = { menuTarget = DeleteTarget.Task(it) },
                    onMenuProject = { menuTarget = DeleteTarget.Project(it) })
                Tab.Timeline -> TimelineScreen(data) { edit = it }
                Tab.Reports -> ReportsScreen(data) { edit = it }
                Tab.Settings -> SettingsScreen(data,
                    onRestore = { backup -> mutex.withLock {
                        data = withContext(Dispatchers.IO) { store.restoreBackup(backup); store.snapshot() }
                    } },
                    onImport = { csv -> mutex.withLock {
                        withContext(Dispatchers.IO) {
                            val result = store.importTimemator(csv)
                            data = store.snapshot()
                            result
                        }
                    } })
            }
        }
    }
    error?.let { message -> AlertDialog(onDismissRequest = { error = null },
        title = { Text("Error") }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } }) }
    add?.let { mode -> AddDialog(mode, data.projects, { add = null }) { name, project, rate, color ->
        change { if (mode == "Project") store.addProject(name, color)
            else store.addTask(name, project, color, rate) }
        add = null
    } }
    taskToEdit?.let { task -> AddDialog("Task", data.projects, { taskToEdit = null },
        existingTask = task) { name, project, rate, color ->
        change { store.updateTask(task.id, name, project, color, rate) }
        taskToEdit = null
    } }
    projectToEdit?.let { project -> AddDialog("Project", data.projects, { projectToEdit = null },
        existingProject = project) { name, _, _, color ->
        change { store.updateProject(project.id, name, color) }
        projectToEdit = null
    } }
    menuTarget?.let { target ->
        val name = when (target) {
            is DeleteTarget.Task -> target.task.name
            is DeleteTarget.Project -> target.project.name
        }
        val siblings = when (target) {
            is DeleteTarget.Task -> data.tasks.filter { it.projectId == target.task.projectId }.map { it.id }
            is DeleteTarget.Project -> data.projects.map { it.id }
        }
        val id = when (target) {
            is DeleteTarget.Task -> target.task.id
            is DeleteTarget.Project -> target.project.id
        }
        val position = siblings.indexOf(id)
        ModalBottomSheet(onDismissRequest = { menuTarget = null }, containerColor = panel) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding()) {
                Text(name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 12.dp))
                ItemMenuAction("Edit") {
                    menuTarget = null
                    when (target) {
                        is DeleteTarget.Task -> taskToEdit = target.task
                        is DeleteTarget.Project -> projectToEdit = target.project
                    }
                }
                ItemMenuAction("Move up", enabled = position > 0) {
                    change {
                        when (target) {
                            is DeleteTarget.Task -> store.moveTask(id, -1)
                            is DeleteTarget.Project -> store.moveProject(id, -1)
                        }
                    }
                }
                ItemMenuAction("Move down", enabled = position >= 0 && position < siblings.lastIndex) {
                    change {
                        when (target) {
                            is DeleteTarget.Task -> store.moveTask(id, 1)
                            is DeleteTarget.Project -> store.moveProject(id, 1)
                        }
                    }
                }
                ItemMenuAction("Delete", color = orange) {
                    menuTarget = null
                    deleteTarget = target
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    deleteTarget?.let { target ->
        val taskIds = when (target) {
            is DeleteTarget.Task -> setOf(target.task.id)
            is DeleteTarget.Project -> data.tasks.filter { it.projectId == target.project.id }.map { it.id }.toSet()
        }
        val sessions = data.sessions.count { it.taskId in taskIds }
        val running = data.running?.taskId in taskIds
        val name = when (target) {
            is DeleteTarget.Task -> target.task.name
            is DeleteTarget.Project -> target.project.name
        }
        val details = when (target) {
            is DeleteTarget.Task -> "This will permanently delete $sessions saved session(s)."
            is DeleteTarget.Project -> "This will permanently delete ${taskIds.size} task(s) and $sessions saved session(s)."
        }
        AlertDialog(onDismissRequest = { deleteTarget = null },
            title = { Text("Delete $name?") },
            text = { Text(details + if (running) " The running timer will stop and its current time will be discarded." else "") },
            confirmButton = { TextButton(onClick = {
                change {
                    when (target) {
                        is DeleteTarget.Task -> store.deleteTask(target.task.id)
                        is DeleteTarget.Project -> store.deleteProject(target.project.id)
                    }
                }
                deleteTarget = null
            }) { Text("Delete", color = orange) } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } })
    }
    edit?.let { session -> EditDialog(session, data.tasks, { edit = null },
        { changed -> change {
            if (changed.id < 0) store.addSession(changed.taskId, changed.startMillis,
                changed.endMillis, changed.description, changed.billingStatus)
            else store.updateSession(changed)
        }; edit = null },
        { change { store.deleteSession(session.id) }; edit = null }) }
}

@Composable
private fun TasksScreen(data: WorkSnapshot, now: Long, onToggle: (Long) -> Unit, onAddProject: () -> Unit,
    onMenuTask: (WorkTask) -> Unit, onMenuProject: (Project) -> Unit) {
    var expanded by remember { mutableStateOf(setOf<Long>()) }
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("ALL TASKS", color = muted, fontSize = 11.sp)
            Spacer(Modifier.weight(1f)); TextButton(onClick = onAddProject) { Text("+ Project") }
        } }
        items(data.tasks.filter { it.projectId == null }, key = { "task-${it.id}" }) { task ->
            TaskRow(task, data, now, onToggle, onMenuTask)
        }
        items(data.projects, key = { "project-${it.id}" }) { project ->
            val children = data.tasks.filter { it.projectId == project.id }
            Column {
                    Row(Modifier.fillMaxWidth().combinedClickable(onClick = {
                        expanded = if (project.id in expanded) expanded - project.id else expanded + project.id
                    }, onLongClick = { onMenuProject(project) }).padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            FolderGlyph(Color(project.color))
                        }
                        Spacer(Modifier.width(8.dp)); Text(project.name)
                        Spacer(Modifier.weight(1f))
                        Text(timerDuration(children.sumOf { tracked(it.id, data, now) }), color = muted)
                        Text(if (project.id in expanded) "  ▾" else "  ›", color = muted)
                    }
                if (project.id in expanded) {
                    children.forEach { task ->
                        key(task.id) {
                            Box(Modifier.padding(start = 18.dp)) {
                                TaskRow(task, data, now, onToggle, onMenuTask)
                            }
                        }
                    }
                }
            }
        }
        if (data.tasks.isEmpty() && data.projects.isEmpty()) item {
            Text("Add a task or project to begin tracking.", color = muted, modifier = Modifier.padding(top = 28.dp))
        }
    }
}

@Composable
private fun ItemMenuAction(label: String, enabled: Boolean = true, color: Color = Color.White,
    onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)
        .padding(vertical = 16.dp)) {
        Text(label, color = if (enabled) color else muted, fontSize = 17.sp)
    }
}

@Composable
private fun TaskRow(task: WorkTask, data: WorkSnapshot, now: Long, onToggle: (Long) -> Unit,
    onMenu: (WorkTask) -> Unit) {
    val active = data.running?.taskId == task.id
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)
        .background(if (active) accent else panel, RoundedCornerShape(10.dp))
        .combinedClickable(onClick = { onToggle(task.id) }, onLongClick = { onMenu(task) })
        .padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            TimerGlyph(active, if (active) bg else Color(task.color))
        }
        Text(task.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (active) bg else Color.White)
        Text(timerDuration(tracked(task.id, data, now)), color = if (active) bg else muted, fontSize = 12.sp)
    }
}

@Composable
private fun FolderGlyph(color: Color) {
    Canvas(Modifier.size(width = 34.dp, height = 30.dp)) {
        val radius = 3.dp.toPx()
        drawRoundRect(color, topLeft = Offset(0f, size.height * 0.1f),
            size = Size(size.width * 0.48f, size.height * 0.42f),
            cornerRadius = CornerRadius(radius))
        drawRoundRect(color, topLeft = Offset(0f, size.height * 0.31f),
            size = Size(size.width, size.height * 0.62f),
            cornerRadius = CornerRadius(radius))
    }
}

@Composable
private fun TimerGlyph(active: Boolean, color: Color) {
    Canvas(Modifier.size(30.dp)) {
        if (active) {
            val barWidth = size.width * 0.22f
            val barHeight = size.height * 0.8f
            val top = size.height * 0.1f
            val radius = 2.dp.toPx()
            drawRoundRect(color, topLeft = Offset(size.width * 0.2f, top),
                size = Size(barWidth, barHeight), cornerRadius = CornerRadius(radius))
            drawRoundRect(color, topLeft = Offset(size.width * 0.58f, top),
                size = Size(barWidth, barHeight), cornerRadius = CornerRadius(radius))
        } else {
            val triangle = Path().apply {
                moveTo(size.width * 0.15f, size.height * 0.06f)
                lineTo(size.width * 0.92f, size.height * 0.5f)
                lineTo(size.width * 0.15f, size.height * 0.94f)
                close()
            }
            drawPath(triangle, color)
        }
    }
}

@Composable
private fun TimelineScreen(data: WorkSnapshot, onEdit: (WorkSession) -> Unit) {
    var date by remember { mutableStateOf(LocalDate.now()) }
    val sessions = data.sessions.filter { localDate(it.startMillis) == date }.sortedBy { it.startMillis }
    LazyColumn(contentPadding = PaddingValues(16.dp)) {
        item { PeriodPicker(date.format(dayFormat), { date = date.minusDays(1) }, { date = date.plusDays(1) }) }
        items(sessions, key = { it.id }) { session ->
            val task = data.tasks.firstOrNull { it.id == session.taskId } ?: return@items
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Text(time(session.startMillis), color = muted, fontSize = 11.sp, modifier = Modifier.width(52.dp))
                Row(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(10.dp))
                    .clickable { onEdit(session) }.padding(12.dp)) {
                    Box(Modifier.size(4.dp, 46.dp).background(Color(task.color)))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(task.name, color = Color(task.color), fontWeight = FontWeight.SemiBold)
                        Text("${time(session.startMillis)}–${time(session.endMillis)} · ${session.description.ifBlank { "No description" }}",
                            maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                    }
                }
            }
        }
        if (sessions.isEmpty()) item { Text("No sessions on this day.", color = muted) }
    }
}

@Composable
private fun ReportsScreen(data: WorkSnapshot, onEdit: (WorkSession) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingReport by remember { mutableStateOf<ReportDocument?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }
    val createPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val report = pendingReport
        pendingReport = null
        if (uri != null && report != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val stream = requireNotNull(context.contentResolver.openOutputStream(uri))
                    stream.use { writeReportPdf(report, it) }
                }
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(context.contentResolver, "TimeTally report", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Send report"))
            } catch (e: Exception) { exportError = e.message ?: "Could not export PDF" }
        }
    }
    var period by remember { mutableStateOf(Period.Year) }
    var anchor by remember { mutableStateOf(LocalDate.now()) }
    var projectId by remember { mutableStateOf<Long?>(null) }
    var taskId by remember { mutableStateOf<Long?>(null) }
    var excluded by remember { mutableStateOf(setOf<String>()) }
    val listState = rememberLazyListState()
    fun goBack() {
        if (taskId != null) taskId = null else projectId = null
        excluded = emptySet()
    }
    BackHandler(enabled = taskId != null || projectId != null) { goBack() }
    LaunchedEffect(projectId, taskId) { listState.scrollToItem(0) }
    val start = periodStart(anchor, period)
    val end = periodEnd(start, period)
    val from = start.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val until = end.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val tasksById = data.tasks.associateBy { it.id }
    val periodSessions = data.sessions.filter { session ->
        session.taskId in tasksById && session.startMillis < until && session.endMillis > from
    }
    val activeTaskIds = periodSessions.map { it.taskId }.toSet()
    val activeProjectIds = activeTaskIds.mapNotNull { tasksById[it]?.projectId }.toSet()
    LaunchedEffect(start, end) { excluded = emptySet() }
    LaunchedEffect(projectId, taskId, activeTaskIds, activeProjectIds, data.tasks) {
        if (projectId != null && projectId !in activeProjectIds) {
            projectId = null; taskId = null; excluded = emptySet()
        } else if (taskId != null && (taskId !in activeTaskIds ||
                (projectId != null && tasksById[taskId]?.projectId != projectId))) {
            taskId = null; excluded = emptySet()
        }
    }
    val base = periodSessions.filter { session ->
        val task = tasksById.getValue(session.taskId)
        (projectId == null || task.projectId == projectId) && (taskId == null || task.id == taskId)
    }
    fun key(task: WorkTask): String = if (projectId != null) "task-${task.id}"
        else task.projectId?.let { "project-$it" } ?: "task-${task.id}"
    val groups = reportGroups(data, base, projectId, taskId)
    val visible = base.filter { key(tasksById.getValue(it.taskId)) !in excluded }
        .sortedByDescending { it.startMillis }
    val total = visible.sumOf { overlap(it, from, until) }
    val title = when (period) {
        Period.Day -> start.toString()
        Period.Week -> "$start – ${end.minusDays(1)}"
        Period.Month -> start.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
        Period.Year -> start.year.toString()
    }
    LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        if (projectId != null || taskId != null) item {
            TextButton(onClick = ::goBack) {
                Text("‹  Back to ${if (taskId != null && projectId != null)
                    data.projects.firstOrNull { it.id == projectId }?.name ?: "project"
                    else "all tasks & projects"}")
            }
        }
        item { Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Period.entries.forEach { option -> FilterChip(period == option, onClick = {
                period = option; excluded = emptySet()
            }, label = { Text(option.name) }) }
        } }
        item { PeriodPicker(title, { anchor = shift(anchor, period, -1) }, { anchor = shift(anchor, period, 1) }) }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(enabled = visible.isNotEmpty(), onClick = {
                pendingReport = ReportDocument(title, from, until, visible, data.tasks)
                createPdf.launch("TimeTally-${start}-${period.name.lowercase(Locale.ENGLISH)}.pdf")
            }) { Text("Export PDF") }
        } }
        item { Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Metric("Time Tracked", duration(total))
            Metric(if (period == Period.Year) "Monthly Avg." else "Sessions",
                if (period == Period.Year) duration(total / 12) else visible.size.toString())
        } }
        item { ReportChart(visible, data, groups, start, end, period, projectId) }
        if (groups.isNotEmpty()) {
            item { Text(if (projectId == null) "BY TASKS AND PROJECTS" else "BY TASKS",
                color = muted, fontSize = 12.sp, modifier = Modifier.padding(top = 20.dp, bottom = 10.dp)) }
        }
        items(groups, key = { it.first }) { (groupKey, name) ->
            val color = groupColor(groupKey, data)
            val amount = base.filter { key(tasksById.getValue(it.taskId)) == groupKey }
                .sumOf { overlap(it, from, until) }
            Row(Modifier.fillMaxWidth().padding(bottom = 5.dp).background(panel, RoundedCornerShape(10.dp))
                .padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { excluded = if (groupKey in excluded) excluded - groupKey else excluded + groupKey }) {
                    Text(if (groupKey in excluded) "○" else "✓",
                        color = if (groupKey in excluded) muted else color, fontSize = 20.sp)
                }
                Row(Modifier.weight(1f).clickable {
                    if (groupKey.startsWith("project-")) {
                        projectId = groupKey.removePrefix("project-").toLong(); taskId = null
                    }
                    else taskId = groupKey.removePrefix("task-").toLong()
                    excluded = emptySet()
                }, verticalAlignment = Alignment.CenterVertically) {
                    Text(name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(duration(amount), color = color); Text("  ›", color = muted)
                }
            }
        }
        item { Text("Sessions", fontSize = 23.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)) }
        var lastDay: LocalDate? = null
        visible.forEach { session ->
            val day = localDate(session.startMillis)
            if (day != lastDay) {
                item { Text(day.format(dayFormat).uppercase(Locale.ENGLISH), color = muted, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 16.dp, bottom = 7.dp)) }
                lastDay = day
            }
            item(key = "session-${session.id}") {
                data.tasks.firstOrNull { it.id == session.taskId }?.let { SessionRow(session, it, onEdit) }
            }
        }
        if (visible.isEmpty()) item { Text("No sessions in this period.", color = muted) }
    }
    exportError?.let { message -> AlertDialog(onDismissRequest = { exportError = null },
        title = { Text("Export failed") }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { exportError = null }) { Text("OK") } }) }
}

@Composable
private fun ReportChart(sessions: List<WorkSession>, data: WorkSnapshot,
    groups: List<Pair<String, String>>, start: LocalDate, end: LocalDate, period: Period, projectId: Long?) {
    val buckets = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
    var cursor = start.atStartOfDay()
    while (cursor < end.atStartOfDay()) {
        val next = when (period) {
            Period.Day -> cursor.plusHours(1)
            Period.Week, Period.Month -> cursor.plusDays(1)
            Period.Year -> cursor.plusMonths(1)
        }
        buckets += cursor to next; cursor = next
    }
    val zone = ZoneId.systemDefault()
    val values = buckets.map { (begin, finish) -> groups.map { (groupKey, _) ->
        sessions.filter { session ->
            val task = data.tasks.firstOrNull { it.id == session.taskId }
            task != null && groupKey == (if (projectId != null) "task-${task.id}"
                else task.projectId?.let { "project-$it" } ?: "task-${task.id}")
        }.sumOf { overlap(it, begin.atZone(zone).toInstant().toEpochMilli(),
            finish.atZone(zone).toInstant().toEpochMilli()) }
    } }
    val max = values.maxOfOrNull { it.sum() }?.coerceAtLeast(1) ?: 1
    Row(Modifier.fillMaxWidth().height(190.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom) {
        buckets.forEachIndexed { index, (begin, _) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom) {
                Column(Modifier.fillMaxWidth(0.8f)) {
                    values[index].forEachIndexed { groupIndex, ms -> if (ms > 0) Box(
                        Modifier.fillMaxWidth().height((ms.toFloat() / max * 150).coerceAtLeast(2f).dp)
                            .background(groupColor(groups[groupIndex].first, data))) }
                }
                Spacer(Modifier.height(5.dp))
                Text(when (period) {
                    Period.Day -> if (index % 6 == 0) "%02d".format(index) else ""
                    Period.Week -> begin.dayOfWeek.name.take(2)
                    Period.Month -> if (index % 5 == 0) begin.dayOfMonth.toString() else ""
                    Period.Year -> begin.month.name.take(1)
                }, color = muted, fontSize = 9.sp)
            }
        }
    }
}

internal fun reportGroups(data: WorkSnapshot, sessions: List<WorkSession>,
    projectId: Long?, taskId: Long?): List<Pair<String, String>> {
    val activeTaskIds = sessions.map { it.taskId }.toSet()
    val activeTasks = data.tasks.filter { it.id in activeTaskIds }
    return when {
        taskId != null -> activeTasks.filter { it.id == taskId }.map { "task-${it.id}" to it.name }
        projectId != null -> activeTasks.filter { it.projectId == projectId }.map { "task-${it.id}" to it.name }
        else -> {
            val activeProjectIds = activeTasks.mapNotNull { it.projectId }.toSet()
            data.projects.filter { it.id in activeProjectIds }.map { "project-${it.id}" to it.name } +
                activeTasks.filter { it.projectId == null }.map { "task-${it.id}" to it.name }
        }
    }
}

@Composable
private fun SessionRow(session: WorkSession, task: WorkTask, onEdit: (WorkSession) -> Unit) {
    val statusColor = when (session.billingStatus) {
        BillingStatus.Unbilled -> muted; BillingStatus.Billed -> orange; BillingStatus.Paid -> green
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).background(panel, RoundedCornerShape(14.dp))
        .clickable { onEdit(session) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column { Text(time(session.startMillis), color = muted, fontSize = 11.sp)
            Text(time(session.endMillis), color = muted, fontSize = 11.sp) }
        Spacer(Modifier.width(9.dp)); Box(Modifier.size(3.dp, 45.dp).background(Color(task.color)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(task.name, color = Color(task.color), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(session.description.ifBlank { "No description" }, maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
        }
        Text("●", color = statusColor, fontSize = 18.sp)
        Spacer(Modifier.width(7.dp)); Text(duration(session.endMillis - session.startMillis))
    }
}

@Composable
private fun AddDialog(mode: String, projects: List<Project>, dismiss: () -> Unit,
    existingTask: WorkTask? = null, existingProject: Project? = null,
    save: (String, Long?, Long, Int) -> Unit) {
    var name by remember(mode, existingTask?.id, existingProject?.id) {
        mutableStateOf(existingTask?.name ?: existingProject?.name ?: "") }
    var rate by remember(mode, existingTask?.id) { mutableStateOf((existingTask?.hourlyRateCents?.div(100) ?: 0).toString()) }
    var projectId by remember(mode, existingTask?.id) { mutableStateOf(existingTask?.projectId) }
    var color by remember(mode, existingTask?.id, existingProject?.id) {
        mutableStateOf(existingTask?.let { Color(it.color) } ?: existingProject?.let { Color(it.color) } ?: palette[7]) }
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(if (existingTask != null || existingProject != null) "Edit $mode" else "New $mode") }, text = { Column(
        Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
        if (mode == "Task") {
            Text("Project", color = muted, modifier = Modifier.padding(top = 12.dp))
            FilterChip(projectId == null, onClick = { projectId = null }, label = { Text("None") })
            projects.forEach { project -> FilterChip(projectId == project.id,
                onClick = { projectId = project.id }, label = { Text(project.name) }) }
            OutlinedTextField(rate, { rate = it.filter(Char::isDigit) },
                label = { Text("Hourly rate (CZK)") }, singleLine = true)
        }
        Text("Color", color = muted, modifier = Modifier.padding(top = 12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            palette.chunked(6).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { choice -> Box(Modifier.size(32.dp)
                        .background(choice, CircleShape)
                        .border(2.dp, if (color == choice) Color.White else Color.Transparent, CircleShape)
                        .clickable { color = choice }, contentAlignment = Alignment.Center) {
                        if (color == choice) Text("✓", color = bg, fontWeight = FontWeight.Bold)
                    } }
                }
            }
        }
    } }, confirmButton = { TextButton(enabled = name.isNotBlank() &&
        (mode != "Task" || (rate.toLongOrNull()?.let { it <= Long.MAX_VALUE / 100 } == true)),
        onClick = { save(name, projectId, (rate.toLongOrNull() ?: 0) * 100, color.toArgb()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}

@Composable
private fun EditDialog(session: WorkSession, tasks: List<WorkTask>, dismiss: () -> Unit,
    save: (WorkSession) -> Unit, delete: () -> Unit) {
    var taskId by remember(session.id) { mutableStateOf(session.taskId) }
    var note by remember(session.id) { mutableStateOf(session.description) }
    var start by remember(session.id) { mutableStateOf(dateTime(session.startMillis)) }
    var end by remember(session.id) { mutableStateOf(dateTime(session.endMillis)) }
    var billing by remember(session.id) { mutableStateOf(session.billingStatus) }
    var confirmDelete by remember(session.id) { mutableStateOf(false) }
    val startMs = parseDateTime(start); val endMs = parseDateTime(end)
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (session.id < 0) "New session" else "Edit session") }, text = { Column(
        Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
        Text("Task", color = muted)
        tasks.forEach { task -> FilterChip(taskId == task.id, onClick = { taskId = task.id },
            label = { Text(task.name) }) }
        OutlinedTextField(note, { note = it }, label = { Text("Description") })
        OutlinedTextField(start, { start = it }, label = { Text("Start · yyyy-MM-dd HH:mm") },
            isError = startMs == null)
        OutlinedTextField(end, { end = it }, label = { Text("End · yyyy-MM-dd HH:mm") },
            isError = endMs == null || (startMs != null && endMs <= startMs))
        Text("Billing status", color = muted, modifier = Modifier.padding(top = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            BillingStatus.entries.forEach { status -> FilterChip(billing == status,
                onClick = { billing = status }, label = { Text(status.name) }) }
        }
        Text("Saved rate: ${session.hourlyRateCents / 100} CZK / hour", color = muted, fontSize = 12.sp)
    } }, confirmButton = { TextButton(enabled = startMs != null && endMs != null && endMs > startMs,
        onClick = { save(session.copy(taskId = taskId, startMillis = startMs!!,
            endMillis = endMs!!, description = note, billingStatus = billing,
            hourlyRateCents = if (taskId == session.taskId) session.hourlyRateCents
                else tasks.first { it.id == taskId }.hourlyRateCents)) }) { Text("Save") } },
        dismissButton = { Row { if (session.id >= 0) TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = orange) }
            TextButton(onClick = dismiss) { Text("Cancel") } } })
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text("Delete session?") },
        text = { Text("This tracked time will be removed from reports.") },
        confirmButton = { TextButton(onClick = delete) { Text("Delete", color = orange) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
}

@Composable
private fun SettingsScreen(data: WorkSnapshot, onRestore: suspend (TimeBackup) -> Unit,
    onImport: suspend (TimematorCsv) -> TimematorPreview) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<WorkSnapshot?>(null) }
    var pendingRestore by remember { mutableStateOf<TimeBackup?>(null) }
    var pendingTimemator by remember { mutableStateOf<Pair<TimematorCsv, TimematorPreview>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun countLabel(count: Int, singular: String) =
        "$count $singular${if (count == 1) "" else "s"}"
    val createBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val snapshot = pendingExport
        pendingExport = null
        if (uri != null && snapshot != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = requireNotNull(context.contentResolver.openOutputStream(uri))
                    output.bufferedWriter().use { it.write(backupToJson(snapshot)) }
                }
                notice = "Backup saved"
            } catch (e: Exception) { notice = e.message ?: "Could not save backup" }
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                pendingRestore = withContext(Dispatchers.IO) {
                    val input = requireNotNull(context.contentResolver.openInputStream(uri))
                    input.use { parseTimeBackup(readBackupText(it)) }
                }
            } catch (e: Exception) { notice = e.message ?: "Could not read backup" }
        }
    }
    val openTimemator = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val csv = withContext(Dispatchers.IO) {
                    val input = requireNotNull(context.contentResolver.openInputStream(uri))
                    input.use { parseTimematorCsv(readTimematorCsvText(it)) }
                }
                pendingTimemator = csv to previewTimematorImport(data, csv)
            } catch (e: Exception) { notice = e.message ?: "Could not read Timemator CSV" }
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("Language", color = muted); Text("English", fontSize = 18.sp)
        Spacer(Modifier.height(22.dp)); Text("Currency", color = muted); Text("CZK", fontSize = 18.sp)
        Spacer(Modifier.height(22.dp)); Text("Default billing status", color = muted)
        Text("Unbilled", fontSize = 18.sp)
        if (Build.VERSION.SDK_INT >= 36) {
            Spacer(Modifier.height(22.dp))
            Text("Live timer updates", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Running timers use Android Live Updates. Samsung Now Bar may list only selected apps. " +
                "If TimeTally is missing from Now bar > Live notifications, the Developer options > " +
                "More settings > Apps > Live notifications for all apps switch may help. " +
                "That switch affects other apps too.",
                color = muted)
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = {
                val promotion = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                try { context.startActivity(promotion) }
                catch (_: ActivityNotFoundException) {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
            }) { Text("TimeTally notification settings") }
        }
        Spacer(Modifier.height(22.dp)); Text("Local data", color = muted)
        Text(listOf(countLabel(data.projects.size, "project"), countLabel(data.tasks.size, "task"),
            countLabel(data.sessions.size, "session")).joinToString(" · "))
        Spacer(Modifier.height(22.dp)); Text("Backup", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("Save your projects, tasks and completed sessions to a JSON file.", color = muted)
        if (data.running != null) Text("Stop the timer before backing up or restoring data.", color = orange)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = data.running == null && !busy, onClick = {
                pendingExport = data
                createBackup.launch("TimeTally-backup-${LocalDate.now()}.json")
            }) { Text("Export backup") }
            OutlinedButton(enabled = data.running == null && !busy, onClick = {
                openBackup.launch(arrayOf("application/json", "text/plain"))
            }) { Text("Restore backup") }
        }
        Spacer(Modifier.height(30.dp))
        Text("Import from Timemator", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("Add projects, tasks and sessions from a Timemator CSV export. " +
            "Existing sessions with the same task and time range are skipped.", color = muted)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(enabled = !busy, onClick = { openTimemator.launch(arrayOf("*/*")) }) {
            Text("Choose CSV file")
        }
    }
    pendingRestore?.let { backup -> AlertDialog(onDismissRequest = { pendingRestore = null },
        title = { Text("Restore backup?") },
        text = { Text("This will replace the current " +
            "${countLabel(data.projects.size, "project")}, ${countLabel(data.tasks.size, "task")} and " +
            "${countLabel(data.sessions.size, "session")} with " +
            "${countLabel(backup.projects.size, "project")}, ${countLabel(backup.tasks.size, "task")} and " +
            "${countLabel(backup.sessions.size, "session")} from the backup.") },
        confirmButton = { TextButton(enabled = !busy && data.running == null, onClick = {
            busy = true
            scope.launch {
                try { onRestore(backup); pendingRestore = null; notice = "Backup restored" }
                catch (e: Exception) { notice = e.message ?: "Could not restore backup" }
                finally { busy = false }
            }
        }) { Text("Replace data", color = orange) } },
        dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } }) }
    pendingTimemator?.let { (csv, preview) -> AlertDialog(
        onDismissRequest = { pendingTimemator = null },
        title = { Text("Import Timemator data?") },
        text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
            Text("${csv.entries.size} CSV rows · ${preview.newSessions} new sessions · " +
                "${preview.duplicates} duplicates skipped")
            Text("${countLabel(preview.newProjects.size, "project")} and " +
                "${countLabel(preview.newTasks.size, "task")} will be created.",
                modifier = Modifier.padding(top = 10.dp))
            if (preview.newProjects.isNotEmpty()) Text(
                "Projects: ${preview.newProjects.take(8).joinToString()}" +
                    if (preview.newProjects.size > 8) "…" else "",
                color = muted, modifier = Modifier.padding(top = 10.dp))
            if (preview.newTasks.isNotEmpty()) Text(
                "Tasks: ${preview.newTasks.take(8).joinToString()}" +
                    if (preview.newTasks.size > 8) "…" else "",
                color = muted, modifier = Modifier.padding(top = 8.dp))
            preview.warnings.forEach { Text(it, color = orange, modifier = Modifier.padding(top = 8.dp)) }
            Text("Existing projects, tasks and sessions will not be changed.",
                color = muted, modifier = Modifier.padding(top = 12.dp))
        } },
        confirmButton = { TextButton(enabled = !busy && preview.newSessions > 0, onClick = {
            busy = true
            scope.launch {
                try {
                    val result = onImport(csv)
                    pendingTimemator = null
                    notice = "Imported ${countLabel(result.newSessions, "session")}; " +
                        "skipped ${result.duplicates} duplicates."
                } catch (e: Exception) { notice = e.message ?: "Could not import Timemator CSV" }
                finally { busy = false }
            }
        }) { Text("Import") } },
        dismissButton = { TextButton(onClick = { pendingTimemator = null }) { Text("Cancel") } }) }
    notice?.let { message -> AlertDialog(onDismissRequest = { notice = null },
        title = { Text("TimeTally") }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { notice = null }) { Text("OK") } }) }
}

@Composable private fun Metric(label: String, value: String) {
    Column { Text(label, color = muted, fontSize = 12.sp); Text(value, fontSize = 27.sp) }
}
@Composable private fun PeriodPicker(title: String, previous: () -> Unit, next: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = previous) { Text("‹", fontSize = 25.sp) }
        Text(title, fontWeight = FontWeight.SemiBold)
        IconButton(onClick = next) { Text("›", fontSize = 25.sp) }
    }
}
private fun localDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
private fun time(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(clockFormat)
private fun dateTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(editFormat)
private fun parseDateTime(s: String): Long? = try {
    LocalDateTime.parse(s, editFormat).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
} catch (_: Exception) { null }
private fun duration(ms: Long): String {
    if (ms in 1_000 until 60_000) return timerDuration(ms)
    val m = ms.coerceAtLeast(0) / 60_000
    return "%d:%02d".format(Locale.ENGLISH, m / 60, m % 60)
}
private fun timerDuration(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1_000
    return "%02d:%02d:%02d".format(Locale.ENGLISH, seconds / 3600, seconds / 60 % 60, seconds % 60)
}
private fun tracked(id: Long, data: WorkSnapshot, now: Long): Long =
    data.sessions.filter { it.taskId == id }.sumOf { it.endMillis - it.startMillis } +
        if (data.running?.taskId == id) (now - data.running.startMillis).coerceAtLeast(0) else 0
private fun overlap(s: WorkSession, from: Long, until: Long): Long =
    (minOf(s.endMillis, until) - maxOf(s.startMillis, from)).coerceAtLeast(0)
private fun periodStart(d: LocalDate, p: Period): LocalDate = when (p) {
    Period.Day -> d; Period.Week -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    Period.Month -> d.withDayOfMonth(1); Period.Year -> d.withDayOfYear(1)
}
private fun periodEnd(d: LocalDate, p: Period): LocalDate = when (p) {
    Period.Day -> d.plusDays(1); Period.Week -> d.plusWeeks(1)
    Period.Month -> d.plusMonths(1); Period.Year -> d.plusYears(1)
}
private fun shift(d: LocalDate, p: Period, n: Long): LocalDate = when (p) {
    Period.Day -> d.plusDays(n); Period.Week -> d.plusWeeks(n)
    Period.Month -> d.plusMonths(n); Period.Year -> d.plusYears(n)
}
private fun groupColor(key: String, data: WorkSnapshot): Color =
    if (key.startsWith("project-")) data.projects.firstOrNull { it.id == key.removePrefix("project-").toLong() }
        ?.let { Color(it.color) } ?: muted
    else data.tasks.firstOrNull { it.id == key.removePrefix("task-").toLong() }
        ?.let { Color(it.color) } ?: muted
private fun Color.toArgb(): Int = android.graphics.Color.argb(
    (alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())
