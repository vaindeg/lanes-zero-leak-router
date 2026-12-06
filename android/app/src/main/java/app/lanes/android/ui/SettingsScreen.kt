package app.lanes.android.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lanes.android.R
import app.lanes.android.engine.PlanStore
import app.lanes.android.update.Updater

/** Settings: the kill switch (toggle, asks before going off), automatic updates, the system VPN page, about. */
@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val s by PlanStore.saved.collectAsState()
    val phase by Updater.phase.collectAsState()
    val version = remember(ctx) { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }
    ScreenColumn {
        SectionCaption(stringResource(R.string.kill_switch))
        ListCard(listOf(
            { ListRow(stringResource(R.string.kill_switch), lead = { Icon(Icons.Outlined.Lock, null, tint = if (s.killSwitch) Lanes.accent else Lanes.warning, modifier = Modifier.size(22.dp)) },
                trail = { KillSwitchToggle(s.killSwitch) { v -> PlanStore.update { it.copy(killSwitch = v) } } }) },
            { ListRow(stringResource(R.string.open_vpn_settings), stringResource(R.string.ks_system),
                onClick = { ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) },
                lead = { Icon(Icons.Outlined.SettingsEthernet, null, tint = Lanes.text2, modifier = Modifier.size(22.dp)) }) },
        ))
        SectionCaption(stringResource(R.string.auto_update))
        val status = when (val p = phase) {
            Updater.Phase.UpToDate -> stringResource(R.string.up_to_date)
            is Updater.Phase.Available -> stringResource(R.string.update_available, p.r.version)
            is Updater.Phase.Downloading -> stringResource(R.string.updating)
            Updater.Phase.Checking -> stringResource(R.string.loading)
            is Updater.Phase.Failed -> stringResource(R.string.update_failed, p.why)
            Updater.Phase.Idle -> stringResource(R.string.version, version)
        }
        ListCard(listOf(
            { ListRow(stringResource(R.string.auto_update), stringResource(R.string.auto_update_note),
                lead = { Icon(Icons.Outlined.SystemUpdate, null, tint = Lanes.text2, modifier = Modifier.size(22.dp)) },
                trail = { LanesSwitch(s.autoUpdate) { v -> PlanStore.update { it.copy(autoUpdate = v) } } }) },
            { ListRow(stringResource(R.string.version, version), status,
                trail = {
                    val p = phase
                    if (p is Updater.Phase.Available && !s.autoUpdate) SmallButton(stringResource(R.string.update_now)) { Updater.download(ctx, p.r) }
                    else SmallButton(stringResource(R.string.check_updates)) { Updater.check(ctx, install = s.autoUpdate, force = true) }
                }) },
        ))
        SectionCaption(stringResource(R.string.about))
        ListCard(listOf {
            ListRow(stringResource(R.string.source_code), "github.com/${Updater.REPO}",
                onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${Updater.REPO}"))) },
                lead = { Icon(Icons.Outlined.Code, null, tint = Lanes.text2, modifier = Modifier.size(22.dp)) })
        })
        Gap(16)
    }
}
