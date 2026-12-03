package com.hesabe.demo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hesabe.sdk.HesabeSavedCard
import com.hesabe.sdk.PaymentMethod

/**
 * The customer's saved cards: pay with one, remove one, add one. The cards belong to your
 * server, so every action here is a request to it, and each shows a spinner on the row it
 * was asked from.
 *
 * @param cards `null` until the server has answered.
 * @param loadError why the list could not be read.
 * @param busyCard the card being charged or removed.
 * @param isAdding true while the session for a new card is being created.
 * @param enabled false while anything is in flight.
 */
@Composable
fun SavedCardsSection(
    cards: List<HesabeSavedCard>?,
    loadError: String?,
    busyCard: Int?,
    isAdding: Boolean,
    enabled: Boolean,
    onPay: (HesabeSavedCard) -> Unit,
    onRemove: (HesabeSavedCard) -> Unit,
    onAdd: () -> Unit,
    onReload: () -> Unit,
) {
    // Editing swaps "tap to pay" for a Remove button on every card.
    var isEditing by rememberSaveable { mutableStateOf(false) }

    Section(
        title = "Saved cards",
        footer = "Tap a card to pay with it. The server charges it: no page, no 3-D Secure.",
        action = if (cards.isNullOrEmpty()) {
            null
        } else {
            {
                TextButton(onClick = { isEditing = !isEditing }, enabled = enabled) {
                    Text(if (isEditing) "Done" else "Edit")
                }
            }
        },
    ) {
        if (cards != null) {
            if (cards.isEmpty()) {
                row { NoteRow("No saved cards yet. Add one to pay without typing it again.") }
            }
            for (card in cards) {
                row {
                    SavedCardRow(
                        card = card, isEditing = isEditing, isBusy = busyCard == card.id, enabled = enabled,
                        onPay = { onPay(card) }, onRemove = { onRemove(card) })
                }
            }
        } else if (loadError != null) {
            row { NoteRow(loadError) }
            row { ButtonRow("Try again", enabled = enabled, onClick = onReload) }
        } else {
            row { LabeledRow("Loading your cards…") { RowSpinner() } }
        }
        row { PayButton(title = "Add a card", isBusy = isAdding, enabled = enabled, onClick = onAdd) }
    }
}

/**
 * One saved card: Hesabe's card logo, the scheme and the last four digits, then the
 * expiry. A tap pays with it, and while the list is edited it carries a Remove button.
 */
@Composable
private fun SavedCardRow(
    card: HesabeSavedCard,
    isEditing: Boolean,
    isBusy: Boolean,
    enabled: Boolean,
    onPay: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled && !isEditing, role = Role.Button, onClick = onPay)
            .defaultMinSize(minHeight = 60.dp)
            .then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MethodLogo(PaymentMethod.card)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(card.displayName)
            Text(
                "Expires ${card.expiry}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isBusy) {
            RowSpinner()
        } else if (isEditing) {
            TextButton(onClick = onRemove, enabled = enabled) {
                Text("Remove", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
