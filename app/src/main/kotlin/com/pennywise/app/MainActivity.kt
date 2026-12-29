package com.pennywise.app

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Hide balances in the recent-apps preview.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        val ledger = Ledger.get(this)
        thread { ledger.purge() }
        setContent { PennywiseTheme { App(ledger) } }
    }
}

@Composable
private fun PennywiseTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFF8AD6BD))
        else -> lightColorScheme(primary = Color(0xFF1B5E4B))
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** Runs [load] in the background, and again whenever the ledger or a [key] changes. */
@Composable
fun <T> Ledger.watch(initial: T, vararg key: Any?, load: Ledger.() -> T): State<T> {
    val version by version.collectAsState()
    return produceState(initial, version, *key) { value = withContext(Dispatchers.IO) { load() } }
}

private enum class Tab(val label: String, val icon: Int) {
    HOME("Transactions", R.drawable.ic_list),
    REVIEW("Review", R.drawable.ic_review),
    SETTINGS("Settings", R.drawable.ic_settings),
}

@Composable
private fun App(ledger: Ledger) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val reviews by ledger.watch(emptyList()) { reviews() }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        label = { Text(item.label) },
                        icon = {
                            BadgedBox(badge = {
                                if (item == Tab.REVIEW && reviews.isNotEmpty()) Badge { Text("${reviews.size}") }
                            }) { Icon(painterResource(item.icon), contentDescription = null) }
                        },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
            Tab.HOME -> HomeScreen(ledger, modifier, openSettings = { tab = Tab.SETTINGS })
            Tab.REVIEW -> ReviewScreen(ledger, reviews, modifier)
            Tab.SETTINGS -> SettingsScreen(ledger, modifier)
        }
    }
}
