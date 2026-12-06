package app.lanes.android.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.lanes.android.R
import app.lanes.android.engine.PlanStore
import app.lanes.android.engine.Target
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledApp(val pkg: String, val label: String, val icon: ImageBitmap?)

/** Apps with a launcher icon, without Lanes itself, by name. */
fun installedApps(ctx: Context): List<InstalledApp> {
    val pm = ctx.packageManager
    val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val list = if (android.os.Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(launch, PackageManager.ResolveInfoFlags.of(0))
               else @Suppress("DEPRECATION") pm.queryIntentActivities(launch, 0)
    return list.map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }.filter { it.packageName != ctx.packageName }
        .map { ai ->
            InstalledApp(ai.packageName, pm.getApplicationLabel(ai).toString(),
                runCatching { pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap() }.getOrNull())
        }.sortedBy { it.label.lowercase() }
}

/** Apps: «All other apps» (the main route), then each app with its route. Tap a row for the route sheet. */
@Composable
fun AppsScreen() {
    val ctx = LocalContext.current
    val s by PlanStore.saved.collectAsState()
    val apps by produceState<List<InstalledApp>?>(null) { value = withContext(Dispatchers.IO) { installedApps(ctx) } }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<InstalledApp?>(null) }
    var editMain by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Lanes.text2) },
            placeholder = { Text(stringResource(R.string.search), color = Lanes.text2) },
            shape = Lanes.smallShape,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Lanes.accent, unfocusedBorderColor = Lanes.lineStrong,
                focusedContainerColor = Lanes.field, unfocusedContainerColor = Lanes.field, cursorColor = Lanes.accent,
                focusedTextColor = Lanes.text, unfocusedTextColor = Lanes.text),
        )
        ListCard(listOf {
            ListRow(stringResource(R.string.all_other_apps), onClick = { editMain = true },
                lead = { Icon(Icons.Outlined.MoreHoriz, null, tint = Lanes.text2, modifier = Modifier.size(24.dp)) },
                trail = { RouteTag(s.effectiveMain, s.exits) })
        })
        Gap(10)
        val list = apps
        if (list == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.loading), color = Lanes.text2) }
        } else {
            val q = query.trim().lowercase()
            // Apps with a rule first, then the rest; each group by name.
            val shown = list.filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.contains(q) }
                .sortedBy { if (s.apps.containsKey(it.pkg)) 0 else 1 }
            LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(bottom = 8.dp)) {
                items(shown, key = { it.pkg }) { a ->
                    val idx = shown.indexOf(a)
                    if (idx > 0) HorizontalDivider(Modifier.padding(start = 64.dp), thickness = 1.dp, color = Lanes.line)
                    ListRow(a.label, a.pkg, onClick = { editing = a },
                        lead = { a.icon?.let { Image(it, null, Modifier.size(36.dp)) } ?: LetterTile(a.label) },
                        trail = { RouteTag(s.apps[a.pkg], s.exits) })
                }
            }
        }
    }
    editing?.let { a ->
        RouteSheet(a.label, s.apps[a.pkg], s.exits, allowMain = true, onPick = { t -> setAppRoute(a.pkg, t); editing = null }, onDismiss = { editing = null })
    }
    if (editMain) RouteSheet(stringResource(R.string.all_other_apps), s.main, s.exits, allowMain = false,
        onPick = { t -> if (t != null) PlanStore.update { it.copy(main = t) }; editMain = false }, onDismiss = { editMain = false })
}

private fun setAppRoute(pkg: String, t: Target?) = PlanStore.update { s ->
    s.copy(apps = if (t == null) s.apps - pkg else s.apps + (pkg to t))
}
