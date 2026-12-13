package app.amaan.family.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.amaan.family.R
import app.amaan.family.child.ChildCore
import app.amaan.family.child.GuardService
import app.amaan.family.child.UsageReader
import app.amaan.family.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** The child's home screen: only the apps the parents allow. Blocked apps are simply not here. */
class HomeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        GuardService.start(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {} // home screen: back does nothing
        })
        setContent { AmaanTheme { ChildHome() } }
    }
}

private class HomeApp(val pkg: String, val component: ComponentName, val label: String, val icon: ImageBitmap)

private fun loadApps(ctx: Context): List<HomeApp> {
    val pm = ctx.packageManager
    val blocked = Prefs.rules.blockedApps
    val ignored = UsageReader.ignoredPackages(ctx) // other launchers, system UI
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(i, 0)
        .filter { it.activityInfo.packageName != ctx.packageName }
        .filter { it.activityInfo.packageName !in blocked && it.activityInfo.packageName !in ignored }
        .mapNotNull { ri ->
            runCatching {
                HomeApp(
                    ri.activityInfo.packageName,
                    ComponentName(ri.activityInfo.packageName, ri.activityInfo.name),
                    ri.loadLabel(pm).toString(),
                    ri.loadIcon(pm).toBitmap(144, 144).asImageBitmap(),
                )
            }.getOrNull()
        }
        .distinctBy { it.component }
        .sortedBy { it.label.lowercase() }
}

@Composable
private fun ChildHome() {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<HomeApp>>(emptyList()) }
    var reload by remember { mutableStateOf(0) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LifecycleResumeEffect(Unit) { reload++; onPauseOrDispose {} }
    LaunchedEffect(Unit) {
        var lastBlocked = Prefs.rules.blockedApps
        while (true) { // the parent can block or unblock at any moment
            delay(3_000)
            now = System.currentTimeMillis()
            val b = Prefs.rules.blockedApps
            if (b != lastBlocked) { lastBlocked = b; reload++ }
        }
    }
    LaunchedEffect(reload) { apps = withContext(Dispatchers.IO) { loadApps(ctx) } }

    val remaining = ChildCore.remaining(Prefs.rules, GuardService.usedMinNow)
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF0E4D4A), Color(0xFF1B6E68), Color(0xFF2E8B7F)))
        )
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, start = 8.dp, end = 0.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now)),
                        color = Color.White, fontSize = 52.sp, fontWeight = FontWeight.Light)
                    Text(DateFormat.getDateInstance(DateFormat.FULL).format(Date(now)),
                        color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp)
                    if (remaining >= 0) {
                        Spacer(Modifier.size(10.dp))
                        Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.18f)) {
                            Text(stringResource(R.string.home_remaining, formatMinutes(remaining)),
                                color = Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                        }
                    }
                }
                // Amaan's own settings (behind the parent PIN)
                IconButton(onClick = {
                    ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Icon(Icons.Filled.Shield, stringResource(R.string.app_name), tint = Color.White.copy(alpha = 0.7f)) }
            }
            Spacer(Modifier.size(16.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(apps, key = { it.component.flattenToString() }) { app -> AppCell(app) }
            }
        }
    }
}

@Composable
private fun AppCell(app: HomeApp) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clickable {
            runCatching {
                ctx.startActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.component)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                )
            }
        }.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(app.icon, app.label, Modifier.size(54.dp))
        Spacer(Modifier.size(6.dp))
        Text(app.label, color = Color.White, fontSize = 12.sp, maxLines = 2, textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis, lineHeight = 14.sp)
    }
}

@Suppress("unused") private val keep = PackageManager.MATCH_DEFAULT_ONLY
