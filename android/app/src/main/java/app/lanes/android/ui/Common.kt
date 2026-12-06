package app.lanes.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lanes.android.R
import app.lanes.android.engine.Exit
import app.lanes.android.engine.Target

/** A list card: rows with hairlines between them, never under the last one. */
@Composable
fun ListCard(rows: List<@Composable () -> Unit>) {
    Column(
        Modifier.fillMaxWidth().background(Lanes.panel, Lanes.cardShape).border(1.dp, Lanes.line, Lanes.cardShape),
    ) {
        rows.forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 1.dp, color = Lanes.line)
            r()
        }
    }
}

/** One row: optional leading slot, title and subtitle, trailing slot. 56 dp at least. */
@Composable
fun ListRow(
    title: String, sub: String? = null, onClick: (() -> Unit)? = null,
    lead: (@Composable () -> Unit)? = null, trail: (@Composable () -> Unit)? = null, inset: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).let { if (onClick != null) it.clickable(onClick = onClick) else it }
            
            .padding(horizontal = if (inset) 16.dp else 0.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (lead != null) { lead(); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Lanes.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = Lanes.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trail != null) { Spacer(Modifier.width(8.dp)); trail() }
    }
}

@Composable
fun SectionCaption(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = CapsStyle, color = Lanes.text2, modifier = modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp))
}

/** A screen body that scrolls, with the usual side padding. */
@Composable
fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
    )
}

fun targetIcon(t: Target?): ImageVector = when (t) {
    null -> Icons.Outlined.Public
    Target.Auto -> Icons.Outlined.Bolt
    Target.Direct -> Icons.Outlined.Home
    Target.Block -> Icons.Outlined.Block
    is Target.Via -> Icons.Outlined.Public
}

fun targetColor(t: Target?): Color = when (t) {
    Target.Block -> Lanes.danger
    Target.Direct -> Lanes.text2
    null -> Lanes.text2
    else -> Lanes.accent
}

@Composable
fun targetName(t: Target?, exits: List<Exit>): String = when (t) {
    null -> stringResource(R.string.route_main)
    Target.Auto -> stringResource(R.string.route_auto)
    Target.Direct -> stringResource(R.string.route_direct)
    Target.Block -> stringResource(R.string.route_block)
    is Target.Via -> exits.firstOrNull { it.id == t.exitId }?.name?.ifBlank { null } ?: t.exitId
}

/** The route of a row: a small tag cut like the CHECK button (radius 5), never a capsule. */
@Composable
fun RouteTag(t: Target?, exits: List<Exit>) {
    val c = targetColor(t)
    Row(
        Modifier.background(c.copy(alpha = 0.06f), Lanes.smallShape).border(1.dp, c.copy(alpha = 0.35f), Lanes.smallShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(targetIcon(t), null, tint = c, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(targetName(t, exits), style = MaterialTheme.typography.labelMedium, color = c, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
    }
}

/**
 * The route sheet: main route (for apps and sites: follow the main route), Auto, Direct, Block, then each server.
 * [allowMain] adds the «Main route» choice, which means "no own rule" (null).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteSheet(title: String, current: Target?, exits: List<Exit>, allowMain: Boolean, onPick: (Target?) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Lanes.panel) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Lanes.text, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            val options = buildList<Target?> {
                if (allowMain) add(null)
                if (exits.isNotEmpty()) add(Target.Auto)
                add(Target.Direct); add(Target.Block)
                exits.forEach { add(Target.Via(it.id)) }
            }
            options.forEach { t ->
                val on = t == current
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onPick(t) }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(targetIcon(t), null, tint = targetColor(t), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(targetName(t, exits), style = MaterialTheme.typography.bodyLarge, color = Lanes.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (t is Target.Via) Text(maskHost(t.exitId), style = MaterialTheme.typography.bodySmall, color = Lanes.text2)
                    }
                    if (on) Icon(Icons.Outlined.Check, null, tint = Lanes.accent, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** Shows the port and the server's first label only: addresses stay off screenshots. */
fun maskHost(id: String): String {
    val host = id.substringBeforeLast(":")
    val port = id.substringAfterLast(":", "")
    val shown = host.substringBefore(".") + ".…"
    return if (port.isEmpty()) shown else "$shown:$port"
}

@Composable
fun LanesSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked, onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Lanes.onAccent, checkedTrackColor = Lanes.accent,
            uncheckedThumbColor = Lanes.text2, uncheckedTrackColor = Lanes.field, uncheckedBorderColor = Lanes.lineStrong,
        ),
    )
}

/**
 * The kill switch toggle. Turning it off always asks first, with the warning that the real IP can leak
 * (the owner's rule for every device).
 */
@Composable
fun KillSwitchToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    var ask by remember { mutableStateOf(false) }
    LanesSwitch(on) { v -> if (v) onChange(true) else ask = true }
    if (ask) KillSwitchWarning(onKeep = { ask = false }, onOff = { ask = false; onChange(false) })
}

@Composable
fun KillSwitchWarning(onKeep: () -> Unit, onOff: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        containerColor = Lanes.panel,
        icon = { Icon(Icons.Outlined.WarningAmber, null, tint = Lanes.warning) },
        title = { Text(stringResource(R.string.ks_title), color = Lanes.text) },
        text = { Text(stringResource(R.string.ks_body), color = Lanes.text2) },
        confirmButton = { TextButton(onClick = onKeep) { Text(stringResource(R.string.ks_keep), color = Lanes.accent) } },
        dismissButton = { TextButton(onClick = onOff) { Text(stringResource(R.string.ks_off), color = Lanes.danger) } },
    )
}

/** A letter tile (radius 5) for apps and sites without an icon. */
@Composable
fun LetterTile(text: String, color: Color = Lanes.accent) {
    Box(Modifier.size(36.dp).background(color.copy(alpha = 0.12f), Lanes.smallShape), contentAlignment = Alignment.Center) {
        Text(text.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = color)
    }
}

@Composable
fun Gap(h: Int = 8) = Spacer(Modifier.height(h.dp))
