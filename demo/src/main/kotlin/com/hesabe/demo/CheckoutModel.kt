package com.hesabe.demo

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.hesabe.sdk.HesabeClient
import com.hesabe.sdk.HesabePendingPayments
import com.hesabe.sdk.HesabeSavedCard
import com.hesabe.sdk.PaymentResult
import com.hesabe.sdk.ui.HesabeCheckoutSheet
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Where the app goes from the home screen. */
sealed interface Route {
    data class Result(val id: String) : Route

    data object History : Route
}

/**
 * Everything the demo's screens show and do: one product, a quantity, and every way of
 * paying for it the SDK offers. Every payment ends on the result screen, and every result
 * stays in the payment history.
 *
 * It outlives the screen, so a rotation in the middle of a payment loses nothing. The
 * payment in the checkout sheet is also kept in [state], which Android gives back when it
 * has closed the app behind the sheet: the result still arrives, and still has an order
 * to belong to.
 */
class CheckoutModel(application: Application, private val state: SavedStateHandle) : AndroidViewModel(application) {
    /**
     * What the home screen is waiting for. It puts the spinner on the control that was
     * tapped and keeps every other control from starting a second payment.
     */
    sealed interface Busy {
        /** From the tap on a pay button until that payment has a result. */
        data class Paying(val flow: PaymentRecord.Flow) : Busy

        data class Charging(val card: Int) : Busy

        data class Removing(val card: Int) : Busy
    }

    /** A step that failed before any payment existed, and how to run it again. */
    class Failure(val title: String, val message: String, val retry: () -> Unit)

    /**
     * Stands in for your server. In your app each of these calls goes to your own server
     * over HTTPS, and the keys stay there.
     */
    private val server = SandboxMerchantServer(application)

    val history = PaymentHistory(application.getSharedPreferences("com.hesabe.demo", Context.MODE_PRIVATE))

    var path: List<Route> by mutableStateOf(emptyList())

    /** The payments Hesabe is being asked about right now. */
    var checking: Set<String> by mutableStateOf(emptySet())
        private set

    var quantity: Int by mutableStateOf(state["quantity"] ?: 1)
        private set

    /** Asks the server for a session whose card form offers to save the card. */
    var offersCardSaving: Boolean by mutableStateOf(state["offersCardSaving"] ?: false)
        private set

    var busy: Busy? by mutableStateOf(null)
        private set

    var failure: Failure? by mutableStateOf(null)

    /**
     * The payment for the checkout sheet to present. The screen launches the sheet with
     * it and calls [sheetPresented].
     */
    var sheetRequest: HesabeCheckoutSheet.Request? by mutableStateOf(null)
        private set

    /** The customer's saved cards, as the server lists them. `null` until it answers. */
    var cards: List<HesabeSavedCard>? by mutableStateOf(null)
        private set

    var cardsError: String? by mutableStateOf(null)
        private set

    /** The saved card the customer is being asked to confirm a charge on. */
    var cardToCharge: HesabeSavedCard? by mutableStateOf(null)

    /** The saved card the customer is being asked to confirm the removal of. */
    var cardToRemove: HesabeSavedCard? by mutableStateOf(null)

    val total: BigDecimal get() = Config.unitPrice * BigDecimal(quantity)

    /** The card being charged or removed. */
    val busyCard: Int?
        get() = when (val busy = busy) {
            is Busy.Charging -> busy.card
            is Busy.Removing -> busy.card
            is Busy.Paying, null -> null
        }

    init {
        // The sheet is still open after Android closed the app behind it and brought it
        // back. The button that started the payment spins again until the result is in.
        attempt?.let { busy = Busy.Paying(it.flow) }
        viewModelScope.launch { recover() }
        viewModelScope.launch { loadCards() }
    }

    fun changeQuantity(by: Int) {
        quantity = (quantity + by).coerceIn(1, 20)
        state["quantity"] = quantity
    }

    fun offerCardSaving(offered: Boolean) {
        offersCardSaving = offered
        state["offersCardSaving"] = offered
    }

    // MARK: - Checkout sheet

    /** The payment in the checkout sheet: the order the server created, and how it was started. */
    private class Attempt(val order: OrderSummary, val flow: PaymentRecord.Flow)

    private var attempt: Attempt?
        get() = state.get<String>("attempt")?.let { saved ->
            try {
                val json = JSONObject(saved)
                val flow = RecordJSON.readFlow(json.getJSONObject("flow")) ?: return null
                val order = OrderSummary(
                    json.getString("token"), json.getString("reference"), json.getString("amount"))
                Attempt(order, flow)
            } catch (_: JSONException) {
                null
            }
        }
        set(value) {
            state["attempt"] = value?.let {
                JSONObject()
                    .put("token", it.order.token).put("reference", it.order.reference)
                    .put("amount", it.order.amount).put("flow", RecordJSON.write(it.flow))
                    .toString()
            }
        }

    /**
     * Asks the server for a session and hands it to the checkout sheet. The spinner is on
     * the button from the tap until the payment has a result, so no payment can be
     * started twice.
     */
    fun start(flow: PaymentRecord.Flow) {
        busy = Busy.Paying(flow)
        viewModelScope.launch {
            try {
                // "Add a card" is a session with amount 0.000: the sheet shows the card
                // form and saves the card.
                val order = if (flow == PaymentRecord.Flow.AddCard) {
                    server.createCardSession()
                } else {
                    server.createSession(quantity, saveCard = offersCardSaving)
                }
                attempt = Attempt(OrderSummary(order.token, order.reference, order.amount), flow)
                sheetRequest = HesabeCheckoutSheet.Request(order.session, Config.hesabe, flow.methods)
            } catch (error: MerchantServerError) {
                busy = null
                failure = Failure("Could not start the payment", error.message.orEmpty()) { start(flow) }
            }
        }
    }

    /** The screen has handed [sheetRequest] to the sheet. */
    fun sheetPresented() {
        sheetRequest = null
    }

    /** The checkout sheet's result. */
    fun finish(result: PaymentResult) {
        busy = null
        val attempt = attempt ?: return
        this.attempt = null
        show(PaymentRecord.of(result, attempt.flow, attempt.order))
    }

    /**
     * A payment that did not go through starts again with a new session: a session is
     * single use. A saved card starts again from the home screen.
     */
    fun retry(record: PaymentRecord): (() -> Unit)? = when (record.flow) {
        is PaymentRecord.Flow.Checkout, PaymentRecord.Flow.AddCard -> {
            {
                path = emptyList()
                start(record.flow)
            }
        }
        is PaymentRecord.Flow.SavedCard, PaymentRecord.Flow.Recovered -> null
    }

    // MARK: - Saved cards

    fun reloadCards() {
        viewModelScope.launch { loadCards() }
    }

    private suspend fun loadCards() {
        try {
            cards = server.savedCards()
            cardsError = null
        } catch (error: MerchantServerError) {
            // A list that was read once stays on screen: paying with a card still works.
            cardsError = if (cards == null) error.message else null
        }
    }

    fun charge(card: HesabeSavedCard) {
        busy = Busy.Charging(card.id)
        viewModelScope.launch {
            try {
                show(PaymentRecord.of(server.charge(card, quantity), card))
            } catch (error: MerchantServerError) {
                show(PaymentRecord.unansweredCharge(card, error))
            } finally {
                busy = null
            }
        }
    }

    fun remove(card: HesabeSavedCard) {
        busy = Busy.Removing(card.id)
        viewModelScope.launch {
            try {
                server.remove(card)
            } catch (error: MerchantServerError) {
                failure = Failure("Could not remove the card", error.message.orEmpty()) { remove(card) }
            } finally {
                busy = null
            }
            loadCards()
        }
    }

    // MARK: - Results

    /**
     * Opens the result screen for a payment that has just ended, then has the server ask
     * Hesabe about it.
     */
    private fun show(record: PaymentRecord) {
        history.add(record)
        path = listOf(Route.Result(record.id))
        viewModelScope.launch {
            verify(record.id)
            // A payment can save a card, and a charge can be a card's last.
            loadCards()
        }
    }

    /**
     * Has the server ask Hesabe about a payment. What the SDK reported travelled through
     * the customer's device, so only this answer may release an order.
     */
    private suspend fun verify(id: String) {
        // A saved-card charge is already the server's own answer from Hesabe.
        val record = history[id] ?: return
        val token = record.token
        if (record.charge != null || token == null) return
        checking = checking + id
        try {
            val confirmation = server.confirm(token)
            history.update(id) { it.copy(confirmation = confirmation, confirmationError = null) }
        } catch (error: MerchantServerError) {
            history.update(id) { it.copy(confirmation = null, confirmationError = error.message) }
        } finally {
            checking = checking - id
        }
    }

    /** "Check status again": asks Hesabe from the device, then from the server. */
    fun checkAgain(id: String) {
        val token = history[id]?.token ?: return
        checking = checking + id
        viewModelScope.launch {
            try {
                val result = HesabeClient(Config.environment).settle(token, afterReturn = false)
                when (result) {
                    // Still open: `recoverPayments()` asks again at the next launch.
                    is PaymentResult.Pending, is PaymentResult.Unconfirmed -> Unit
                    is PaymentResult.Paid, is PaymentResult.CardSaved, is PaymentResult.Failed,
                    PaymentResult.Canceled, is PaymentResult.NotStarted ->
                        withContext(Dispatchers.IO) {
                            HesabePendingPayments.resolve(token, getApplication<Application>())
                        }
                }
                history.update(id) { it.applying(result) }
                verify(id)
                loadCards()
            } finally {
                checking = checking - id
            }
        }
    }

    /**
     * A customer can pay in a banking app and never come back, and Android can close the
     * app during 3-D Secure. Hesabe is asked at every launch, and a payment it has
     * settled since opens as a result.
     */
    private suspend fun recover() {
        // The checkout sheet is still open for this payment, and reports it itself.
        if (attempt != null) return
        val settled = HesabeClient(Config.environment).recoverPayments(getApplication<Application>())
        val records = settled.map { PaymentRecord.of(it, PaymentRecord.Flow.Recovered) }
        val latest = records.lastOrNull() ?: return
        records.forEach(history::add)
        if (path.isEmpty() && busy == null) path = listOf(Route.Result(latest.id))
        records.forEach { verify(it.id) }
        loadCards()
    }
}
