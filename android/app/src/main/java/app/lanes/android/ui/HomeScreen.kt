package app.lanes.android.ui

import app.lanes.android.engine.LanesVpnService.State as S
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.runtime.collectAsState

import androidx.compose.foundation.clickable

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lanes.android.R

/**
 * Home: the power button, the status and two cards. Phones get one column with the button in thumb reach;
 * wide windows (tablets, unfolded foldables, landscape) put the button left and the cards right.
 */
@Composable
fun HomeScreen() {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        if (w >= 720.dp) {
            Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) { PowerBlock(200.dp) }
                Column(
                    Modifier.weight(1f).widthIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { Cards() }
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Spacer(Modifier.height(if (h > 700.dp) 48.dp else 16.dp))
                PowerBlock(if (w < 360.dp) 140.dp else 168.dp)
                Spacer(Modifier.height(16.dp))
                Cards()
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun PowerBlock(size: Dp) {
    val st by app.lanes.android.engine.LanesVpnService.state.collectAsState()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PowerButton(size, st)
        Spacer(Modifier.height(20.dp))
        val (word, color) = when (st) {
            S.On -> stringResource(R.string.status_on) to Lanes.accent
            S.Connecting -> stringResource(R.string.status_connecting) to Lanes.warning
            S.Failed -> stringResource(R.string.status_failed) to Lanes.danger
            S.Off -> stringResource(R.string.status_off) to Lanes.text2
        }
        Text(word.uppercase(), style = MaterialTheme.typography.displaySmall, color = color)
        Spacer(Modifier.height(6.dp))
        val sub = if (st == S.Failed) app.lanes.android.engine.LanesVpnService.lastError ?: "" else if (st == S.Off && app.lanes.android.engine.PlanStore.saved.collectAsState().value.exits.isEmpty()) stringResource(R.string.no_servers) else ""
        if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = Lanes.warning, textAlign = TextAlign.Center)
    }
}

/** The ring button from the macOS menu bar: asks Android for the VPN once, then starts or stops the tunnel. */
@Composable
private fun PowerButton(size: Dp, st: S) {
    val label = stringResource(R.string.power)
    val ctx = LocalContext.current
    val startTunnel = { app.lanes.android.engine.LanesVpnService.start(ctx, app.lanes.android.engine.EngineConfig.build(app.lanes.android.engine.PlanStore.load(ctx))) }
    val permit = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK) startTunnel()
    }
    val ring = when (st) { S.On -> Lanes.accent; S.Connecting -> Lanes.warning; S.Failed -> Lanes.danger; S.Off -> Lanes.lineStrong }
    Box(
        Modifier.size(size).semantics { contentDescription = label; role = Role.Button }
            .clickable {
                if (st == S.On || st == S.Connecting) app.lanes.android.engine.LanesVpnService.stop(ctx)
                else android.net.VpnService.prepare(ctx)?.let { permit.launch(it) } ?: startTunnel()
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            drawCircle(Lanes.panel, r)
            drawCircle(ring, r - 5.dp.toPx(), style = Stroke(10.dp.toPx()))
            drawCircle(Lanes.line, r * 0.78f, center = Offset(r, r), style = Stroke(1.dp.toPx()))
        }
        Icon(Icons.Outlined.PowerSettingsNew, null, tint = if (st == S.Off) Lanes.text2 else ring, modifier = Modifier.size(size * 0.24f))
    }
}

@Composable
private fun Cards() {
    val saved by app.lanes.android.engine.PlanStore.saved.collectAsState()
    var adding by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var pickMain by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    LanesCard {
        CardTitle(Icons.Outlined.Dns, stringResource(R.string.tab_servers))
        Spacer(Modifier.height(4.dp))
        ListRow(stringResource(R.string.route_main), if (saved.exits.isEmpty()) null else stringResource(R.string.servers_n, saved.exits.size),
            onClick = { pickMain = true },
            lead = { Icon(targetIcon(saved.effectiveMain), null, tint = targetColor(saved.effectiveMain), modifier = Modifier.size(20.dp)) },
            trail = { RouteTag(saved.effectiveMain, saved.exits) }, inset = false)
        if (saved.exits.isEmpty()) SmallButton(stringResource(R.string.add_server)) { adding = true }
    }
    LanesCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Shield, null, tint = if (saved.killSwitch) Lanes.accent else Lanes.warning, modifier = Modifier.size(18.dp))
            Text("  " + stringResource(R.string.kill_switch).uppercase(), style = CapsStyle, color = Lanes.text2, modifier = Modifier.weight(1f))
            KillSwitchToggle(saved.killSwitch) { v -> app.lanes.android.engine.PlanStore.update { it.copy(killSwitch = v) } }
        }
    }
    if (adding) AddServerSheet { adding = false }
    if (pickMain) RouteSheet(stringResource(R.string.route_main), saved.main, saved.exits, allowMain = false,
        onPick = { t -> if (t != null) app.lanes.android.engine.PlanStore.update { it.copy(main = t) }; pickMain = false },
        onDismiss = { pickMain = false })
}

@Composable
private fun CardTitle(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Lanes.text2, modifier = Modifier.size(16.dp))
        Text("  " + text.uppercase(), style = CapsStyle, color = Lanes.text2)
    }
}
