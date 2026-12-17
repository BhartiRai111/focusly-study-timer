package app.focusly

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.format.TextStyle
import java.util.Locale

fun isAccessibilityOn(ctx: Context): Boolean {
    val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val me = ComponentName(ctx, BlockerAccessibilityService::class.java)
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
}

@Composable
fun rememberAccessibilityOn(): Boolean {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var on by remember { mutableStateOf(isAccessibilityOn(ctx)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) on = isAccessibilityOn(ctx)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return on
}

@Composable
fun AppRoot() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val ui by FocusState.ui.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val sessions = remember(ui.sessionsVersion) { prefs.sessions() }
    val tabs = listOf("Timer" to "⏱", "Rooms" to "👥", "Stats" to "📊", "Block" to "🚫")

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Text(icon) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> TimerScreen(prefs, ui)
                1 -> RoomsScreen(prefs)
                2 -> StatsScreen(sessions) { prefs.clearSessions(); FocusState.sessionSaved() }
                else -> BlockScreen(prefs)
            }
        }
    }
}

@Composable
fun TimerScreen(prefs: Prefs, ui: FocusUi) {
    val ctx = LocalContext.current
    var focusMin by remember { mutableIntStateOf(prefs.focusMin) }
    var breakMin by remember { mutableIntStateOf(prefs.breakMin) }
    var pomodoro by remember { mutableStateOf(prefs.pomodoro) }
    val subjects = remember { prefs.subjects }
    var subject by remember { mutableStateOf(subjects.first()) }
    val idle = ui.phase == Phase.IDLE
    val a11y = rememberAccessibilityOn()
    val hasBlocklist = prefs.allowMode || prefs.blocklist.isNotEmpty()
    var sound by remember { mutableStateOf(prefs.focusSound) }
    var alerts by remember { mutableStateOf(prefs.alerts) }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            when (ui.phase) { Phase.IDLE -> "READY"; Phase.FOCUS -> "FOCUS"; Phase.BREAK -> "BREAK" },
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            letterSpacing = 3.sp,
        )

        val shown = if (idle) focusMin * 60 else ui.remainingSec
        val progress = if (idle || ui.totalSec == 0) 0f else 1f - ui.remainingSec / ui.totalSec.toFloat()
        Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = Stroke(width = 28f, cap = StrokeCap.Round)
                val inset = 14f
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(Color(0xFF2A332B), 0f, 360f, false, Offset(inset, inset), arcSize, style = stroke)
                drawArc(Accent, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = stroke)
            }
            Text(formatClock(shown), fontSize = 48.sp, fontWeight = FontWeight.Medium)
        }

        if (idle) {
            Stepper("Focus", focusMin, "min", { focusMin = (focusMin - 5).coerceAtLeast(5) }, { focusMin = (focusMin + 5).coerceAtMost(180) })
            Stepper("Break", breakMin, "min", { breakMin = (breakMin - 1).coerceAtLeast(1) }, { breakMin = (breakMin + 1).coerceAtMost(60) })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Pomodoro (auto break)")
                Switch(checked = pomodoro, onCheckedChange = { pomodoro = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Focus sound (soft noise)")
                Switch(checked = sound, onCheckedChange = { sound = it; prefs.focusSound = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Vibrate and ring when done")
                Switch(checked = alerts, onCheckedChange = { alerts = it; prefs.alerts = it })
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(subjects) { s -> FilterChip(selected = subject == s, onClick = { subject = s }, label = { Text(s) }) }
            }
            Button(onClick = {
                prefs.focusMin = focusMin; prefs.breakMin = breakMin; prefs.pomodoro = pomodoro
                ContextCompat.startForegroundService(ctx, FocusService.startIntent(ctx, subject, focusMin, breakMin, pomodoro))
            }) { Text("Start focus") }
        } else {
            Button(
                onClick = { ctx.startService(FocusService.stopIntent(ctx)) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) { Text(if (ui.phase == Phase.FOCUS) "Give up" else "Skip break") }
        }

        if (hasBlocklist && !a11y) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "App blocking is off. Open the Block tab and turn on the Focusly accessibility service.",
                    Modifier.padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun Stepper(label: String, value: Int, unit: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onMinus) { Text("−") }
        Text("$label: $value $unit", Modifier.width(150.dp))
        OutlinedButton(onClick = onPlus) { Text("+") }
    }
}

@Composable
fun StatsScreen(sessions: List<StudySession>, onClear: () -> Unit) {
    val week = remember(sessions) { Stats.lastDays(sessions, 7) }
    val today = remember(sessions) { Stats.minutesOn(sessions, java.time.LocalDate.now()) }
    val max = maxOf(60, week.maxOf { it.second })
    val subjects = remember(sessions) { Stats.bySubject(sessions) }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceAround) {
                    Tile(formatMinutes(today), "today")
                    Tile("${Stats.streak(sessions)}", "day streak")
                    Tile("${sessions.size}", "sessions")
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Last 7 days", fontWeight = FontWeight.Medium)
                    Row(Modifier.fillMaxWidth().height(140.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        week.forEach { (day, min) ->
                            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.fillMaxWidth().fillMaxHeight(min / max.toFloat() * 0.8f)
                                        .background(Accent, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)),
                                )
                                Text(day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("By subject", fontWeight = FontWeight.Medium)
                    if (subjects.isEmpty()) Text("No sessions yet.")
                    subjects.forEach { (s, m) -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(s); Text(formatMinutes(m)) } }
                }
            }
        }
        if (sessions.isNotEmpty()) item { OutlinedButton(onClick = onClear) { Text("Clear history") } }
    }
}

@Composable
private fun Tile(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 24.sp, color = Accent, fontWeight = FontWeight.Medium)
        Text(label, fontSize = 13.sp)
    }
}

private data class AppEntry(val pkg: String, val label: String)

@Composable
fun BlockScreen(prefs: Prefs) {
    val ctx = LocalContext.current
    val a11y = rememberAccessibilityOn()
    var allowMode by remember { mutableStateOf(prefs.allowMode) }
    var blocked by remember { mutableStateOf(prefs.blocklist) }
    var allowed by remember { mutableStateOf(prefs.allowlist) }
    var shorts by remember { mutableStateOf(prefs.blockYoutubeShorts) }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.Default) {
            val pm = ctx.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcher, 0)
                .map { AppEntry(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                .filter { it.pkg != ctx.packageName }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (a11y) "App blocking is ON" else "App blocking is OFF", fontWeight = FontWeight.Medium)
                    Text(
                        "Focusly uses an Android accessibility service only to see which app is in front during a focus session. " +
                            "It does not read your screen or send any data anywhere.",
                        fontSize = 13.sp,
                    )
                    if (!a11y) Button(onClick = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                        Text("Open accessibility settings")
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Block everything except allowed apps", Modifier.weight(1f))
                        Switch(checked = allowMode, onCheckedChange = { allowMode = it; prefs.allowMode = it })
                    }
                    Text(
                        if (allowMode) "Only the apps you switch on below stay usable during focus. Phone, settings and your keyboard always work."
                        else "Only the apps you switch on below are blocked during focus.",
                        fontSize = 13.sp,
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Block YouTube Shorts", Modifier.weight(1f))
                        Switch(checked = shorts, onCheckedChange = { shorts = it; prefs.blockYoutubeShorts = it })
                    }
                    Text("YouTube itself stays usable, but the Shorts player is closed during focus. May stop working if YouTube changes its app.", fontSize = 13.sp)
                }
            }
        }
        item {
            val count = if (allowMode) allowed.size else blocked.size
            Text(if (allowMode) "Allowed apps ($count)" else "Apps to block during focus ($count)", fontWeight = FontWeight.Medium)
        }
        items(apps, key = { it.pkg }) { app ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(app.label, Modifier.weight(1f))
                Switch(checked = app.pkg in (if (allowMode) allowed else blocked), onCheckedChange = { on ->
                    if (allowMode) {
                        allowed = if (on) allowed + app.pkg else allowed - app.pkg
                        prefs.allowlist = allowed
                    } else {
                        blocked = if (on) blocked + app.pkg else blocked - app.pkg
                        prefs.blocklist = blocked
                    }
                })
            }
        }
    }
}

@Composable
fun RoomsScreen(prefs: Prefs) {
    val room by RoomClient.ui.collectAsStateWithLifecycle()
    val focus by FocusState.ui.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(prefs.userName) }
    var code by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(prefs.roomsUrl) }
    var password by remember { mutableStateOf("") }
    var clock by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            clock = System.currentTimeMillis()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (room.status == RoomStatus.OFF || room.status == RoomStatus.CONNECTING) {
            Text("Study room", fontWeight = FontWeight.Medium)
            Text("Share a room code with friends. Everyone sees who is focusing right now.", fontSize = 13.sp)
            OutlinedTextField(name, { name = it.take(20) }, label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                code, { code = it.take(12) }, label = { Text("Room code") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            )
            OutlinedTextField(
                password, { password = it.take(64) }, label = { Text("Password (optional)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
            )
            OutlinedTextField(url, { url = it }, label = { Text("Rooms server") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(
                enabled = room.status != RoomStatus.CONNECTING && name.isNotBlank() && code.isNotBlank(),
                onClick = {
                    prefs.userName = name.trim(); prefs.roomsUrl = url.trim()
                    // If a session is already running, RoomClient already knows its state from FocusService.
                    RoomClient.join(url, code.trim().uppercase(), name.trim(), password)
                },
            ) { Text(if (room.status == RoomStatus.CONNECTING) "Connecting…" else "Join room") }
            if (room.error.isNotEmpty()) Text(room.error, color = MaterialTheme.colorScheme.error)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Room ${room.roomCode}", fontWeight = FontWeight.Medium)
                OutlinedButton(onClick = { RoomClient.leave() }) { Text("Leave") }
            }
            if (room.status == RoomStatus.RECONNECTING) {
                Text("Connection lost. Reconnecting…", color = MaterialTheme.colorScheme.error)
            }
            room.members.forEach { m ->
                val left = maxOf(0L, (m.endAt - (clock + room.offsetMs)) / 1000).toInt()
                val label = if (m.phase == "idle") "idle" else "${m.phase} ${formatClock(left)}"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val who = buildString {
                        append(m.name)
                        if (m.id == room.myId) append(" (you)")
                        if (m.phase == "focus" && m.subject.isNotEmpty()) append(" · ${m.subject}")
                    }
                    Text(who)
                    Text(label, color = if (m.phase == "focus") Accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                }
            }
            if (focus.phase == Phase.IDLE && room.members.size == 1) Text("Waiting for friends to join with this code.", fontSize = 13.sp)
        }
    }
}
