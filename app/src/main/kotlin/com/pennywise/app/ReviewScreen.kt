package com.pennywise.app

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pennywise.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun ReviewScreen(ledger: Ledger, reviews: List<Review>, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var adding by remember { mutableStateOf<Review?>(null) }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Review", style = MaterialTheme.typography.headlineSmall)
            Text(
                if (reviews.isEmpty()) "All clear. Alerts that mention money but aren't clear show up here."
                else "These mention money, but it isn't clear what happened.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(reviews, key = { it.id }) { review ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    if (review.title.isNotBlank()) Text(review.title, style = MaterialTheme.typography.titleSmall)
                    Text(review.text)
                    Row {
                        TextButton({ adding = review }) { Text("Add") }
                        TextButton({ scope.launch(Dispatchers.IO) { ledger.dismissReview(review.id) } }) { Text("Dismiss") }
                        // For improving the parser: amounts and card numbers are hidden, names are not.
                        TextButton({
                            val masked = Redactor.maskDigits("${review.title}\n${review.text}")
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("Alert", masked))
                        }) { Text("Copy without numbers") }
                    }
                }
            }
        }
    }
    adding?.let { review ->
        val draft = Tx(
            at = review.at, source = review.source, rawText = "${review.title}\n${review.text}".trim(),
            money = Money(0, HOME_CURRENCY), direction = Direction.OUT, counterparty = null, category = Categories.OTHER,
        )
        EditDialog(ledger, draft, review.id, onClose = { adding = null })
    }
}
