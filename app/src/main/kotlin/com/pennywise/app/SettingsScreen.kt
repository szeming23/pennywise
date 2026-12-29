package com.pennywise.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.pennywise.core.Csv
import com.pennywise.core.Direction
import com.pennywise.core.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class InstalledApp(val pkg: String, val name: String, val suggested: Boolean)

private val LIKELY = Regex(
    """\b(dbs|posb|digibank|paylah!?|ocbc|uob|tmrw|citi\w*|hsbc|maybank|sc mobile|standard chartered|cimb|trust|gxs|maribank|""" +
        """amex|grab|paypal|wise|revolut|youtrip|google wallet|google pay|wallet|dash|shopee\w*|gmail|outlook|mail)\b""",
    RegexOption.IGNORE_CASE,
)

private fun installedApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        .distinctBy { it.first }
        .filter { it.first != context.packageName }
        .map { (pkg, name) -> InstalledApp(pkg, name, LIKELY.containsMatchIn(name)) }
        .sortedWith(compareByDescending<InstalledApp> { it.suggested }.thenBy { it.name.lowercase() })
}

private fun hasAccess(context: Context): Boolean {
    val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
    return enabled.split(':').any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
}

/** Re-checked whenever the app comes back to the front, for instance from system settings. */
@Composable
fun rememberNotificationAccess(): Boolean {
    val context = LocalContext.current
    var access by remember { mutableStateOf(hasAccess(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = hasAccess(context) }
    return access
}

@Composable
fun SettingsScreen(ledger: Ledger, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val access = rememberNotificationAccess()
    val tracked by ledger.watch(emptySet()) { tracked() }
    val apps by produceState(emptyList<InstalledApp>()) { value = withContext(Dispatchers.IO) { installedApps(context) } }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmErase by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(toCsv(ledger.everything())) }
                }.fold({ "Exported." }, { "Export failed. Try another folder." })
            }
        }
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            Text("Notification access", style = MaterialTheme.typography.titleMedium)
            Text(if (access) "On. Only the apps you choose below are read." else "Off. Nothing is captured.")
            OutlinedButton({ context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                Text(if (access) "Manage access" else "Turn on access")
            }
            Spacer(Modifier.height(16.dp))
            Text("Apps to read", style = MaterialTheme.typography.titleMedium)
            Text("For email apps, only messages from known banks and wallets are read.")
        }
        items(apps.filter { showAll || it.suggested || it.pkg in tracked }, key = { it.pkg }) { app ->
            val on = app.pkg in tracked
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(on, role = Role.Switch) { value -> scope.launch(Dispatchers.IO) { ledger.setTracked(app.pkg, value) } }
                    .padding(vertical = 8.dp),
                Arrangement.SpaceBetween, Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(app.name)
                    if (AlertListener.kindOf(app.pkg) == SourceKind.EMAIL) Text("Email", style = MaterialTheme.typography.bodySmall)
                }
                Switch(on, onCheckedChange = null)
            }
        }
        item {
            TextButton({ showAll = !showAll }) { Text(if (showAll) "Show fewer apps" else "Show all apps") }
            Spacer(Modifier.height(16.dp))
            Text("Your data", style = MaterialTheme.typography.titleMedium)
            Text("Stored only on this phone and not backed up. Export a copy now and then.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ export.launch("pennywise.csv") }) { Text("Export CSV") }
                TextButton({ confirmErase = true }) { Text("Erase everything", color = MaterialTheme.colorScheme.error) }
            }
            message?.let { Text(it) }
        }
    }
    if (confirmErase) AlertDialog(
        onDismissRequest = { confirmErase = false },
        title = { Text("Erase everything?") },
        text = { Text("All transactions, reviews and learned categories will be deleted. This can't be undone.") },
        confirmButton = {
            TextButton({
                confirmErase = false
                scope.launch(Dispatchers.IO) { ledger.eraseAll() }
            }) { Text("Erase", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ confirmErase = false }) { Text("Cancel") } },
    )
}

private fun toCsv(txs: List<Tx>) = buildString {
    append(Csv.row("Date", "Type", "Name", "Category", "Currency", "Amount"))
    txs.forEach {
        val type = when (it.direction) {
            Direction.OUT -> "Spent"
            Direction.IN -> "Received"
            Direction.TRANSFER -> "Own transfer"
        }
        append(Csv.row(it.at.toDate().toString(), type, it.counterparty.orEmpty(), it.category, it.money.currency, it.money.plain()))
    }
}
