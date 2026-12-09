package com.hesabe.demo

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hesabe.sdk.PaymentMethod
import com.hesabe.sdk.ui.HesabeLogos

/**
 * Hesabe's logo for a payment method in Compose: the white badge the checkout sheet's
 * method list shows. It keeps the badge's room while the logo is fetched, and when
 * Hesabe has none.
 */
@Composable
fun MethodLogo(method: PaymentMethod, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val badge by produceState<Bitmap?>(initialValue = null, method) {
        value = HesabeLogos.badge(context, method)
    }
    Box(modifier.size(HesabeLogos.BADGE_WIDTH.dp, HesabeLogos.BADGE_HEIGHT.dp)) {
        // The method's name is beside it.
        badge?.let { Image(it.asImageBitmap(), contentDescription = null) }
    }
}

/** The rows of one [Section], in the order they are added. */
class SectionRows {
    internal val rows = mutableListOf<@Composable () -> Unit>()

    fun row(content: @Composable () -> Unit) {
        rows += content
    }
}

/**
 * A titled group of rows on one card, with a line between rows and an optional note
 * under the card.
 *
 * @param action sits at the end of the title's line.
 */
@Composable
fun Section(
    title: String? = null,
    footer: String? = null,
    action: (@Composable () -> Unit)? = null,
    rows: SectionRows.() -> Unit,
) {
    val content = SectionRows().apply(rows).rows
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (title != null || action != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).defaultMinSize(minHeight = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title.orEmpty(),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                action?.invoke()
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column {
                content.forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp))
                    row()
                }
            }
        }
        if (footer != null) {
            Text(
                footer,
                Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The room every row keeps around its content. */
val RowPadding = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)

/** A label with its value at the end of the row. */
@Composable
fun LabeledRow(label: String, value: String) {
    LabeledRow(label) {
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A label with anything at the end of the row. */
@Composable
fun LabeledRow(label: String, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f))
        content()
    }
}

/** A line of secondary text that fills a row: an empty list, or why something failed. */
@Composable
fun NoteRow(text: String) {
    Text(text, Modifier.fillMaxWidth().then(RowPadding), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A row that is one button, with its title in the accent colour. */
@Composable
fun ButtonRow(title: String, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Text(
        title,
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 52.dp)
            .then(RowPadding),
        color = if (enabled) color else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
    )
}

/** The small spinner a row shows while a server works on what it started. */
@Composable
fun RowSpinner() {
    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
}

/** The bar above a screen that is not the home screen: Back, the title, and one action. */
@Composable
fun ScreenBar(title: String, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).defaultMinSize(minHeight = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "Back" }) {
            Text("←", style = MaterialTheme.typography.titleLarge)
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (action != null) action() else Spacer(Modifier.width(8.dp))
    }
}
