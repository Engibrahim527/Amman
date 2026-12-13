package app.amaan.family.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.amaan.family.R
import app.amaan.family.child.GuardService
import app.amaan.family.core.Prefs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        GuardService.start(this)
        setContent { AmaanTheme { Surface(Modifier.fillMaxSize()) { AppRoot() } } }
    }

    override fun onResume() {
        super.onResume()
        // On the child's phone Amaan doesn't appear in "recent apps", so it can't be swiped away and killed.
        val child = Prefs.role == Prefs.ROLE_CHILD
        runCatching {
            getSystemService(android.app.ActivityManager::class.java).appTasks
                .forEach { it.setExcludeFromRecents(child) }
        }
    }
}

@Composable
fun AppRoot() {
    var role by rememberSaveable { mutableStateOf(if (Prefs.childSetupDone || Prefs.role == Prefs.ROLE_PARENT) Prefs.role else null) }
    var settingUpChild by rememberSaveable { mutableStateOf(false) }
    when {
        role == Prefs.ROLE_PARENT -> ParentRoot(onExit = { Prefs.role = null; role = null })
        role == Prefs.ROLE_CHILD -> ChildRoot(onExit = { role = null })
        settingUpChild -> ChildSetupScreen(
            onBack = { settingUpChild = false },
            onDone = { settingUpChild = false; role = Prefs.ROLE_CHILD },
        )
        else -> WelcomeScreen(
            onParent = { Prefs.role = Prefs.ROLE_PARENT; role = Prefs.ROLE_PARENT },
            onChild = { settingUpChild = true },
        )
    }
}

@Composable
fun WelcomeScreen(onParent: () -> Unit, onChild: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier.size(88.dp).padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxSize()) {}
            Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(
            stringResource(R.string.tagline), style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(36.dp))
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        RoleCard(Icons.Filled.FamilyRestroom, stringResource(R.string.role_parent), stringResource(R.string.role_parent_desc), onParent)
        Spacer(Modifier.height(12.dp))
        RoleCard(Icons.Filled.ChildCare, stringResource(R.string.role_child), stringResource(R.string.role_child_desc), onChild)
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.welcome_note), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RoleCard(icon: ImageVector, title: String, desc: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}
