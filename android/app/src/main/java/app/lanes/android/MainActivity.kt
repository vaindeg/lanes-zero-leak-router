package app.lanes.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import app.lanes.android.ui.LanesIcons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lanes.android.ui.HomeScreen
import app.lanes.android.ui.Lanes
import app.lanes.android.ui.LanesTheme
import app.lanes.android.ui.Oswald
import app.lanes.android.ui.LanesTabBar
import app.lanes.android.ui.TabSpec

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Light status and navigation icons: Lanes is always dark.
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        app.lanes.android.engine.PlanStore.init(this)
        setContent { LanesTheme { LanesApp() } }
    }

    override fun onResume() {
        super.onResume()
        // Automatic updates: checked when Lanes opens, at most every 6 hours.
        val s = app.lanes.android.engine.PlanStore.saved.value
        if (s.autoUpdate) app.lanes.android.update.Updater.check(this, install = true)
    }
}

private enum class Tab(val label: Int, val icon: app.lanes.android.ui.LineIcon) {
    Home(R.string.tab_home, LanesIcons.Grid),
    Apps(R.string.tab_apps, LanesIcons.Stack),
    Sites(R.string.tab_sites, LanesIcons.Globe),
    Servers(R.string.tab_servers, LanesIcons.ServerRack),
    Settings(R.string.tab_settings, LanesIcons.Gear),
}

/** The macOS tab bar, at the bottom on every device (phones, foldables, tablets): the owner's rule. */
@Composable
private fun LanesApp() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = Tab.entries.map { TabSpec(stringResource(it.label), it.icon) }
    Column(Modifier.fillMaxSize().background(Lanes.bg)) {
        Row(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("LANES", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = Oswald), color = Lanes.text)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (Tab.entries[tab]) {
                Tab.Home -> HomeScreen()
                Tab.Apps -> app.lanes.android.ui.AppsScreen()
                Tab.Sites -> app.lanes.android.ui.SitesScreen()
                Tab.Servers -> app.lanes.android.ui.ServersScreen()
                Tab.Settings -> app.lanes.android.ui.SettingsScreen()
            }
        }
        LanesTabBar(tabs, tab) { tab = it }
    }
}

@Composable
private fun Soon() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.soon), color = Lanes.text2, style = MaterialTheme.typography.bodyMedium)
    }
}
