package com.hesabe.demo

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hesabe.sdk.PaymentMethod

/**
 * The screen every payment ends on: how it ended, what Hesabe recorded, whether the
 * server agrees, and Hesabe's answers in full.
 *
 * @param isChecking true while Hesabe is being asked about this payment.
 * @param onRetry starts the same payment again with a new session. `null` when the home
 *   screen is where it starts again.
 * @param onCheckAgain asks Hesabe again, from the device and from the server. `null` when
 *   there is no token to ask by.
 */
@Composable
fun ResultScreen(
    record: PaymentRecord,
    isChecking: Boolean,
    onRetry: (() -> Unit)?,
    onCheckAgain: (() -> Unit)?,
    onDone: () -> Unit,
) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        ScreenBar("Result", onBack = onDone)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Section { row { Header(record.outcome) } }

            Section(title = "Payment details") { details(paymentDetails(record)) }
            Section(title = "Bank and gateway details") {
                details(gatewayDetails(record), whenEmpty = "Hesabe has no transaction for this session.")
            }

            Section(title = "Verification") {
                // The SDK's answer travelled through the customer's device. The server's
                // did not, so the two are shown apart and only the server's may release
                // an order.
                row { Report("What the SDK reported", record.sdkReport) }
                val answer = record.serverReport
                row {
                    when {
                        answer != null -> Report("What the server confirmed with Hesabe", answer)
                        isChecking -> LabeledRow("What the server confirmed with Hesabe") { RowSpinner() }
                        else -> Report(
                            "What the server confirmed with Hesabe", "Not asked: there is no token to ask by")
                    }
                }
                row { VerdictRow(record.verdict) }
            }

            Section(title = "Raw response") {
                val serverAnswer = record.confirmation?.transaction?.rawJSON ?: record.charge?.raw
                val answers = listOfNotNull(
                    record.transaction?.rawJSON?.let { "Hesabe's answer to the SDK" to it },
                    serverAnswer?.let { "Hesabe's answer to the server" to it },
                )
                if (answers.isEmpty()) row { NoteRow("Hesabe sent nothing about this payment.") }
                for ((title, json) in answers) row { RawResponse(title, json) }
            }

            Section {
                when (record.outcome) {
                    PaymentRecord.Outcome.Paid, PaymentRecord.Outcome.CardSaved -> Unit
                    PaymentRecord.Outcome.Failed, PaymentRecord.Outcome.Canceled, PaymentRecord.Outcome.NotStarted ->
                        if (onRetry != null) row { ButtonRow("Try again", onClick = onRetry) }
                    PaymentRecord.Outcome.Pending, PaymentRecord.Outcome.Unconfirmed ->
                        if (onCheckAgain != null) {
                            row {
                                PayButton(
                                    title = "Check status again", isBusy = isChecking, enabled = !isChecking,
                                    onClick = onCheckAgain)
                            }
                        }
                }
                row { ButtonRow("Done", onClick = onDone) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// MARK: - Status

@Composable
private fun Header(outcome: PaymentRecord.Outcome) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutcomeIcon(outcome, 56.dp)
        Text(outcome.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            outcome.meaning,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

// MARK: - Details

/**
 * One labelled value. Those Hesabe gave nothing for are left off the screen.
 *
 * @property logo the payment method whose logo sits beside the value.
 */
private class Detail(val label: String, val value: String?, val logo: PaymentMethod? = null)

private fun paymentDetails(record: PaymentRecord): List<Detail> = listOf(
    Detail("Amount", record.amount?.let { "KWD $it" }),
    Detail("Method", record.transaction?.paymentType ?: record.method?.displayName, logo = record.method),
    Detail("Card", record.transaction?.maskedCard ?: (record.flow as? PaymentRecord.Flow.SavedCard)?.name),
    Detail("Order reference", record.reference),
    Detail("Payment ID", record.transaction?.paymentID ?: record.charge?.paymentId),
    Detail("Transaction ID", record.transaction?.transactionID ?: record.charge?.transactionId),
    Detail("Payment token", record.token),
    // Hesabe's own clock, which is Kuwait time with no zone.
    Detail("Date and time", record.transaction?.datetime ?: record.charge?.paidOn),
    Detail("Started with", record.flow.title),
)

private fun gatewayDetails(record: PaymentRecord): List<Detail> = listOf(
    Detail("Status", record.transaction?.status),
    Detail("Result code", record.charge?.status),
    Detail("Auth code", record.transaction?.authCode ?: record.charge?.auth),
    Detail("Track ID", record.transaction?.trackID ?: record.charge?.trackId),
    Detail("Terminal", record.transaction?.terminal),
    Detail("Card type", record.transaction?.cardType),
    Detail("Response message", record.message),
)

/** One row for each detail Hesabe gave a value for. */
private fun SectionRows.details(details: List<Detail>, whenEmpty: String? = null) {
    val known = details.filter { !it.value.isNullOrEmpty() }
    if (known.isEmpty() && whenEmpty != null) row { NoteRow(whenEmpty) }
    for (detail in known) {
        row {
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).then(RowPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(detail.label)
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    detail.logo?.let { MethodLogo(it) }
                    SelectionContainer(Modifier.weight(1f, fill = false)) {
                        Text(
                            detail.value.orEmpty(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
        }
    }
}

// MARK: - Verification

@Composable
private fun Report(title: String, answer: String) {
    Column(Modifier.fillMaxWidth().then(RowPadding), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(answer)
    }
}

@Composable
private fun VerdictRow(verdict: PaymentRecord.Verdict) {
    val color = when (verdict.agrees) {
        true -> OutcomeColors.green
        false -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().then(RowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Canvas(Modifier.size(22.dp).clearAndSetSemantics {}) {
            drawCircle(color)
            when (verdict.agrees) {
                true -> tick()
                false -> exclamation()
                null -> information()
            }
        }
        Text(verdict.text, Modifier.weight(1f), color = color)
    }
}

// MARK: - Raw response

/** One of Hesabe's answers as JSON, folded away until a developer asks for it. */
@Composable
private fun RawResponse(title: String, json: String) {
    var isOpen by rememberSaveable(title) { mutableStateOf(false) }
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { isOpen = !isOpen }
                .defaultMinSize(minHeight = 52.dp)
                .then(RowPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f))
            Text(if (isOpen) "⌃" else "⌄", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isOpen) {
            TextButton(
                onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText(title, json))
                },
                modifier = Modifier.padding(horizontal = 4.dp),
            ) { Text("Copy") }
            SelectionContainer {
                Text(
                    json,
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

// MARK: - How each result looks

val PaymentRecord.Outcome.title: String
    get() = when (this) {
        PaymentRecord.Outcome.Paid -> "Payment successful"
        PaymentRecord.Outcome.CardSaved -> "Card saved"
        PaymentRecord.Outcome.Failed -> "Payment failed"
        PaymentRecord.Outcome.Pending -> "Pending"
        PaymentRecord.Outcome.Canceled -> "Canceled"
        PaymentRecord.Outcome.Unconfirmed -> "Could not confirm"
        PaymentRecord.Outcome.NotStarted -> "Could not start"
    }

/** What the result means for the customer's money. */
val PaymentRecord.Outcome.meaning: String
    get() = when (this) {
        PaymentRecord.Outcome.Paid -> "Hesabe confirms the payment."
        PaymentRecord.Outcome.CardSaved -> "Hesabe stored the card and charged nothing."
        PaymentRecord.Outcome.Failed ->
            "Hesabe recorded the attempt and it did not go through. Nothing was charged."
        PaymentRecord.Outcome.Pending -> "Hesabe has the payment and has not settled it. Do not pay again yet."
        PaymentRecord.Outcome.Canceled ->
            "The payment was closed and Hesabe has no transaction. Nothing was charged."
        PaymentRecord.Outcome.Unconfirmed ->
            "Hesabe could not be asked how it ended. The customer may have been charged."
        PaymentRecord.Outcome.NotStarted -> "The payment never started. Nothing was charged."
    }

private object OutcomeColors {
    val green = Color(0xFF2E9E4F)
    val blue = Color(0xFF1A73E8)
    val red = Color(0xFFD93025)
    val orange = Color(0xFFF08C00)
    val gray = Color(0xFF8A8A8E)
    val purple = Color(0xFF8E44AD)
    val brown = Color(0xFF9C6B3F)
}

val PaymentRecord.Outcome.color: Color
    get() = when (this) {
        PaymentRecord.Outcome.Paid -> OutcomeColors.green
        PaymentRecord.Outcome.CardSaved -> OutcomeColors.blue
        PaymentRecord.Outcome.Failed -> OutcomeColors.red
        PaymentRecord.Outcome.Pending -> OutcomeColors.orange
        PaymentRecord.Outcome.Canceled -> OutcomeColors.gray
        PaymentRecord.Outcome.Unconfirmed -> OutcomeColors.purple
        PaymentRecord.Outcome.NotStarted -> OutcomeColors.brown
    }

/** A filled circle in the result's colour with its sign in white. The title says the same. */
@Composable
fun OutcomeIcon(outcome: PaymentRecord.Outcome, size: Dp) {
    Canvas(Modifier.size(size).clearAndSetSemantics {}) {
        drawCircle(outcome.color)
        when (outcome) {
            PaymentRecord.Outcome.Paid -> tick()
            PaymentRecord.Outcome.CardSaved -> card()
            PaymentRecord.Outcome.Failed -> cross()
            PaymentRecord.Outcome.Pending -> clock()
            PaymentRecord.Outcome.Canceled -> line(-0.22f, 0f, 0.22f, 0f)
            PaymentRecord.Outcome.Unconfirmed -> question()
            PaymentRecord.Outcome.NotStarted -> exclamation()
        }
    }
}

/** A white line between two points given as fractions of the icon's size from its centre. */
private fun DrawScope.line(fromX: Float, fromY: Float, toX: Float, toY: Float) {
    val side = size.minDimension
    drawLine(
        Color.White,
        Offset(center.x + fromX * side, center.y + fromY * side),
        Offset(center.x + toX * side, center.y + toY * side),
        strokeWidth = side * 0.09f, cap = StrokeCap.Round,
    )
}

private fun DrawScope.dot(x: Float, y: Float) {
    val side = size.minDimension
    drawCircle(Color.White, radius = side * 0.055f, center = Offset(center.x + x * side, center.y + y * side))
}

private fun DrawScope.tick() {
    line(-0.22f, 0.02f, -0.06f, 0.18f)
    line(-0.06f, 0.18f, 0.24f, -0.16f)
}

private fun DrawScope.cross() {
    line(-0.17f, -0.17f, 0.17f, 0.17f)
    line(-0.17f, 0.17f, 0.17f, -0.17f)
}

private fun DrawScope.exclamation() {
    line(0f, -0.24f, 0f, 0.06f)
    dot(0f, 0.25f)
}

private fun DrawScope.information() {
    dot(0f, -0.24f)
    line(0f, -0.06f, 0f, 0.24f)
}

private fun DrawScope.clock() {
    line(0f, -0.2f, 0f, 0f)
    line(0f, 0f, 0.15f, 0.1f)
}

private fun DrawScope.card() {
    val side = size.minDimension
    val stroke = Stroke(width = side * 0.07f, join = StrokeJoin.Round)
    drawRoundRect(
        Color.White,
        topLeft = Offset(center.x - side * 0.24f, center.y - side * 0.16f),
        size = Size(side * 0.48f, side * 0.32f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(side * 0.05f),
        style = stroke,
    )
    line(-0.22f, -0.04f, 0.22f, -0.04f)
}

private fun DrawScope.question() {
    val side = size.minDimension
    val hook = Path().apply {
        moveTo(center.x - side * 0.12f, center.y - side * 0.12f)
        cubicTo(
            center.x - side * 0.12f, center.y - side * 0.3f,
            center.x + side * 0.16f, center.y - side * 0.3f,
            center.x + side * 0.13f, center.y - side * 0.1f)
        quadraticTo(center.x + side * 0.1f, center.y, center.x, center.y + side * 0.08f)
    }
    drawPath(hook, Color.White, style = Stroke(width = side * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    dot(0f, 0.25f)
}
