package app.lanes.android.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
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
import app.lanes.android.engine.SiteGroup
import app.lanes.android.engine.Target

/**
 * Web: the macOS site groups (same presets, same domains) and the user's own sites. A group without a rule follows
 * the main route; picking a route adds the group, «Main route» removes it.
 */
@Composable
fun SitesScreen() {
    val ctx = LocalContext.current
    val s by PlanStore.saved.collectAsState()
    val presets = remember { PlanStore.presets(ctx) }
    var editing by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var domain by remember { mutableStateOf("") }
    ScreenColumn {
        SectionCaption(stringResource(R.string.site_groups))
        val own = s.sites.filter { g -> presets.none { it.name == g.name } }
        val rows = presets.map { p -> Triple(p.name, p.domains, s.sites.firstOrNull { it.name == p.name }?.target) } +
            own.map { g -> Triple(g.name, g.domains, g.target) }
        ListCard(rows.map { (name, domains, target) ->
            @Composable {
                ListRow(name, stringResource(R.string.domains_n, domains.size), onClick = { editing = name to domains },
                    lead = { LetterTile(name, if (target == null) Lanes.text2 else targetColor(target)) },
                    trail = { RouteTag(target, s.exits) })
            }
        })
        SectionCaption(stringResource(R.string.add))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                domain, { domain = it }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("example.com", color = Lanes.text2) }, shape = Lanes.smallShape,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Lanes.accent, unfocusedBorderColor = Lanes.lineStrong,
                    focusedContainerColor = Lanes.field, unfocusedContainerColor = Lanes.field, cursorColor = Lanes.accent,
                    focusedTextColor = Lanes.text, unfocusedTextColor = Lanes.text),
            )
            Spacer(Modifier.width(8.dp))
            SmallButton(stringResource(R.string.add)) {
                val d = cleanDomain(domain)
                if (d != null) {
                    PlanStore.update { st -> if (st.sites.any { it.name == d }) st else st.copy(sites = st.sites + SiteGroup(d, listOf(d), Target.Auto)) }
                    domain = ""
                }
            }
        }
        Gap(16)
    }
    editing?.let { (name, domains) ->
        RouteSheet(name, s.sites.firstOrNull { it.name == name }?.target, s.exits, allowMain = true,
            onPick = { t ->
                PlanStore.update { st ->
                    val rest = st.sites.filterNot { it.name == name }
                    st.copy(sites = if (t == null) rest else rest + SiteGroup(name, domains, t))
                }
                editing = null
            }, onDismiss = { editing = null })
    }
}

/** "https://www.Example.com/path" → "example.com"; null if it is not a domain. */
fun cleanDomain(input: String): String? {
    val d = input.trim().lowercase().substringAfter("://").substringBefore("/").substringBefore("?").removePrefix("www.").removePrefix("*.")
    val ascii = runCatching { java.net.IDN.toASCII(d) }.getOrNull()?.lowercase() ?: return null
    return ascii.takeIf { it.contains('.') && it.all { c -> c.isLetterOrDigit() || c == '.' || c == '-' } && !it.startsWith('.') && !it.endsWith('.') }
}
