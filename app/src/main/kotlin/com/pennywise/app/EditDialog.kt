package com.pennywise.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pennywise.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Adds or edits one entry. An amount of zero means it hasn't been filled in yet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditDialog(ledger: Ledger, tx: Tx, reviewId: Long? = null, onClose: () -> Unit) {
    var amount by remember { mutableStateOf(if (tx.money.minor == 0L) "" else tx.money.plain()) }
    var currency by remember { mutableStateOf(tx.money.currency) }
    var name by remember { mutableStateOf(tx.counterparty.orEmpty()) }
    var direction by remember { mutableStateOf(tx.direction) }
    var category by remember { mutableStateOf(tx.category) }
    val scope = rememberCoroutineScope()
    val money = if (Regex("[A-Z]{3}").matches(currency)) Money.parse(amount, currency) else null

    fun run(action: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { action() }
            onClose()
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (tx.id == 0L) "Add transaction" else "Edit transaction") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        currency, { currency = it.uppercase().take(3) }, Modifier.width(88.dp),
                        label = { Text("Currency") }, singleLine = true,
                    )
                    OutlinedTextField(
                        amount, { amount = it }, Modifier.weight(1f), label = { Text("Amount") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                OutlinedTextField(name, { name = it }, label = { Text("Shop or person") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Direction.OUT to "Spent", Direction.IN to "Received", Direction.TRANSFER to "Own transfer").forEach { (value, label) ->
                        FilterChip(direction == value, {
                            if (direction != value) category = Categories.suggest(name.ifBlank { null }, value)
                            direction = value
                        }, { Text(label) })
                    }
                }
                Text("Category", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Categories.all.forEach { FilterChip(category == it, { category = it }, { Text(it) }) }
                }
                if (tx.rawText.isNotEmpty()) {
                    Text("Original alert", style = MaterialTheme.typography.labelLarge)
                    Text(tx.rawText, style = MaterialTheme.typography.bodySmall)
                }
                if (tx.alsoFrom != null) {
                    Text("A second app reported this payment too, so it was counted once.", style = MaterialTheme.typography.bodySmall)
                }
                if (tx.id != 0L) {
                    TextButton({ run { ledger.delete(tx.id) } }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = money != null,
                onClick = {
                    val saved = tx.copy(
                        money = money!!, direction = direction, category = category,
                        counterparty = name.trim().ifEmpty { null },
                    )
                    run { ledger.save(saved, reviewId) }
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
