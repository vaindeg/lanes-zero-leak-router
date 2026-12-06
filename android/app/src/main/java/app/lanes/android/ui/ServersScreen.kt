package app.lanes.android.ui

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lanes.android.R
import app.lanes.android.engine.PlanStore
import app.lanes.android.engine.ShareLink

/** VPN: the main route, subscriptions with Refresh, the servers, Add a server. */
@Composable
fun ServersScreen() {
    val s by PlanStore.saved.collectAsState()
    val busy by PlanStore.busy.collectAsState()
    var pickMain by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    ScreenColumn {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Lanes.accent, trackColor = Lanes.line)
        SectionCaption(stringResource(R.string.route_main))
        ListCard(listOf {
            ListRow(stringResource(R.string.route_main), onClick = { pickMain = true },
                lead = { Icon(targetIcon(s.effectiveMain), null, tint = targetColor(s.effectiveMain), modifier = Modifier.size(22.dp)) },
                trail = { RouteTag(s.effectiveMain, s.exits) })
        })
        for (sub in s.subs) {
            val n = ShareLink.parseSubscription(sub.body).size
            SectionCaption(sub.name.ifBlank { stringResource(R.string.subscription) } + "  ·  $n")
            ListCard(buildList {
                add {
                    ListRow(
                        sub.error?.let { stringResource(R.string.add_failed, it) } ?: stringResource(R.string.servers_n, n),
                        lead = { Icon(Icons.Outlined.Link, null, tint = if (sub.error != null) Lanes.warning else Lanes.text2, modifier = Modifier.size(20.dp)) },
                        trail = {
                            Row {
                                IconButton({ PlanStore.refresh(sub.id) }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.refresh), tint = Lanes.accent) }
                                IconButton({ PlanStore.remove(sub.id) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.remove), tint = Lanes.text2) }
                            }
                        },
                    )
                }
                ShareLink.parseSubscription(sub.body).forEach { e ->
                    add { ListRow(e.name.ifBlank { e.id }, maskHost(e.id) + "  ·  " + e.outbound.optString("type"),
                        lead = { Icon(Icons.Outlined.Dns, null, tint = Lanes.text2, modifier = Modifier.size(20.dp)) }) }
                }
            })
        }
        val manual = ShareLink.parseSubscription(s.manual)
        if (manual.isNotEmpty()) {
            SectionCaption(stringResource(R.string.manual_links) + "  ·  ${manual.size}")
            ListCard(manual.map { e ->
                @Composable {
                    ListRow(e.name.ifBlank { e.id }, maskHost(e.id) + "  ·  " + e.outbound.optString("type"),
                        lead = { Icon(Icons.Outlined.Dns, null, tint = Lanes.text2, modifier = Modifier.size(20.dp)) },
                        trail = {
                            IconButton({
                                PlanStore.update { st -> st.copy(manual = st.manual.lines().filter { l -> ShareLink.parse(l)?.id != e.id }.joinToString("\n")) }
                            }) { Icon(Icons.Outlined.Delete, stringResource(R.string.remove), tint = Lanes.text2) }
                        })
                }
            })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(stringResource(R.string.add_server)) { adding = true }
            if (s.subs.isNotEmpty()) SmallButton(stringResource(R.string.refresh)) {
                PlanStore.refreshAll { e -> if (e != null) toast(ctx, ctx.getString(R.string.add_failed, e)) }
            }
        }
        Gap(16)
    }
    if (pickMain) RouteSheet(stringResource(R.string.route_main), s.main, s.exits, allowMain = false,
        onPick = { t -> if (t != null) PlanStore.update { it.copy(main = t) }; pickMain = false }, onDismiss = { pickMain = false })
    if (adding) AddServerSheet { adding = false }
}

/** Subscription link, or one or more server links pasted at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddServerSheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Lanes.panel) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.add_server), style = MaterialTheme.typography.titleMedium, color = Lanes.text)
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 110.dp),
                placeholder = { Text(stringResource(R.string.add_hint), color = Lanes.text2) },
                shape = Lanes.smallShape,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Lanes.accent, unfocusedBorderColor = Lanes.lineStrong,
                    focusedContainerColor = Lanes.field, unfocusedContainerColor = Lanes.field, cursorColor = Lanes.accent),
                textStyle = MaterialTheme.typography.bodySmall.copy(color = Lanes.text),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallButton(stringResource(R.string.paste), Lanes.text2) {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { text = it }
                }
            }
            Button(
                onClick = {
                    PlanStore.add(text) { e ->
                        if (e != null) toast(ctx, if (e == "nothing") ctx.getString(R.string.nothing_found) else ctx.getString(R.string.add_failed, e))
                    }
                    onClose()
                },
                enabled = text.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = Lanes.smallShape,
                colors = ButtonDefaults.buttonColors(containerColor = Lanes.accent, contentColor = Lanes.onAccent),
            ) { Text(stringResource(R.string.add).uppercase(), style = CapsStyle) }
            Gap(8)
        }
    }
}

fun toast(ctx: Context, text: String) {
    android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() }
}
