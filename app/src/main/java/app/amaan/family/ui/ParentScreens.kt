package app.amaan.family.ui

import androidx.compose.ui.unit.sp
import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.amaan.family.R
import app.amaan.family.core.AppInfo
import app.amaan.family.core.ChildDevice
import app.amaan.family.core.ChildStatus
import app.amaan.family.core.Command
import app.amaan.family.core.Crypto
import app.amaan.family.core.LockReason
import app.amaan.family.core.Prefs
import app.amaan.family.core.Proto
import app.amaan.family.parent.Discovery
import app.amaan.family.parent.RelayHub
import app.amaan.family.parent.FoundChild
import app.amaan.family.parent.ParentClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun ParentRoot(onExit: () -> Unit) {
    var screen by rememberSaveable { mutableStateOf("list") } // "list" | "add" | child id
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { RelayHub.warmUp() }
    // The child's phone can get a new address from the router (after a restart, for example).
    // Keep looking for it by its id and remember the new address, so it never stays "offline" for that.
    DisposableEffect(Unit) {
        val d = Discovery(ctx) { list ->
            for (f in list) {
                val c = Prefs.children.firstOrNull { it.id == f.id } ?: continue
                if (c.hosts.firstOrNull() != f.host)
                    Prefs.saveChild(c.copy(hosts = (listOf(f.host) + c.hosts).distinct().take(6), port = f.port))
            }
        }
        d.start()
        onDispose { d.stop() }
    }
    when (screen) {
        "list" -> ParentHome(onAdd = { screen = "add" }, onOpen = { screen = it }, onExit = onExit)
        "add" -> AddChildScreen(onBack = { screen = "list" }, onLinked = { screen = it })
        else -> {
            val child = Prefs.children.firstOrNull { it.id == screen }
            if (child == null) screen = "list"
            else ChildControlScreen(child, onBack = { screen = "list" })
        }
    }
}

// ------------------------------------------------------------------ Home

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentHome(onAdd: () -> Unit, onOpen: (String) -> Unit, onExit: () -> Unit) {
    val children = remember { Prefs.children }
    var menu by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.parent_title), fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.change_mode)) },
                            onClick = { menu = false; confirmExit = true })
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(stringResource(R.string.add_child)) })
        }
    ) { pad ->
        if (children.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(pad).padding(16.dp)) { UpdateBanner() }
            Column(
                Modifier.fillMaxSize().padding(pad).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Filled.PhoneAndroid, null, modifier = Modifier.size(72.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(16.dp))
                Text(stringResource(R.string.parent_empty), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.parent_empty_desc), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { UpdateBanner() }
                items(children, key = { it.id }) { ChildCard(it, onOpen) }
            }
        }
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        text = { Text(stringResource(R.string.change_mode_desc)) },
        confirmButton = { TextButton(onClick = { confirmExit = false; onExit() }) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ChildCard(child: ChildDevice, onOpen: (String) -> Unit) {
    var status by remember { mutableStateOf(Prefs.cachedStatus(child.id)) }
    LaunchedEffect(child.id) {
        RelayHub.updates.collect { (id, st) -> if (id == child.id) status = st }
    }
    var offline by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(child.id) {
        while (true) {
            runCatching { ParentClient.status(Prefs.children.first { it.id == child.id }) }
                .onSuccess { status = it.status; offline = false }
                .onFailure { offline = true }
            delay(if (ParentClient.viaRelay[child.id] == true) 120_000 else 10_000)
        }
    }
    Card(
        onClick = { onOpen(child.id) },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(child.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                val s = status
                when {
                    offline && s == null -> StateChip(Icons.Filled.CloudOff, stringResource(R.string.status_offline), MaterialTheme.colorScheme.outline)
                    s == null -> LinearProgressIndicator(Modifier.width(80.dp))
                    else -> {
                        if (s.locked) StateChip(Icons.Filled.Lock, stringResource(R.string.status_locked), MaterialTheme.colorScheme.error)
                        else StateChip(Icons.Filled.LockOpen, stringResource(R.string.status_unlocked), MaterialTheme.colorScheme.primary)
                        Text(
                            stringResource(R.string.used_today) + ": " + formatMinutes(s.usedMin) +
                                if (s.remainingMin >= 0) "  ·  " + stringResource(R.string.remaining) + ": " + formatMinutes(s.remainingMin) else "",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            val s = status
            if (s != null) {
                FilledTonalButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val c = Prefs.children.first { it.id == child.id }
                        runCatching { ParentClient.command(c, Command(if (s.locked) Command.UNLOCK else Command.LOCK)) }
                            .onSuccess { status = it.status }
                        busy = false
                    }
                }) {
                    Icon(if (s.locked) Icons.Filled.LockOpen else Icons.Filled.Lock, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (s.locked) R.string.unlock_now else R.string.lock_now))
                }
            }
        }
    }
}

@Composable
private fun StateChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

// ------------------------------------------------------------------ Add child

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddChildScreen(onBack: () -> Unit, onLinked: (String) -> Unit) {
    val ctx = LocalContext.current
    val found = remember { mutableStateListOf<FoundChild>() }
    var selected by remember { mutableStateOf<FoundChild?>(null) }
    DisposableEffect(Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val d = Discovery(ctx) { list ->
            main.post {
                found.clear(); found.addAll(list)
                if (selected !in list) selected = null
                if (list.size == 1) selected = list.first() // only one phone: choose it automatically
            }
        }
        d.start()
        onDispose { d.stop() }
    }
    var code by rememberSaveable { mutableStateOf("") }
    var showManual by rememberSaveable { mutableStateOf(false) }
    var manual by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val errCode = stringResource(R.string.add_error_code)
    val errConn = stringResource(R.string.add_error_conn)
    val errBusy = stringResource(R.string.add_error_busy)
    val errUsed = stringResource(R.string.add_error_used)
    val session = rememberSaveable { Crypto.newId() }

    // Which phones to try: the chosen one, else the typed address, else every phone found
    // (the code only matches one of them).
    val targets: List<Pair<String, Int>> = when {
        selected != null -> listOf(selected!!.host to selected!!.port)
        showManual && manual.isNotBlank() -> listOf(manual.trim() to Proto.PORT)
        else -> found.map { it.host to it.port }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.add_title)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } }
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SectionCard {
                if (found.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Wifi, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.add_searching), modifier = Modifier.weight(1f))
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    Text(stringResource(R.string.add_none_found), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(stringResource(R.string.add_pick), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold)
                    found.forEach { f ->
                        val isSel = selected == f
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSel) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clickable { selected = if (isSel) null else f; error = null }
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.PhoneAndroid, null)
                                Spacer(Modifier.width(10.dp))
                                Text(f.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f))
                                if (isSel) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = code, onValueChange = { v -> code = Crypto.asciiDigits(v).take(6); error = null },
                label = { Text(stringResource(R.string.add_code)) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.headlineSmall.copy(
                    textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
                    letterSpacing = androidx.compose.ui.unit.TextUnit(6f, androidx.compose.ui.unit.TextUnitType.Sp)),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Button(
                enabled = !busy && code.length == 6 && targets.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                onClick = {
                    busy = true; error = null
                    scope.launch {
                        var answer: String? = null // most useful error seen
                        for ((host, port) in targets) {
                            val r = runCatching { ParentClient.pair(host, port, code, session) }.getOrNull()
                            if (r == null) { if (answer == null) answer = "conn"; continue }
                            if (r.ok) {
                                val existing = Prefs.children.firstOrNull { it.id == r.childId }
                                val hosts = (listOf(host) + (existing?.hosts ?: emptyList())).distinct()
                                Prefs.saveChild(ChildDevice(r.childId, r.name, hosts, port, r.keyId, r.secret))
                                busy = false
                                onLinked(r.childId)
                                return@launch
                            }
                            if (answer == null || answer == "conn" || r.error == "busy") answer = r.error
                        }
                        error = when (answer) {
                            "busy" -> errBusy
                            "used" -> errUsed
                            "conn" -> errConn
                            else -> errCode
                        }
                        busy = false
                    }
                }
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                else Text(stringResource(R.string.add_link))
            }

            // Rare case: the phone can't be found automatically.
            TextButton(onClick = { showManual = !showManual }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.add_not_found_link))
            }
            if (showManual) {
                Text(stringResource(R.string.add_manual_help), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = manual, onValueChange = { manual = it.trim(); selected = null; error = null },
                    label = { Text(stringResource(R.string.add_address)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
            }
        }
    }
}

// ------------------------------------------------------------------ Control one child

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChildControlScreen(initial: ChildDevice, onBack: () -> Unit) {
    fun child() = Prefs.children.firstOrNull { it.id == initial.id } ?: initial
    var status by remember { mutableStateOf(Prefs.cachedStatus(initial.id)) }
    var offline by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(true) }
    var lastOk by remember { mutableStateOf(0L) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val doneMsg = stringResource(R.string.done)
    val failMsg = stringResource(R.string.failed)
    var showApps by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    LaunchedEffect(initial.id) {
        while (true) {
            runCatching { ParentClient.status(child()) }
                .onSuccess { status = it.status; offline = false; lastOk = System.currentTimeMillis() }
                .onFailure { offline = true }
            connecting = false
            // Through the internet relay, refresh less often (it is a free shared service).
            delay(if (ParentClient.viaRelay[initial.id] == true) 60_000 else 4_000)
        }
    }

    LaunchedEffect(initial.id) { // live updates pushed by the child's phone
        RelayHub.updates.collect { (id, st) -> if (id == initial.id) { status = st; offline = false; lastOk = System.currentTimeMillis() } }
    }

    fun send(cmd: Command) = scope.launch {
        busy = true
        runCatching { ParentClient.command(child(), cmd) }
            .onSuccess { status = it.status; offline = false; lastOk = System.currentTimeMillis(); busy = false; snack.showSnackbar(doneMsg) }
            .onFailure { busy = false; snack.showSnackbar(failMsg) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(initial.name, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.advanced)) },
                            onClick = { menu = false; showAdvanced = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.remove_child), color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; confirmRemove = true })
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snack) }
    ) { pad ->
        val s = status
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ---- Big status card
            HeaderCard(s, offline && s == null, lastOk)
            if (busy || (connecting && s != null)) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (offline && s != null) Text(
                stringResource(R.string.offline_cached) + (if (lastOk > 0) "" else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
            )
            if (!offline && ParentClient.viaRelay[initial.id] == true) Text(
                stringResource(R.string.via_internet), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            if (s != null && (!s.alwaysOn || s.stoppedTimes > 0)) Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.parent_alwayson_title), fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer)
                    Text(
                        if (s.stoppedTimes > 0) stringResource(R.string.parent_stopped, s.stoppedTimes)
                        else stringResource(R.string.parent_alwayson_off),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            if (s != null && s.version.isNotEmpty()) Text(
                stringResource(R.string.child_version, s.version),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline
            )

            if (s != null) {
                // ---- Lock / unlock
                Button(
                    onClick = { send(Command(if (s.locked) Command.UNLOCK else Command.LOCK)) },
                    enabled = !busy,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (s.locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(if (s.locked) Icons.Filled.LockOpen else Icons.Filled.Lock, null, Modifier.size(30.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(if (s.locked) R.string.unlock_now else R.string.lock_now),
                        fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                if (s.locked && s.reason != LockReason.MANUAL)
                    Text(stringResource(R.string.unlock_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)

                // ---- Bonus time
                SectionCard(stringResource(R.string.bonus_title)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 60).forEach { m ->
                            FilledTonalButton(onClick = { send(Command(Command.BONUS, minutes = m)) }) {
                                Text("+ " + formatMinutes(m))
                            }
                        }
                    }
                }

                // ---- Daily limit
                DailyLimitCard(s.rules.dailyLimitMin) { send(Command(Command.SET_RULES, dailyLimitMin = it)) }

                // ---- Bedtime
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Bedtime, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.bedtime), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Switch(checked = s.rules.bedtimeEnabled,
                            onCheckedChange = { send(Command(Command.SET_RULES, bedtimeEnabled = it)) })
                    }
                    if (s.rules.bedtimeEnabled) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TimeButton(stringResource(R.string.bedtime_from), s.rules.bedStart, Modifier.weight(1f)) {
                            send(Command(Command.SET_RULES, bedStart = it))
                        }
                        TimeButton(stringResource(R.string.bedtime_to), s.rules.bedEnd, Modifier.weight(1f)) {
                            send(Command(Command.SET_RULES, bedEnd = it))
                        }
                    }
                }

                // ---- Blocked apps
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Block, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.blocked_apps), style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text(
                                if (s.rules.blockedApps.isEmpty()) stringResource(R.string.blocked_none)
                                else stringResource(R.string.blocked_count, s.rules.blockedApps.size),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        FilledTonalButton(onClick = { showApps = true }) { Text(stringResource(R.string.choose_apps)) }
                    }
                    Text(
                        stringResource(when {
                            s.deviceOwner -> R.string.blocked_hidden_note
                            s.homeMode -> R.string.blocked_home_note
                            else -> R.string.blocked_close_note
                        }),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // ---- Most used apps
                SectionCard(stringResource(R.string.top_apps)) {
                    if (s.topApps.isEmpty()) Text(stringResource(R.string.no_usage),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val max = s.topApps.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1
                    s.topApps.forEach { a ->
                        Column {
                            Row {
                                Text(a.name, modifier = Modifier.weight(1f))
                                Text(formatMinutes(a.minutes), fontWeight = FontWeight.Medium)
                            }
                            LinearProgressIndicator(
                                progress = { a.minutes.toFloat() / max },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                            )
                        }
                    }
                }
            }

            if (s == null && offline) ConnectionCard(child(), emptyList())
        }
    }

    if (showAdvanced) AlertDialog(
        onDismissRequest = { showAdvanced = false },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { ConnectionCard(child(), status?.addresses ?: emptyList()) } },
        confirmButton = { TextButton(onClick = { showAdvanced = false }) { Text(stringResource(R.string.close_settings)) } },
    )

    if (showApps) AppsDialog(child(), status?.rules?.blockedApps ?: emptySet(),
        onDismiss = { showApps = false },
        onSave = { showApps = false; send(Command(Command.SET_RULES, blockedApps = it)) })

    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text(stringResource(R.string.remove_child)) },
        text = { Text(stringResource(R.string.remove_child_desc)) },
        confirmButton = {
            TextButton(onClick = {
                Prefs.children = Prefs.children.filterNot { it.id == initial.id }
                confirmRemove = false; onBack()
            }) { Text(stringResource(R.string.confirm), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun HeaderCard(s: ChildStatus?, offline: Boolean, lastOk: Long) {
    val locked = s?.locked == true
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                offline || s == null -> MaterialTheme.colorScheme.surfaceContainerHigh
                locked -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.primaryContainer
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (offline) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CloudOff, null); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.status_offline), fontWeight = FontWeight.Bold)
            }
            if (offline) Text(stringResource(R.string.offline_hint), style = MaterialTheme.typography.bodySmall)
            if (offline && lastOk > 0) Text(
                stringResource(R.string.last_seen, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(lastOk))),
                style = MaterialTheme.typography.bodySmall
            )
            if (s == null) {
                if (!offline) LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen, null, modifier = Modifier.size(36.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(if (locked) R.string.status_locked else R.string.status_unlocked),
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    when (s.reason) {
                        LockReason.MANUAL -> Text(stringResource(R.string.reason_manual))
                        LockReason.LIMIT -> Text(stringResource(R.string.reason_limit))
                        LockReason.BEDTIME -> Text(stringResource(R.string.reason_bedtime))
                        LockReason.NONE -> {}
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.BatteryStd, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.battery_fmt, s.battery), style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
            Row {
                Stat(stringResource(R.string.used_today), formatMinutes(s.usedMin), Modifier.weight(1f))
                Stat(
                    stringResource(R.string.remaining),
                    if (s.remainingMin < 0) stringResource(R.string.unlimited) else formatMinutes(s.remainingMin),
                    Modifier.weight(1f)
                )
            }
            if (s.deviceOwner) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Shield, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.max_protection_on), style = MaterialTheme.typography.bodySmall)
            }
            if (!s.overlayOk || !s.usageOk) Warn(stringResource(R.string.warn_perms))
            else if (!s.adminActive) Warn(stringResource(R.string.warn_admin))
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Warn(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun DailyLimitCard(current: Int, onSet: (Int) -> Unit) {
    // Slider positions: 0 = no limit, then 15-minute steps up to 8 hours.
    var value by remember(current) { mutableFloatStateOf(current / 15f) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Timer, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.daily_limit), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            val m = value.toInt() * 15
            Text(if (m == 0) stringResource(R.string.no_limit) else formatMinutes(m),
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value, onValueChange = { value = it }, valueRange = 0f..32f, steps = 31,
            onValueChangeFinished = { if (value.toInt() * 15 != current) onSet(value.toInt() * 15) }
        )
    }
}

@Composable
private fun TimeButton(label: String, minuteOfDay: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    val ctx = LocalContext.current
    OutlinedButton(modifier = modifier, onClick = {
        TimePickerDialog(ctx, { _, h, m -> onPick(h * 60 + m) }, minuteOfDay / 60, minuteOfDay % 60,
            android.text.format.DateFormat.is24HourFormat(ctx)).show()
    }) {
        Text("$label  ${formatClock(minuteOfDay)}")
    }
}

@Composable
private fun AppsDialog(child: ChildDevice, blocked: Set<String>, onDismiss: () -> Unit, onSave: (Set<String>) -> Unit) {
    // Show the list saved last time at once, and refresh it in the background.
    var apps by remember { mutableStateOf(Prefs.cachedApps(child.id)) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    val sel = remember { mutableStateListOf<String>().apply { addAll(blocked) } }
    LaunchedEffect(Unit) {
        repeat(2) { // one quick retry
            val r = runCatching { ParentClient.apps(child) }
            r.getOrNull()?.apps?.let { a -> apps = a; Prefs.cacheApps(child.id, a); failed = false; loading = false; return@LaunchedEffect }
            failed = true
        }
        loading = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.blocked_apps)) },
        text = {
            val all = apps
            when {
                all == null && failed -> Text(stringResource(R.string.failed))
                all == null -> CircularProgressIndicator()
                else -> Column {
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text(stringResource(R.string.search_apps)) },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    )
                    val list = all.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
                        .sortedWith(compareBy({ it.pkg !in blocked }, { it.name.lowercase() }))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.pkg }) { a ->
                        Row(
                            Modifier.fillMaxWidth().clickable { if (a.pkg in sel) sel.remove(a.pkg) else sel.add(a.pkg) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = a.pkg in sel, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Text(a.name)
                        }
                    }
                }
                }
            }
        },
        confirmButton = { TextButton(enabled = apps != null, onClick = { onSave(sel.toSet()) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ConnectionCard(child: ChildDevice, childAddresses: List<String>) {
    val ctx = LocalContext.current
    var text by remember(child.id) { mutableStateOf(child.hosts.joinToString("\n")) }
    val saved = stringResource(R.string.saved)
    SectionCard(stringResource(R.string.connection)) {
        Text(stringResource(R.string.addresses_edit), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        // Suggest the child's own addresses that are not saved yet (e.g. its Tailscale 100.x address).
        val missing = childAddresses.filter { it !in text.lines().map(String::trim) }
        if (missing.isNotEmpty()) FlowRowSuggestions(missing) { text = (text.trimEnd() + "\n" + it).trim() }
        Button(onClick = {
            val hosts = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (hosts.isNotEmpty()) {
                Prefs.saveChild(child.copy(hosts = hosts))
                android.widget.Toast.makeText(ctx, saved, android.widget.Toast.LENGTH_SHORT).show()
            }
        }) { Text(stringResource(R.string.save)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowSuggestions(items: List<String>, onAdd: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { OutlinedButton(onClick = { onAdd(it) }) { Text("+ $it") } }
    }
}
