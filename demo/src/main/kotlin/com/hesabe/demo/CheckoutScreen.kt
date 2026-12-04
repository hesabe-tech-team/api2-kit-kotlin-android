package com.hesabe.demo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hesabe.sdk.PaymentMethod

/**
 * The home screen: one product, a quantity, and every way of paying for it the SDK
 * offers.
 */
@Composable
fun CheckoutScreen(model: CheckoutModel) {
    val idle = model.busy == null

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            "Hesabe Demo",
            Modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
        )

        Section(title = "Your order") {
            row {
                LabeledRow("Sticker pack × ${model.quantity}") {
                    QuantityButton("−", "Fewer", enabled = idle && model.quantity > 1) { model.changeQuantity(by = -1) }
                    QuantityButton("+", "More", enabled = idle && model.quantity < 20) { model.changeQuantity(by = 1) }
                }
            }
            row { LabeledRow("Total", "KWD ${hesabeAmount(model.total)}") }
        }

        Section(title = "Pay", footer = "A card is entered in Hesabe's card form, inside the app.") {
            row {
                CheckoutButton(
                    model, "Choose a method", listOf(PaymentMethod.knet, PaymentMethod.card, PaymentMethod.amex))
            }
            row { CheckoutButton(model, "KNET", listOf(PaymentMethod.knet)) }
            row { CheckoutButton(model, "Card", listOf(PaymentMethod.card)) }
            row {
                CheckoutButton(
                    model, "Indirect Method", emptyList(),
                    caption = "Opens Hesabe's hosted payment page, where the customer chooses the method.")
            }
            row {
                LabeledRow("Offer to save the card") {
                    Switch(checked = model.offersCardSaving, onCheckedChange = model::offerCardSaving, enabled = idle)
                }
            }
        }

        SavedCardsSection(
            cards = model.cards,
            loadError = model.cardsError,
            busyCard = model.busyCard,
            isAdding = model.busy == CheckoutModel.Busy.Paying(PaymentRecord.Flow.AddCard),
            enabled = idle,
            onPay = { model.cardToCharge = it },
            onRemove = { model.cardToRemove = it },
            onAdd = { model.start(PaymentRecord.Flow.AddCard) },
            onReload = model::reloadCards,
        )

        Section {
            row {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { model.path = listOf(Route.History) }
                        .defaultMinSize(minHeight = 52.dp)
                        .then(RowPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Payment history", Modifier.weight(1f))
                    Text(
                        "${model.history.records.size}  ›",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    Dialogs(model)
}

/** One of the buttons that pay through the checkout sheet. */
@Composable
private fun CheckoutButton(model: CheckoutModel, title: String, methods: List<PaymentMethod>, caption: String? = null) {
    val flow = PaymentRecord.Flow.Checkout(methods)
    PayButton(
        title = title, caption = caption, logos = methods,
        isBusy = model.busy == CheckoutModel.Busy.Paying(flow), enabled = model.busy == null,
    ) {
        model.start(flow)
    }
}

@Composable
private fun QuantityButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Text(symbol, style = MaterialTheme.typography.titleMedium)
    }
}

/** The questions the home screen asks before it charges or removes a card, and what failed. */
@Composable
private fun Dialogs(model: CheckoutModel) {
    model.cardToCharge?.let { card ->
        AlertDialog(
            onDismissRequest = { model.cardToCharge = null },
            // "Pay KWD 0.250 with Mastercard •••• 0008?"
            title = { Text("Pay KWD ${hesabeAmount(model.total)} with ${card.displayName}?") },
            confirmButton = {
                TextButton(onClick = {
                    model.cardToCharge = null
                    model.charge(card)
                }) { Text("Pay") }
            },
            dismissButton = { TextButton(onClick = { model.cardToCharge = null }) { Text("Cancel") } },
        )
    }

    model.cardToRemove?.let { card ->
        AlertDialog(
            onDismissRequest = { model.cardToRemove = null },
            title = { Text("Remove ${card.displayName}?") },
            confirmButton = {
                TextButton(onClick = {
                    model.cardToRemove = null
                    model.remove(card)
                }) { Text("Remove card", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { model.cardToRemove = null }) { Text("Cancel") } },
        )
    }

    model.failure?.let { failure ->
        AlertDialog(
            onDismissRequest = { model.failure = null },
            title = { Text(failure.title) },
            text = { Text(failure.message) },
            confirmButton = {
                TextButton(onClick = {
                    model.failure = null
                    failure.retry()
                }) { Text("Try again") }
            },
            dismissButton = { TextButton(onClick = { model.failure = null }) { Text("Cancel") } },
        )
    }
}
