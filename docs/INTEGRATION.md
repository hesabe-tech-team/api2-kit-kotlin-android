# Hesabe Android SDK: integration guide

The Hesabe Android SDK adds KNET, Visa and Mastercard and saved cards to an Android app.
Your server creates a payment session with your merchant keys. The app hands the session
to the SDK. The SDK shows the payment, follows the customer through KNET or 3-D Secure,
asks Hesabe how the payment ended, and returns that to your app.

The app holds no merchant key and does no encryption. A card number is typed into
Hesabe's own card form and never passes through your app's code or your server.

This guide goes from an empty project to a paid order in six steps, then covers each use
case with its code. [How it works](HOW-IT-WORKS.md) explains what happens underneath.
The code comes from the complete app in [`demo/`](../demo).

| Pay | Choose a method | Card form | Result |
|---|---|---|---|
| <img src="images/home.png" width="190" alt="The demo's home screen"> | <img src="images/method-list.png" width="190" alt="The SDK's method list"> | <img src="images/card-form.png" width="190" alt="Hesabe's card form in the sheet"> | <img src="images/result-paid.png" width="190" alt="The demo's result screen"> |

## Requirements

- Android 7.0 (API 24) or later: `minSdk` 24.
- `compileSdk` 34 or later.
- Kotlin 2.2 or later, in an app written in Kotlin.
- Three libraries come with the SDK: `androidx.activity` (1.9.3 or later), for the
  Activity Result contract, `androidx.webkit`, for the payment's own web view store, and
  `kotlinx-coroutines`. It brings no networking, JSON or image library.
- One permission, `INTERNET`, which the SDK's manifest adds to your app. There is no
  other manifest entry to write and no R8 rule to add.

The SDK has two modules:

| Module | Use it when |
|---|---|
| `hesabe-ui` | You want the checkout sheet. It includes `hesabe`. |
| `hesabe` | You draw every screen yourself. It has sessions, lookups and results, and no UI. |

## What you need from Hesabe

1. A merchant account with its keys from Merchant Panel, Profile, Merchant Keys: merchant
   code, access code, secret key (32 characters), IV key (16 characters). They go on your
   server, never in the app.
2. For cards in the embedded form and for saved cards: the Direct Method enabled on your
   account. Email support@hesabe.com.

Hesabe's sandbox account, published in its documentation, is enough for every step.

## Step 1. Add the SDK

The SDK is built from this repository's tags by [JitPack](https://jitpack.io). JitPack
builds a version the first time an app asks for it.

### With the Kotlin DSL

In `settings.gradle.kts`, add JitPack to the repositories:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

In your app module's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.hesabe-tech-team.api2-kit-kotlin-android:hesabe-ui:1.0.0")
}
```

### With the Groovy DSL

In `settings.gradle`:

```groovy
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url 'https://jitpack.io' }
    }
}
```

In your app module's `build.gradle`:

```groovy
dependencies {
    implementation 'com.github.hesabe-tech-team.api2-kit-kotlin-android:hesabe-ui:1.0.0'
}
```

### Without the checkout sheet

An app that draws every screen itself takes the module with no UI:

```kotlin
dependencies {
    implementation("com.github.hesabe-tech-team.api2-kit-kotlin-android:hesabe:1.0.0")
}
```

Check: `import com.hesabe.sdk.ui.HesabeCheckoutSheet` compiles in a file of your app
module.

## Step 2. Create the session on your server

A session is one payment. Your server creates it with the Checkout API, the same request
Hesabe's other integrations use: `POST https://sandbox.hesabe.com/checkout` on the
sandbox and `POST https://api.hesabe.com/checkout` in production, encrypted with your
keys, with your access code in the `accessCode` header. This is the payload before
encryption:

```json
{
  "merchantCode": "842217",
  "amount": "1.000",
  "currency": "KWD",
  "paymentType": 0,
  "orderReferenceNumber": "ORDER-1001",
  "responseUrl": "https://example.com/hesabe/return",
  "failureUrl": "https://example.com/hesabe/return",
  "version": "2.0"
}
```

| Field | What to send |
|---|---|
| `merchantCode` | Your merchant code. |
| `amount` | A string with exactly three decimals. Your server computes it. |
| `currency` | `KWD`. |
| `paymentType` | `0`. The app chooses the method, so one session serves every method. |
| `orderReferenceNumber` | Your own order number. Hesabe returns it with the payment. |
| `responseUrl`, `failureUrl` | The same two URLs for every payment. Nothing has to exist at them: the SDK stops the navigation before it loads. |
| `version` | `"2.0"`. A session that carries a customer for saved cards is `"3.0"`. |

Hesabe's answer is encrypted the same way. Decrypted, it has the session's `token` and
`response.data`:

```json
{
  "status": true,
  "code": 200,
  "token": "842217...",
  "response": { "data": "9e5a960d..." }
}
```

- `response.data` is what the app needs. It is a hex string of about 190 characters. It
  opens this one payment and cannot create another, so it is safe on the device.
- `token` is what your server looks the payment up by afterwards. Store it with the
  order.

The endpoint your app calls is yours to shape. The app says what was ordered, never what
it costs, and gets the session back. This is the one the demo is written against:

```http
POST /payments/session
{"quantity": 2}

200 OK
{"data": "9e5a960d...", "token": "842217...", "reference": "ORDER-1001", "amount": "0.500"}
```

Check: open `https://sandbox.hesabe.com/payment?data=` followed by the `data` string in a
browser. Hesabe's payment page appears.

## Step 3. Configure the SDK

```kotlin
import com.hesabe.sdk.HesabeConfiguration
import com.hesabe.sdk.HesabeEnvironment
import com.hesabe.sdk.ReturnURLs

val configuration = HesabeConfiguration(
    environment = HesabeEnvironment.sandbox,
    returnURLs = ReturnURLs("https://example.com/hesabe/return"),
    merchantDisplayName = "Example Store",
)
```

| Value | What it is |
|---|---|
| `environment` | `HesabeEnvironment.sandbox` or `HesabeEnvironment.production`. A session works only on the gateway that created it. |
| `returnURLs` | The `responseUrl` and `failureUrl` from Step 2. The SDK ends the payment when Hesabe navigates to either. `ReturnURLs(success, failure)` takes two different ones. |
| `merchantDisplayName` | The title above the payment page. |

None of these is secret. Create the configuration once and reuse it.

## Step 4. Present the checkout

The checkout sheet is an activity of the SDK's own, started through Android's Activity
Result API. Create the sheet with your activity or fragment, as a property: Android takes
no new result callbacks once the activity has started.

```kotlin
import com.hesabe.sdk.HesabeSession
import com.hesabe.sdk.PaymentMethod
import com.hesabe.sdk.PaymentResult
import com.hesabe.sdk.ui.HesabeCheckoutSheet

class CheckoutActivity : ComponentActivity() {
    private val checkout = HesabeCheckoutSheet(this, configuration) { result ->
        when (result) {
            is PaymentResult.Paid -> showReceipt(result.transaction.orderReference)
            is PaymentResult.CardSaved -> reloadSavedCards()
            is PaymentResult.Failed, PaymentResult.Canceled, is PaymentResult.NotStarted -> offerToPayAgain()
            is PaymentResult.Pending, is PaymentResult.Unconfirmed -> showOrderIsBeingChecked()
        }
    }

    private fun pay(dataFromYourServer: String) {
        val session = HesabeSession(dataFromYourServer)
        checkout.present(session, methods = listOf(PaymentMethod.knet, PaymentMethod.card))
    }
}
```

`HesabeSession` throws `HesabeError.Configuration` for a string that is not a session's
`data`.

In Jetpack Compose, the sheet is an Activity Result contract. This is how the demo's
screen starts it and takes its result:

```kotlin
val checkout = rememberLauncherForActivityResult(HesabeCheckoutSheet.Contract()) { result ->
    model.finish(result)
}
val request = model.sheetRequest
LaunchedEffect(request) {
    if (request != null) {
        checkout.launch(request)
        model.sheetPresented()
    }
}
```

The request is the session, the configuration and the methods:

```kotlin
sheetRequest = HesabeCheckoutSheet.Request(order.session, Config.hesabe, flow.methods)
```

The sheet is on screen as soon as it is called. It shows a loader while it reads the
session, while the payment page opens and while it asks Hesabe how the payment ended, so
a tap is always answered. The customer leaves through Cancel, and the sheet closes itself
when the payment has a result. The system Back button does what Cancel does.

Check: on the sandbox, pay with KNET test card `8888880000000001`, expiry `09/30`, PIN
`1234`. The sheet shows "Payment complete" and returns `PaymentResult.Paid`.

## Step 5. Handle the result

The sheet returns one of seven results. Every one comes from asking Hesabe, never from
the redirect.

| Result | Meaning | What the app does |
|---|---|---|
| `Paid` | Hesabe confirms the payment. | Show the receipt. |
| `CardSaved` | Hesabe stored the card and charged nothing. | Reload the saved cards. |
| `Failed` | Hesabe recorded the attempt and it did not go through. | Offer to pay again with a new session. |
| `Pending` | Hesabe has the payment and has not settled it. | Do not charge again. Check later. |
| `Canceled` | The customer closed the payment and Hesabe has no transaction. | Nothing was charged. |
| `Unconfirmed` | The flow ended and Hesabe could not be asked. | The customer may have been charged. Check from your server. |
| `NotStarted` | The session was refused or the page never loaded. | Nothing was charged. Create a new session. |

They are the seven kinds of `PaymentResult`, so a `when` over a result has no `else`.
`Paid`, `CardSaved`, `Failed` and `Pending` carry a `HesabeTransaction`, Hesabe's record
of the payment:

| Property | What it holds |
|---|---|
| `status` | Hesabe's status word: `SUCCESSFUL`, `FAILED`, or `AUTHORIZED` for a saved card. |
| `amount` | The amount with three decimals, as Hesabe writes it. |
| `orderReference` | The `orderReferenceNumber` your server sent. |
| `token` | The session token. |
| `paymentID`, `transactionID` | Hesabe's ids for the payment. |
| `trackID`, `terminal` | The gateway's track id and terminal. |
| `authCode` | The bank's authorisation code, when Hesabe reports one. |
| `paymentType` | Hesabe's name for the method used, for example `KNET`. |
| `cardType`, `maskedCard` | The card scheme and the masked number, when Hesabe reports them. |
| `datetime` | Kuwait time (UTC+3) with no zone, as Hesabe writes it. |
| `rawJSON` | The whole record as indented JSON. |

`rawJSON` includes the customer's name, email and mobile number as your server sent them
to Hesabe. Keep it out of logs and off the screens your customers see.

`Unconfirmed` and `NotStarted` carry a `HesabeError` that says why: `Configuration`,
`Connection`, `Rejected` or `NoTransaction`.

A session is single use. After any result except `NotStarted`, the next attempt needs a
new session from your server.

## Step 6. Confirm the payment on your server

The result in the app is for the screen. It travelled through the customer's device, so
it does not release an order. Your server asks Hesabe itself, with your keys:

1. When it creates the session, your server stores the `token` with the order.
2. When the app reports a result, or when Hesabe's webhook arrives, your server looks the
   payment up by that token with the Transaction Enquiry API:
   `GET https://api.hesabe.com/api/transaction/<token>`, with the `accessCode` header.
3. The order is paid when Hesabe's record says `SUCCESSFUL` and its amount and order
   reference are the order's.

A session nobody has paid has no transaction, and Hesabe answers "not found".

The demo's server answers the app like this, and the demo shows the two answers side by
side:

```http
POST /payments/confirm
{"token": "842217..."}

200 OK
{"paid": true, "status": "SUCCESSFUL", "transaction": {...}}
```

Check: after a sandbox payment, your server's lookup and the SDK's result agree.

## Use cases

### Let the customer choose a method

Pass several methods. The sheet shows a native list of those enabled on your account,
each with Hesabe's logo, then opens the chosen one.

```kotlin
checkout.present(session, methods = listOf(PaymentMethod.knet, PaymentMethod.card, PaymentMethod.amex))
```

A method that is not enabled on the account is left out of the list. If only one of them
is enabled the sheet opens it directly, and if none is the sheet returns `NotStarted`.
Closing the list returns `Canceled`.

### Open one method directly

Pass one method. The sheet skips the list and opens that method:
`listOf(PaymentMethod.knet)` goes straight to KNET's page.

```kotlin
checkout.present(session, methods = listOf(PaymentMethod.knet))
```

A payment method is Hesabe's payment type id. `PaymentMethod.knet` is 1,
`PaymentMethod.card` is 2 and `PaymentMethod.amex` is 7. Any other id works as
`PaymentMethod(18)`. Apple Pay, types 9 to 14, and Google Pay, type 16, are not part of
this version of the Android SDK: the method list never offers them.

### Take a card in Hesabe's card form

Pass `listOf(PaymentMethod.card)`, or let the customer pick the card in the method list.
The sheet shows Hesabe's embedded card form under your app's own title bar: the card
fields and a pay button, with 3-D Secure in the same sheet.

```kotlin
checkout.present(session, methods = listOf(PaymentMethod.card))
```

Hesabe has one card type per card gateway: 2 is Visa and Mastercard through MPGS, and 5
is the same cards through CyberSource. Which one an account has is Hesabe's setting, so
`PaymentMethod.card` means Visa and Mastercard on either, and `PaymentMethod.amex` stands
for types 7 and 8 the same way. Pass `PaymentMethod.card` and build nothing on the
gateway's id.

The form needs the Direct Method on your account. Without it, and for American Express
until the form lists it for your account, the sheet opens Hesabe's payment page for the
card instead.

### Use Hesabe's hosted payment page

Pass no methods. The sheet opens Hesabe's Indirect Method page, where the customer
chooses among every method enabled on your account.

```kotlin
checkout.present(session)
```

The page is Hesabe's own and lists what the account has. Google Pay on that page is not
supported in this version of the SDK: tapped in the sheet on the sandbox in December
2026, it opened Google's sign-in page in place of Hesabe's page. Cancel closes the sheet,
and nothing is charged.

### Offer to save the card during a payment

Saved cards belong to a Hesabe customer, and every call that touches them needs your
keys, so they are your server's. The app shows the card form and the list.

Your server creates the Hesabe customer once per user, with
`POST api/direct-payment/customer`, and keeps the `customer_id` it returns in the user's
row:

```json
{
  "merchantCode": "842217",
  "name": "Demo Customer",
  "email": "demo.customer@example.com",
  "mobile_number": "50000001"
}
```

Hesabe refuses a second customer with the same email or mobile number.

To offer saving, your server puts the customer on the session. These three fields join
the payload from Step 2:

```json
{
  "saveCard": true,
  "customer_id": 4026,
  "version": "3.0"
}
```

The app presents the session as before. Once a card number is typed, the card form shows
"I agree that my card details will be securely saved". A customer who agrees and pays
gets `Paid`, and the card is in your server's list afterwards.

### Save a card without a charge

Your server creates the same session with amount `"0.000"`. The form's button reads "Save
Card", nothing is charged, and the SDK returns `CardSaved`. The session decides what the
sheet shows, so the app passes no methods:

```kotlin
private val addCard = HesabeCheckoutSheet(this, configuration) { result ->
    if (result is PaymentResult.CardSaved) reloadSavedCards()
}

addCard.present(HesabeSession(zeroAmountSessionFromYourServer))
```

The form refuses a card the customer has already saved: "This card is already saved.
Please use your saved card to proceed."

| Saving while paying | Saving without a charge | The result | The card in the demo's list |
|---|---|---|---|
| <img src="images/card-form-consent.png" width="190" alt="The card form with the consent line"> | <img src="images/save-card-form.png" width="190" alt="The card form with a Save Card button"> | <img src="images/result-card-saved.png" width="190" alt="The demo's result for a saved card"> | <img src="images/saved-cards.png" width="190" alt="The demo's saved cards"> |

### List, charge and remove saved cards

| What happens | Who does it | Hesabe call |
|---|---|---|
| List the customer's cards | Your server | `GET api/direct-payment/cards` |
| Pay with a saved card | Your server | `POST api/direct-payment/charge-card` |
| Remove a card | Your server | `DELETE api/direct-payment/cards/{cardId}` |

`HesabeSavedCard` decodes Hesabe's `cards` list unchanged, so your server can pass the
list through:

```kotlin
val cards = HesabeSavedCard.decodeList(answerFromYourServer)
title.text = cards[0].displayName  // Mastercard •••• 0008
```

`decodeList` takes the `cards` array itself, or an answer that holds it as `cards`.

To pay with a saved card, the app sends the card's `id` to your server, and your server
charges it. This is the demo's charge, in the place of your server:

```kotlin
// With the customer on the charge, Hesabe refuses a card saved by anyone else.
// Sent once and never again: Hesabe has no idempotency keys, so a retry is a
// second charge.
val answer = send(
    "POST", "api/direct-payment/charge-card",
    JSONObject()
        .put("card_id", card.id)
        .put("amount", amount)
        .put("customer_id", customer)
        .put("order_reference", reference))
```

A charge has no page and no 3-D Secure: Hesabe authenticated the card when it was saved.
The answer to your server is the result, `CAPTURED` when paid, so there is nothing for
the SDK to confirm. Ask the customer before charging: the demo asks "Pay KWD 0.250 with
Mastercard •••• 0008?".

Before removing a card, your server checks that it belongs to the signed-in customer:
Hesabe's call takes any card id of the merchant. The saved-card calls allow 30 a minute.

### Show a result screen

The SDK's own confirmation is one line in the sheet: "Payment complete", "Card saved" or
"Payment not completed". The screen after it is yours. The demo's result screen shows
what a customer and a support agent need, and where each row comes from:

| Row | Source |
|---|---|
| Amount | `transaction.amount` |
| Method, with Hesabe's logo | `transaction.paymentType`, `HesabeLogos.badge` |
| Card | `transaction.maskedCard` |
| Order reference | `transaction.orderReference` |
| Payment ID, Transaction ID | `transaction.paymentID`, `transaction.transactionID` |
| Payment token | The `token` your server returned with the session |
| Date and time | `transaction.datetime` |
| Status | `transaction.status` |
| Auth code | `transaction.authCode` |
| Track ID, Terminal | `transaction.trackID`, `transaction.terminal` |
| What the SDK reported | The `PaymentResult` |
| What the server confirmed with Hesabe | Your server's own lookup, from Step 6 |
| Raw response | `transaction.rawJSON`, for a developer build |

| Paid | Bank details and verification | Canceled |
|---|---|---|
| <img src="images/result-paid.png" width="210" alt="A paid result"> | <img src="images/result-verification.png" width="210" alt="Bank and gateway details, and the SDK's answer beside the server's"> | <img src="images/result-canceled.png" width="210" alt="A canceled payment with no transaction at Hesabe"> |

Show amounts as Hesabe reports them. Do not compute them on the device.

### Let the customer pay again after a failed payment

`Failed` means Hesabe recorded the attempt and nothing was charged. The session is spent,
so "Try again" asks your server for a new one and presents it. This is how the demo
starts every payment, and how it starts one again:

```kotlin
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
```

`server` stands in for your server in the demo. The spinner stays on the button from the
tap until the payment has a result, so a payment cannot be started twice.

### Check a payment that is pending or unconfirmed

`Pending` and `Unconfirmed` mean the customer may have been charged. Do not offer to pay
again. Offer "Check status again", which asks Hesabe by the session token:

```kotlin
val result = HesabeClient(Config.environment).settle(token, afterReturn = false)
```

Then have your server confirm it, as in Step 6. Your server is also where a payment that
stays unconfirmed is settled, from the webhook or a later lookup.

### Settle payments the app never saw finish

A customer can pay in a banking app and never come back, and Android can close the app
during 3-D Secure. The SDK writes each session token down before the payment page opens.
Call this once at launch, from a coroutine:

```kotlin
val settled = HesabeClient(HesabeEnvironment.sandbox).recoverPayments(applicationContext)
```

It returns the payments that have since been paid, saved or failed. Show them as results
and have your server confirm them.

One payment can be reported twice. When Android closes the app while the sheet is open
and the customer comes back, Android brings the sheet back with the app. The sheet asks
Hesabe about its payment and returns the result as usual, and a `recoverPayments` called
at that same launch can return the same payment. So act on a result once per token, and
leave the recovery out while a sheet of yours is open. The demo keeps the payment it gave
to the sheet in its saved state, which outlives the app's process, and looks there first:

```kotlin
private suspend fun recover() {
    // The checkout sheet is still open for this payment, and reports it itself.
    if (attempt != null) return
    val settled = HesabeClient(Config.environment).recoverPayments(getApplication<Application>())
```

A payment the sheet returned as `Unconfirmed` or `Pending` stays written down, and a
later `recoverPayments` returns it once it is paid, saved or failed.

### Show Arabic, or your own wording

The few words the SDK shows itself are in `HesabeStrings`. `HesabeStrings.automatic`, the
default, is Arabic when the app's language is Arabic and English otherwise, and Hesabe's
card form is asked for the same language. To change a text, start from a language and
replace it:

```kotlin
val strings = HesabeStrings.english.copy(paid = "Thank you. Your order is on its way.")

private val checkout = HesabeCheckoutSheet(this, configuration, strings) { result -> handle(result) }
```

`HesabeCheckoutSheet.Request` takes the same `strings` argument.

In Arabic the sheet lays itself out from right to left. Android does that only in an app
whose manifest says `android:supportsRtl="true"`.

### Show Hesabe's logos in your own screens

The method list draws Hesabe's own logo for each method on a white badge, so it reads the
same in light and dark mode. Your own buttons and rows can use the same badge:

```kotlin
HesabeMethodLogo(context).apply { method = PaymentMethod.knet }  // a view
val badge = HesabeLogos.badge(context, PaymentMethod.knet)       // a Bitmap or null, in a coroutine
```

In Compose, the demo draws the badge like this:

```kotlin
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
```

The logos are fetched once from Hesabe's assets bucket,
`hesabe-assets-ir.s3.eu-west-1.amazonaws.com`, by payment type id. A method Hesabe has no
logo for shows its name alone. Where an app or a network allows only named hosts, allow
that host too.

### Draw every screen yourself

The `hesabe` module has no UI. It reads a session, builds the page addresses and asks
Hesabe for the outcome:

```kotlin
import com.hesabe.sdk.HesabeClient

val client = HesabeClient(HesabeEnvironment.sandbox)
val details = client.details(session)                       // token, amount, enabled methods
val methods = details.offered(listOf(PaymentMethod.knet, PaymentMethod.card))
val page = client.paymentURL(session, PaymentMethod.knet)

// Load `page` in your own web view. When it navigates to one of your return URLs:
val result = client.settle(details.token, afterReturn = true)
```

`details` and `settle` are suspending functions. `details` throws a `HesabeError` when
the session cannot be read.

The checkout sheet does a number of things around that web view which your own screen
then has to do: [How it works](HOW-IT-WORKS.md#what-the-web-view-has-to-do) lists them.
Keep `details.token` until the payment is settled. `recoverPayments` covers only the
payments the SDK's own sheet started.

## Test on the sandbox

| Method | Test card | Expiry | Code | Result |
|---|---|---|---|---|
| KNET | `8888880000000001` | `09/30` | PIN `1234` | Paid |
| Visa or Mastercard | `5123450000000008` | `01/39` | `100` | Paid |

- KNET's sandbox page asks for the card, then shows a Confirm step.
- After the card form's pay button the sandbox shows a 3-D Secure emulator page, "ACS
  Emulator for 3DS V2". Its default result, "(Y) Authentication/Account Verification
  Successful", goes on to the payment when you tap Submit (December 2026).
- A sandbox session is paid on `sandbox.hesabe.com` only, and a production session on
  `api.hesabe.com` only.

## Go live

1. Your server creates sessions on `https://api.hesabe.com` with your production keys.
2. The app's configuration says `HesabeEnvironment.production`.
3. `returnURLs` in the app match the `responseUrl` and `failureUrl` your server sends.
4. Your server confirms every payment before it releases the order.
5. No merchant key is in the app. The demo's `SandboxMerchantServer.kt` is not in it
   either.
6. The SDK keeps the tokens of payments in flight in a `SharedPreferences` file of its
   own, `com.hesabe.sdk`, in your app's private storage. A token is dropped when its
   payment is settled, or after a week.
7. A release build minified with R8 needs no rule for the SDK.

## Run the demo

The demo is this guide as a complete app: one product, a quantity, the checkout sheet
four ways, saved cards, a result screen for every payment, and a payment history. Open
the repository's folder in Android Studio and run the `demo` configuration on an emulator
or a device, or run `./gradlew :demo:installDebug`. There is nothing else to install or
start.

A demo that runs by itself has no server to keep the keys on. One file,
[`SandboxMerchantServer.kt`](../demo/src/main/kotlin/com/hesabe/demo/SandboxMerchantServer.kt),
does a server's work inside the app with Hesabe's published sandbox keys. It is fixed to
the sandbox and is not part of the SDK. Do not ship it and do not copy it into an app:
anything compiled into an app can be read out of it. Each of its functions is one
endpoint of the server you build:

| The app calls | It sends | Your server answers |
|---|---|---|
| `POST /payments/session` | `{"quantity": 2, "saveCard": false}` | `{"data": "9e5a960d...", "token": "842217...", "reference": "ORDER-1001", "amount": "0.500"}` |
| `POST /payments/confirm` | `{"token": "842217..."}` | `{"paid": true, "status": "SUCCESSFUL", "transaction": {...}}` |
| `POST /cards/session` | `{}` | The same answer as `/payments/session`, with amount `"0.000"`. |
| `GET /cards` | | `{"cards": [...]}`, Hesabe's list unchanged. |
| `POST /cards/charge` | `{"cardId": 2001, "quantity": 2}` | `{"paid": true, "status": "CAPTURED", "amount": "0.500", "reference": "ORDER-1002"}` |
| `POST /cards/remove` | `{"cardId": 2001}` | `{"removed": true}` |

The paths are yours to name. Your server takes the customer from its own login, never
from a value the app sends.

## If something goes wrong

- `NotStarted(Rejected("Failed to decrypt data parameter"))`: the string is not a
  session's `response.data`.
- `NotStarted(Rejected("Checkout session not found or already processed"))`: Hesabe's
  answer for a session that was already paid (sandbox, December 2026). Create a new one.
- `NotStarted(Configuration("none of the requested payment methods is enabled..."))`:
  the methods you passed are not enabled on the account. Ask Hesabe to enable them.
- The sheet stays on your own return page: `returnURLs` does not match the `responseUrl`
  your server sent.
- `NotStarted(Rejected("the payment page answered HTTP 403"))`: Hesabe refused to serve
  the card form. It is served to in-app web views only.
- The card form has no "save" checkbox: the session has no `customer_id`, or `saveCard`
  is not `true`. On a paid session it appears once a card number is typed.
- The card form says "This card is already saved": charge the saved card from your server.
- Your server gets "Too Many Attempts": the saved-card calls allow 30 a minute.
- `Unconfirmed(NoTransaction)` after the customer returned, or after a page of the
  payment failed to load: Hesabe had not recorded a payment within ten seconds. Look it up
  from your server.
- KNET opens and nothing happens after the bank app: the bank app did not return. The
  payment is settled at the next launch by `recoverPayments`.
- The method list shows names without logos: the app or the network blocks
  `hesabe-assets-ir.s3.eu-west-1.amazonaws.com`.
- The app stops with "attempting to register while current state is RESUMED": the
  `HesabeCheckoutSheet` was created too late. Create it as a property of the activity or
  fragment.
- `NotStarted(Configuration("this device has no working System WebView"))`: Android
  System WebView is disabled or is being updated on the device.
- The build stops at `checkDebugAarMetadata`: the app compiles against an API level
  below 34.
- The sheet in Arabic is laid out from left to right: the app's manifest does not say
  `android:supportsRtl="true"`.
