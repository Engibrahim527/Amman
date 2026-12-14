package app.amaan.family.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.amaan.family.R
import app.amaan.family.child.AutoStart
import app.amaan.family.child.ChildCore
import app.amaan.family.child.DeviceOwner
import app.amaan.family.child.GuardAccessibility
import app.amaan.family.child.GuardService
import app.amaan.family.child.Health
import app.amaan.family.child.HomeMode
import app.amaan.family.child.Permissions
import app.amaan.family.core.Crypto
import app.amaan.family.core.Prefs
import kotlinx.coroutines.delay

/** How long the parent settings stay open on the child's phone after typing the PIN. */
private const val UNLOCK_WINDOW_MS = 10 * 60_000L

@Composable
fun ChildSetupScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var pin by rememberSaveable { mutableStateOf("") }
    var pin2 by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val errShort = stringResource(R.string.setup_pin_short)
    val errMismatch = stringResource(R.string.setup_pin_mismatch)

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(30) },
            label = { Text(stringResource(R.string.setup_name_label)) }, singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        PinField(pin, { pin = it }, stringResource(R.string.setup_pin_label))
        PinField(pin2, { pin2 = it }, stringResource(R.string.setup_pin_confirm))
        Text(stringResource(R.string.setup_pin_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.back)) }
            Button(
                enabled = name.isNotBlank(),
                modifier = Modifier.weight(1f),
                onClick = {
                    error = when {
                        pin.length < 4 -> errShort
                        pin != pin2 -> errMismatch
                        else -> null
                    }
                    if (error == null) {
                        Prefs.deviceName = name.trim()
                        Prefs.setPin(pin)
                        Prefs.role = Prefs.ROLE_CHILD
                        ChildSession.unlockedAt = System.currentTimeMillis()
                        GuardService.start(ctx)
                        onDone()
                    }
                }
            ) { Text(stringResource(R.string.setup_continue)) }
        }
    }
}

/** Survives the trips to system settings while granting permissions. */
object ChildSession {
    var unlockedAt = 0L
    fun isOpen() = System.currentTimeMillis() - unlockedAt < UNLOCK_WINDOW_MS
}

@Composable
fun ChildRoot(onExit: () -> Unit) {
    var open by remember { mutableStateOf(ChildSession.isOpen()) }
    LifecycleResumeEffect(Unit) {
        open = ChildSession.isOpen()
        onPauseOrDispose {}
    }
    if (!open) PinGate(onOk = { ChildSession.unlockedAt = System.currentTimeMillis(); open = true })
    else ChildDashboard(
        onClose = { ChildSession.unlockedAt = 0; open = false },
        onLeave = onExit,
    )
}

@Composable
fun PinGate(onOk: () -> Unit) {
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val status = remember { ChildCore.status(ctx) }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.child_protected), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (status.remainingMin >= 0) Text(
            stringResource(R.string.notif_remaining, status.remainingMin),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(40.dp))
        Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.outline)
        Text(stringResource(R.string.pin_gate_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.pin_gate_desc), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        val wrong = stringResource(R.string.pin_wrong)
        val locked = stringResource(R.string.pin_locked_out)
        PinField(pin, { pin = it; error = null }, stringResource(R.string.lock_pin_hint))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(12.dp))
        Button(onClick = {
            when (Prefs.checkPin(pin)) {
                null -> onOk()
                "locked" -> error = locked
                else -> error = wrong
            }
            pin = ""
        }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.open)) }
    }
}

@Composable
fun ChildDashboard(onClose: () -> Unit, onLeave: () -> Unit) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        GuardService.start(ctx)
        onPauseOrDispose {}
    }
    // Pair code and linked parents can change from the network side: re-read them regularly.
    var code by remember { mutableStateOf(Prefs.pairCode) }
    var parents by remember { mutableIntStateOf(Prefs.parents.size) }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            code = Prefs.pairCode; parents = Prefs.parents.size; tick++
            delay(2_000)
        }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val homeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }

    // read 'refresh' so these recompute on resume
    val overlay = refresh.let { Permissions.overlay(ctx) }
    val usage = refresh.let { Permissions.usage(ctx) }
    val admin = refresh.let { Permissions.admin(ctx) }
    val notif = refresh.let { Permissions.notifications(ctx) }
    val battery = refresh.let { Permissions.battery(ctx) }
    val owner = refresh.let { DeviceOwner.isOwner(ctx) }
    val ready = overlay && usage
    val addresses = remember(tick / 5) { ChildCore.addresses() }

    var showLeave by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Prefs.deviceName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text(stringResource(R.string.close_settings)) }
        }

        StatusBanner(ready)
        UpdateBanner()

        val stops = remember(refresh) { Health.recentStops(ctx) }
        val alwaysOn = refresh.let { GuardAccessibility.enabled(ctx) }
        if (stops.isNotEmpty()) StoppedCard(stops, alwaysOn) { Health.clear(ctx); refresh++ }

        SectionCard(stringResource(R.string.step_permissions)) {
            PermissionRow(stringResource(R.string.perm_alwayson), stringResource(R.string.perm_alwayson_desc), alwaysOn) {
                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
            if (!alwaysOn && Build.VERSION.SDK_INT >= 33) Text(
                stringResource(R.string.perm_alwayson_restricted), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            PermissionRow(stringResource(R.string.perm_overlay), stringResource(R.string.perm_overlay_desc), overlay) {
                ctx.startActivity(Permissions.overlayIntent(ctx))
            }
            PermissionRow(stringResource(R.string.perm_usage), stringResource(R.string.perm_usage_desc), usage) {
                ctx.startActivity(Permissions.usageIntent(ctx))
            }
            PermissionRow(stringResource(R.string.perm_admin), stringResource(R.string.perm_admin_desc), admin) {
                ctx.startActivity(Permissions.adminIntent(ctx))
            }
            PermissionRow(stringResource(R.string.perm_notif), stringResource(R.string.perm_notif_desc), notif) {
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            PermissionRow(stringResource(R.string.perm_battery), stringResource(R.string.perm_battery_desc), battery) {
                runCatching { ctx.startActivity(Permissions.batteryIntent(ctx)) }
            }
            if (AutoStart.needed) {
                val autoDone = refresh.let { AutoStart.markedDone(ctx) }
                PermissionRow(stringResource(R.string.perm_autostart), stringResource(R.string.perm_autostart_desc), autoDone) {
                    AutoStart.markDone(ctx)
                    AutoStart.open(ctx)
                }
            }
        }

        SectionCard(stringResource(R.string.step_pair)) {
            Text(stringResource(R.string.pair_desc), style = MaterialTheme.typography.bodyMedium)
            Surface(
                shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.pair_code), style = MaterialTheme.typography.labelLarge)
                    Text(
                        code.chunked(3).joinToString(" "), fontSize = 40.sp, fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace, letterSpacing = 4.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        // Always left-to-right, even when the phone is in Arabic (otherwise "838 150" shows as "150 838").
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.linked_parents, parents), modifier = Modifier.weight(1f))
                TextButton(onClick = { Prefs.pairCode = Crypto.code6(); code = Prefs.pairCode }) {
                    Text(stringResource(R.string.pair_new_code))
                }
            }
        }

        SectionCard(stringResource(R.string.step_home)) {
            val homeOn = refresh.let { HomeMode.isOn(ctx) && HomeMode.isDefault(ctx) }
            Text(stringResource(R.string.home_desc), style = MaterialTheme.typography.bodyMedium)
            if (homeOn) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_active), modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        HomeMode.disable(ctx); refresh++
                        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) }
                    }) { Text(stringResource(R.string.home_turn_off)) }
                }
            } else {
                Text(stringResource(R.string.home_how), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = {
                    val i = HomeMode.enable(ctx)
                    if (i != null) runCatching { homeLauncher.launch(i) }.onFailure {
                        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) }
                    }
                    refresh++
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_turn_on)) }
            }
        }

        SectionCard(stringResource(R.string.step_owner)) {
            if (owner) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.owner_active))
                }
            } else {
                Text(stringResource(R.string.owner_inactive_desc), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.owner_steps), style = MaterialTheme.typography.bodySmall)
                val cmd = DeviceOwner.adbCommand(ctx)
                CodeBox(cmd)
                Text(stringResource(R.string.owner_after), style = MaterialTheme.typography.bodySmall)
            }
        }

        SectionCard(stringResource(R.string.step_remote)) {
            Text(stringResource(R.string.remote_desc), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.addresses), style = MaterialTheme.typography.labelLarge)
            addresses.forEach { CodeBox(it) }
        }

        SettingsCard(onLeave = { showLeave = true })
    }

    if (showLeave) AlertDialog(
        onDismissRequest = { showLeave = false },
        title = { Text(stringResource(R.string.leave_confirm_title)) },
        text = { Text(stringResource(R.string.leave_confirm_desc)) },
        confirmButton = {
            TextButton(onClick = {
                showLeave = false
                DeviceOwner.releaseAll(ctx)
                GuardService.stop(ctx)
                Prefs.clearChild()
                ChildSession.unlockedAt = 0
                onLeave()
            }) { Text(stringResource(R.string.confirm), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { showLeave = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The phone stopped Amaan while it was in the background: say when, and how to stop that. */
@Composable
private fun StoppedCard(stops: List<Health.Stop>, alwaysOn: Boolean, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val last = stops.last()
    val fmt = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.stopped_title), fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer)
            Text(stringResource(R.string.stopped_desc, stops.size, fmt.format(java.util.Date(last.at)), last.minutes),
                color = MaterialTheme.colorScheme.onErrorContainer)
            Text(stringResource(if (alwaysOn) R.string.stopped_fix_bg else R.string.stopped_fix_alwayson),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilledTonalButton(onClick = {
                    runCatching {
                        ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + ctx.packageName)))
                    }
                }) { Text(stringResource(R.string.open_app_info)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) }
            }
        }
    }
}

@Composable
private fun StatusBanner(ready: Boolean) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (ready) Icons.Filled.Shield else Icons.Filled.Warning, null,
                tint = if (ready) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(if (ready) R.string.child_protected else R.string.child_not_ready),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = if (ready) Color.White else MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun SettingsCard(onLeave: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(Prefs.deviceName) }
    var newPin by remember { mutableStateOf("") }
    val saved = stringResource(R.string.saved)
    val short = stringResource(R.string.setup_pin_short)
    SectionCard(stringResource(R.string.settings_section)) {
        Text(stringResource(R.string.child_version, app.amaan.family.BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(30) }, singleLine = true,
                label = { Text(stringResource(R.string.device_name)) }, modifier = Modifier.weight(1f)
            )
            Button(enabled = name.isNotBlank() && name != Prefs.deviceName, onClick = {
                Prefs.deviceName = name.trim()
                // restart so the new name is announced on the network
                GuardService.stop(ctx); GuardService.start(ctx)
                Toast.makeText(ctx, saved, Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.save)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PinField(newPin, { newPin = it }, stringResource(R.string.new_pin), Modifier.weight(1f))
            Button(enabled = newPin.isNotEmpty(), onClick = {
                if (newPin.length < 4) Toast.makeText(ctx, short, Toast.LENGTH_SHORT).show()
                else {
                    Prefs.setPin(newPin); newPin = ""
                    Toast.makeText(ctx, saved, Toast.LENGTH_SHORT).show()
                }
            }) { Text(stringResource(R.string.change_pin)) }
        }
        Spacer(Modifier.height(4.dp))
        OutlinedButton(onClick = onLeave, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.leave_child), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun CodeBox(text: String) {
    val ctx = LocalContext.current
    val copied = stringResource(R.string.copied)
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            TextButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("amaan", text))
                Toast.makeText(ctx, copied, Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.copy)) }
        }
    }
}

