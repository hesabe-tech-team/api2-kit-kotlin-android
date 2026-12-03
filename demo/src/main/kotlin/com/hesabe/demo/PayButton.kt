package com.hesabe.demo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hesabe.sdk.PaymentMethod

/**
 * A row that starts something on a server and says so at once: the spinner is inside the
 * button from the tap, so the customer never wonders whether the tap worked.
 *
 * The screen that owns it disables it while anything is in flight, which is what keeps a
 * second tap from starting a second payment.
 *
 * @param caption one line under the title saying what the button does.
 * @param logos the methods the button pays with. Their logos close the row.
 */
@Composable
fun PayButton(
    title: String,
    isBusy: Boolean,
    enabled: Boolean,
    caption: String? = null,
    logos: List<PaymentMethod> = emptyList(),
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 52.dp)
            .then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                color = if (enabled || isBusy) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                },
            )
            if (caption != null) {
                Text(
                    caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // The spinner takes the logos' place, so the row never outgrows the screen.
        if (isBusy) {
            RowSpinner()
        } else {
            logos.forEach { MethodLogo(it) }
        }
    }
}
