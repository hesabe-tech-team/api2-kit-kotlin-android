package com.hesabe.sdk.ui

import com.hesabe.sdk.PaymentResult

/**
 * Asks Hesabe how a payment ended, in the way that fits how its page ended.
 *
 * @param settle `HesabeClient.settle` for the payment's token. With `true` the lookup is
 *   repeated for about ten seconds and no transaction is `Unconfirmed`. With `false`
 *   Hesabe is asked once and no transaction is `Canceled`.
 */
internal suspend fun settled(
    outcome: PaymentPage.Outcome,
    settle: suspend (afterReturn: Boolean) -> PaymentResult,
): PaymentResult = when (outcome) {
    PaymentPage.Outcome.Returned -> settle(true)
    PaymentPage.Outcome.Canceled -> settle(false)
    is PaymentPage.Outcome.Failed ->
        if (outcome.pageWasShown) {
            // The customer had the page, and may have paid on it or in a banking app
            // behind it before it failed. A transaction is as likely as after a return,
            // so Hesabe is asked the same way. No transaction is then "could not
            // confirm", never "nothing happened", and the token stays written down.
            settle(true)
        } else {
            val result = settle(false)
            // The first page never loaded, and Hesabe has no transaction: nothing was
            // paid.
            if (result == PaymentResult.Canceled) PaymentResult.NotStarted(outcome.error) else result
        }
}
