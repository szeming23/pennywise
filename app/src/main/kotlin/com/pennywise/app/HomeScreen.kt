package com.pennywise.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pennywise.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

const val HOME_CURRENCY = "SGD"
private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy")
private val dayFormat = DateTimeFormatter.ofPattern("EEE, d MMM")

fun Long.toDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()
private fun YearMonth.startMillis() = atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

@Composable
fun HomeScreen(ledger: Ledger, modifier: Modifier, openSettings: () -> Unit) {
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val month = YearMonth.now().plusMonths(offset.toLong())
    val txs by ledger.watch(emptyList(), month) { between(month.startMillis(), month.plusMonths(1).startMillis()) }
    val tracked by ledger.watch<Set<String>?>(null) { tracked() }
    val access = rememberNotificationAccess()
    var editing by remember { mutableStateOf<Tx?>(null) }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        if (!access || tracked?.isEmpty() == true) item {
            Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Automatic capture is off", style = MaterialTheme.typography.titleMedium)
                    Text(if (!access) "Turn on notification access to start." else "Choose which apps to read.")
                    TextButton(openSettings) { Text("Set up") }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton({ offset-- }) { Text("Earlier") }
                Text(month.format(monthFormat), style = MaterialTheme.typography.titleMedium)
                TextButton({ offset++ }, enabled = offset < 0) { Text("Later") }
            }
        }
        item { Summary(txs) }
        item {
            OutlinedButton(
                onClick = {
                    editing = Tx(
                        at = System.currentTimeMillis(), source = Ledger.MANUAL, rawText = "",
                        money = Money(0, HOME_CURRENCY), direction = Direction.OUT, counterparty = null, category = Categories.OTHER,
                    )
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            ) { Text("Add a cash payment") }
        }
        if (txs.isEmpty()) item {
            Text("Nothing recorded this month.", Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        txs.groupBy { it.at.toDate() }.forEach { (day, list) ->
            item(key = "day-$day") {
                Text(day.format(dayFormat), Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
            }
            items(list, key = { it.id }) { TxRow(it) { editing = it } }
        }
    }
    editing?.let { EditDialog(ledger, it, onClose = { editing = null }) }
}

@Composable
private fun Summary(txs: List<Tx>) {
    val out = txs.filter { it.direction == Direction.OUT }
    val home = out.filter { it.money.currency == HOME_CURRENCY }
    val spent = home.sumOf { it.money.minor }
    val received = txs.filter { it.direction == Direction.IN && it.money.currency == HOME_CURRENCY }.sumOf { it.money.minor }
    // Foreign amounts are listed separately: converting them would need live exchange rates.
    val foreign = out.filter { it.money.currency != HOME_CURRENCY }.groupBy { it.money.currency }
        .map { (currency, list) -> Money(list.sumOf { it.money.minor }, currency).display() }
    val categories = home.groupBy { it.category }.mapValues { (_, list) -> list.sumOf { it.money.minor } }
        .entries.sortedByDescending { it.value }

    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text("Spent", style = MaterialTheme.typography.labelLarge)
        Text(Money(spent, HOME_CURRENCY).display(), style = MaterialTheme.typography.displaySmall)
        if (foreign.isNotEmpty()) Text("plus " + foreign.joinToString())
        Text("Received ${Money(received, HOME_CURRENCY).display()}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        categories.forEach { (name, minor) ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
                Text(name, style = MaterialTheme.typography.bodyMedium)
                Text(Money(minor, HOME_CURRENCY).display(), style = MaterialTheme.typography.bodyMedium)
            }
            LinearProgressIndicator(progress = { minor.toFloat() / spent }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
        }
    }
}

@Composable
private fun TxRow(tx: Tx, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(tx.counterparty ?: "Unknown", maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tx.category, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val incoming = tx.direction == Direction.IN
        Text(
            (if (incoming) "+" else "") + tx.money.display(),
            fontWeight = FontWeight.Medium,
            color = when (tx.direction) {
                Direction.IN -> MaterialTheme.colorScheme.primary
                Direction.OUT -> MaterialTheme.colorScheme.onSurface
                Direction.TRANSFER -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}
