package com.hesabe.sdk.ui

import android.content.Intent
import com.hesabe.sdk.PaymentMethod
import com.hesabe.sdk.PaymentResult
import java.util.Locale

/**
 * The few words the SDK shows itself. English or Arabic by the device language; replace
 * any of them to match your app:
 *
 *     val strings = HesabeStrings.english.copy(paid = "Thank you. Your order is on its way.")
 *
 * @property languageCode the language Hesabe's card form is asked for: `en` or `ar`.
 *   Arabic also lays the sheet out from right to left.
 * @property addCard the title above the card form when the session saves a card and
 *   charges nothing.
 * @property preparing under the loader while the session is read, before any payment page
 *   opens.
 * @property connecting under the loader while one method's page opens. `%s` is the
 *   method's name: "Connecting to KNET…".
 * @property openingCardForm under the loader while Hesabe's embedded card form opens.
 * @property openingPaymentPage under the loader while Hesabe's own page, with every
 *   method, opens.
 */
public data class HesabeStrings(
    val languageCode: String,
    val cancel: String,
    val chooseMethod: String,
    val addCard: String,
    val preparing: String,
    val connecting: String,
    val openingCardForm: String,
    val openingPaymentPage: String,
    val confirming: String,
    val paid: String,
    val cardSaved: String,
    val notPaid: String,
    val pending: String,
    val unconfirmed: String,
    val tryAgain: String,
) {
    /** True when the language is written from right to left. */
    internal val isRightToLeft: Boolean get() = languageCode.startsWith("ar")

    /**
     * The line under the loader while a payment page opens.
     *
     * @param method the method whose page opens, `null` for Hesabe's own page.
     * @param inCardForm `true` when the page is Hesabe's embedded card form.
     */
    internal fun opening(method: PaymentMethod?, inCardForm: Boolean): String = when {
        inCardForm -> openingCardForm
        method == null -> openingPaymentPage
        else -> connecting.replace("%s", method.displayName)
    }

    /** The line shown for a settled payment, and whether it reads as a success. */
    internal fun summary(result: PaymentResult): Summary? = when (result) {
        is PaymentResult.Paid -> Summary(succeeded = true, paid)
        is PaymentResult.CardSaved -> Summary(succeeded = true, cardSaved)
        is PaymentResult.Failed -> Summary(succeeded = false, notPaid)
        is PaymentResult.Pending -> Summary(succeeded = false, pending)
        is PaymentResult.Unconfirmed -> Summary(succeeded = false, unconfirmed)
        PaymentResult.Canceled, is PaymentResult.NotStarted -> null
    }

    internal class Summary(val succeeded: Boolean, val message: String)

    // MARK: - Across the activity boundary

    /** The texts in the order of the constructor, for the intent that starts the sheet. */
    internal fun write(intent: Intent) {
        intent.putExtra(
            EXTRA,
            arrayOf(
                languageCode, cancel, chooseMethod, addCard, preparing, connecting, openingCardForm,
                openingPaymentPage, confirming, paid, cardSaved, notPaid, pending, unconfirmed, tryAgain,
            ))
    }

    public companion object {
        private const val EXTRA = "com.hesabe.sdk.ui.strings"

        @JvmField
        public val english: HesabeStrings = HesabeStrings(
            languageCode = "en",
            cancel = "Cancel",
            chooseMethod = "Pay with",
            addCard = "Add a card",
            preparing = "Preparing your payment…",
            connecting = "Connecting to %s…",
            openingCardForm = "Opening secure card form…",
            openingPaymentPage = "Opening the payment page…",
            confirming = "Confirming your payment…",
            paid = "Payment complete",
            cardSaved = "Card saved",
            notPaid = "Payment not completed",
            pending = "Your payment is being processed",
            unconfirmed = "We couldn't confirm this payment yet",
            tryAgain = "Try again",
        )

        @JvmField
        public val arabic: HesabeStrings = HesabeStrings(
            languageCode = "ar",
            cancel = "إلغاء",
            chooseMethod = "ادفع بواسطة",
            addCard = "إضافة بطاقة",
            preparing = "جارٍ تجهيز الدفع…",
            connecting = "جارٍ الاتصال بـ %s…",
            openingCardForm = "جارٍ فتح نموذج البطاقة الآمن…",
            openingPaymentPage = "جارٍ فتح صفحة الدفع…",
            confirming = "جارٍ تأكيد الدفع…",
            paid = "تم الدفع",
            cardSaved = "تم حفظ البطاقة",
            notPaid = "لم يكتمل الدفع",
            pending = "عملية الدفع قيد المعالجة",
            unconfirmed = "تعذّر تأكيد الدفع حتى الآن",
            tryAgain = "أعد المحاولة",
        )

        /** Arabic when the device's first language is Arabic, English otherwise. */
        @JvmStatic
        public val automatic: HesabeStrings
            get() = if (Locale.getDefault().language == "ar") arabic else english

        internal fun read(intent: Intent): HesabeStrings? {
            val texts = intent.getStringArrayExtra(EXTRA)?.takeIf { it.size == 15 } ?: return null
            return HesabeStrings(
                texts[0], texts[1], texts[2], texts[3], texts[4], texts[5], texts[6], texts[7],
                texts[8], texts[9], texts[10], texts[11], texts[12], texts[13], texts[14],
            )
        }
    }
}
