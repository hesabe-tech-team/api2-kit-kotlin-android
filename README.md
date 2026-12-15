# Hesabe Android SDK: KNET, cards and saved cards with no keys in the app

The SDK takes one payment session from your server and does the rest: it shows the
payment, follows the customer through KNET or 3-D Secure, asks Hesabe how the payment
ended, and returns that to your app. Cards are entered in Hesabe's embedded card form
inside the app, which can also save the card for your server to charge later.

Your merchant keys stay on your server. The app holds the session's `data` string, which
opens one payment and cannot create another. The SDK does no encryption.

[`hesabe/`](hesabe) and [`hesabe-ui/`](hesabe-ui) are the SDK's two modules.
[`demo/`](demo) is a complete app that runs against the sandbox from Android Studio with
nothing else to start: one file in it stands in for your server. Nothing is hosted.

[`docs/INTEGRATION.md`](docs/INTEGRATION.md) is the integration guide, with every use
case and its code. [`docs/HOW-IT-WORKS.md`](docs/HOW-IT-WORKS.md) explains what happens
at each step of a payment.

Status, 3 December 2026: every Hesabe call the SDK makes was run against the sandbox.
The two modules and the demo app are compiled, and both modules unit tested, by GitHub
Actions. The demo built from commit `ade35cf` was driven by a script on an Android
emulator (Android 17, API 37, System WebView 145) on 3 December 2026, against the
sandbox: a KNET payment from the method list, a KNET payment closed with Cancel, a card
payment through 3-D Secure in the card form, a card saved without a charge, a charge on
that saved card, removing the card, a card payment that saves the card, and the Indirect
Method page with a KNET payment made from it. Each payment made in the sheet ended on
the result screen with the server's own confirmation beside the SDK's, and the two agreed
every time.

On that build and day, with a payment page open: links a web view has no use for, a page
that failed to load, the web view's process ending and the app's process ending. On
earlier commits of this branch: the system Back button, the sheet in Arabic and in dark
mode, "Try again" with the connection off, and the SDK as published to a local Maven
repository, built into a separate app compiled against API 34 and minified with R8.
[What has been run](docs/HOW-IT-WORKS.md#what-has-been-run) has each run and its result.

On 14 December 2026 version `1.0.0`, as JitPack built it from the tag, was installed into
a separate app and run on an Android emulator (Android 16, API 36, System WebView 133)
against the sandbox: a KNET payment, an American Express payment in the card form, and an
American Express card that the test gateway declines. What the app received and what
Hesabe's transaction enquiry said agreed each time.

Not run: a physical device, a production account, an Android release older than 16, a
System WebView without profiles, a Visa or Mastercard that is declined, and a banking app
taking over from KNET's page.

## What you need before starting

1. A Hesabe merchant account with its keys from Merchant Panel, Profile, Merchant Keys:
   merchant code, access code, secret key (32 characters), IV key (16 characters). They go
   on your server, never in the app.
2. A server endpoint that calls Hesabe's Checkout API. Step 1 describes it.
3. For cards in the embedded form and for saved cards: the Direct Method enabled on your
   account (email support@hesabe.com).
4. An app with `minSdk` 24 (Android 7.0) or later and `compileSdk` 34 or later. An app
   written in Kotlin needs Kotlin 2.2 or later.

## Step 1. Create the session on your server

Your server sends the usual Checkout API request, encrypted with your keys, to
`POST https://api.hesabe.com/checkout` (`https://sandbox.hesabe.com/checkout` for the
sandbox). This is the payload before encryption:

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

- `paymentType` is `0`. The app chooses the method, so one session serves every method.
- `responseUrl` and `failureUrl` are the same two URLs for every payment. Nothing has to
  exist at them: the SDK stops the navigation before it loads.
- `amount` is a string with exactly three decimals.

Hesabe answers with a `token` and `response.data`. Return `response.data` to the app. It
is a hex string of about 190 characters.

The endpoint your app calls is yours to shape. The app says what was ordered, never what
it costs, and gets the session back. This is the one the demo is written against:

```http
POST /payments/session
{"quantity": 2}

200 OK
{"data": "9e5a960d...", "token": "842217...", "reference": "ORDER-1001", "amount": "0.500"}
```

`data` is all the SDK takes. `token` is what your server looks the payment up by
afterwards, and `reference` and `amount` name the payment in the app.

Check: open `https://sandbox.hesabe.com/payment?data=` followed by that string in a
browser. Hesabe's payment page appears.

## Step 2. Add the dependency

The SDK is built from this repository's tags by [JitPack](https://jitpack.io). Add
JitPack to the repositories in `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

And the SDK to your app module's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.hesabe-tech-team.api2-kit-kotlin-android:hesabe-ui:1.0.0")
}
```

`hesabe-ui` is the checkout sheet and brings `hesabe`, the part with no UI, with it. The
SDK's manifest adds the `INTERNET` permission and the sheet's activity to your app.

Check: `import com.hesabe.sdk.ui.HesabeCheckoutSheet` compiles.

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

`returnURLs` are the `responseUrl` and `failureUrl` from Step 1. The SDK ends the payment
when Hesabe navigates to either.

## Step 4. Present the checkout

Create the sheet with your activity or fragment, as a property. Android takes no new
result callbacks once the activity has started.

```kotlin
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

In Jetpack Compose, the sheet is an Activity Result contract:

```kotlin
val checkout = rememberLauncherForActivityResult(HesabeCheckoutSheet.Contract()) { result ->
    handle(result)
}

checkout.launch(
    HesabeCheckoutSheet.Request(session, configuration, listOf(PaymentMethod.knet, PaymentMethod.card)))
```

`methods` decides what the customer sees:

| `methods` | The customer sees |
|---|---|
| one method, `listOf(PaymentMethod.knet)` | That method's page directly. |
| `listOf(PaymentMethod.card)` | Hesabe's embedded card form: the card fields and a pay button, with 3-D Secure in the same sheet. |
| several, `listOf(PaymentMethod.knet, PaymentMethod.card, PaymentMethod.amex)` | A native list of those enabled on your account, each with its logo, then the chosen method. |
| none | Hesabe's Indirect Method: its own hosted page, where the customer chooses among every enabled method. |

A payment method is Hesabe's payment type id: `PaymentMethod.knet` is 1,
`PaymentMethod.card` is 2, `PaymentMethod.amex` is 7. Any other id works as
`PaymentMethod(18)`. Apple Pay, types 9 to 14, and Google Pay, type 16, are not part of
this version of the Android SDK: the method list never offers them, and Google Pay on
Hesabe's hosted page does not complete in the sheet.

Hesabe has one card type per card gateway: 2 is Visa and Mastercard through MPGS, and 5
is the same cards through CyberSource. Which one an account has is Hesabe's setting, so
`PaymentMethod.card` means Visa and Mastercard on either. On an account with 5 and not 2,
the sheet offers 5 for it. `PaymentMethod.amex`, type 7, stands for type 8 the same way.

The logos are Hesabe's own, fetched from Hesabe's assets bucket by payment type id
(`PaymentMethod.logoURL`) and drawn on a white badge. For your own buttons and rows,
`HesabeMethodLogo` is the same badge as a view and `HesabeLogos.badge(context, method)`
is its bitmap, for Compose. A method Hesabe has no logo for shows its name alone.

The sheet is on screen as soon as you call it. It shows a loader while it reads the
session, while the payment page opens ("Connecting to KNET…", "Opening secure card
form…") and while it asks Hesabe how the payment ended, so a tap is always answered.
A lost connection while the session is read is reported in the sheet with a "Try again"
button. The texts are in `HesabeStrings`, in English and Arabic.

The sheet is an activity of the SDK's own. The customer leaves it through Cancel, and the
system Back button does what Cancel does, so the end of every payment is looked up. The
result still arrives when Android has closed your app's process behind the sheet.

The card form is Hesabe's page at `pay/webview`, shown in the sheet under your app's own
title bar. The card number is typed into Hesabe's page and sent by it to Hesabe: it never
passes through your app's code or your server. The sheet shows the form for a card on
every account with the Direct Method. American Express opens Hesabe's payment page until
the form lists it for the account, and so does every card on an account without the
Direct Method.

Check: on the sandbox, pay with KNET test card `8888880000000001`, expiry `09/30`, PIN
`1234`. The sheet shows "Payment complete" and returns `PaymentResult.Paid`. Then pay
with `listOf(PaymentMethod.card)` and test card `5123450000000008`, expiry `01/39`,
security code `100`. The sandbox shows a 3-D Secure emulator page: tap Submit. The card
is paid in the form and the sheet returns `PaymentResult.Paid`.

### The seven results

| Result | Meaning | What the app does |
|---|---|---|
| `Paid` | Hesabe confirms the payment. | Show the receipt. |
| `CardSaved` | Hesabe stored the card and charged nothing. See Step 5. | Reload the saved cards. |
| `Failed` | Hesabe recorded the attempt and it did not go through. | Offer to pay again with a new session. |
| `Pending` | Hesabe has the payment and has not settled it. | Do not charge again. Check later. |
| `Canceled` | The customer closed the payment and Hesabe has no transaction. | Nothing was charged. |
| `Unconfirmed` | The flow ended and Hesabe could not be asked. | The customer may have been charged. Check from your server. |
| `NotStarted` | The session was refused or the page never loaded. | Nothing was charged. Create a new session. |

They are the seven kinds of `PaymentResult`. `Paid`, `CardSaved`, `Failed` and `Pending`
carry Hesabe's record of the payment as a `HesabeTransaction`: the status, amount, order
reference, payment and transaction ids, track id, terminal, authorisation code and
Hesabe's own date. Its `rawJSON` is the whole record for a developer to read. It includes
the customer's name, email and mobile number, so keep it out of logs.

## Step 5. Save cards and charge them later

Saved cards belong to a Hesabe customer, and every call that touches them needs your
keys, so they are your server's. The app shows the card form and the list.

| What happens | Who does it | Hesabe call |
|---|---|---|
| Create the customer, once per user | Your server | `POST api/direct-payment/customer` |
| Offer to save the card during a payment | Your server, in the session | `POST checkout` with `saveCard` and `customer_id` |
| Save a card without a charge | Your server, in the session | `POST checkout` with amount `0.000`, `saveCard` and `customer_id` |
| Enter the card | The SDK | Hesabe's card form |
| List the customer's cards | Your server | `GET api/direct-payment/cards` |
| Pay with a saved card | Your server | `POST api/direct-payment/charge-card` |
| Remove a card | Your server | `DELETE api/direct-payment/cards/{cardId}` |

### On your server

A session that offers to save the card carries the customer. These three fields join the
payload from Step 1, and `version` becomes `"3.0"`:

```json
{
  "saveCard": true,
  "customer_id": 4026,
  "version": "3.0"
}
```

The card form then shows "I agree that my card details will be securely saved", once a
card number has been typed. With amount `"0.000"` the line is there from the start, the
form's button reads "Save Card", nothing is charged, and the SDK returns
`PaymentResult.CardSaved`.

[`SandboxMerchantServer.kt`](demo/src/main/kotlin/com/hesabe/demo/SandboxMerchantServer.kt)
in the demo makes each of these calls, in the place of your server. This is its
saved-card charge:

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
The answer to your server is the result, `CAPTURED` when paid.

### In the app

Add a card with the same sheet. The session decides what the sheet shows:

```kotlin
private val addCard = HesabeCheckoutSheet(this, configuration) { result ->
    if (result is PaymentResult.CardSaved) reloadSavedCards()
}

addCard.present(HesabeSession(zeroAmountSessionFromYourServer))
```

`HesabeSavedCard` decodes Hesabe's `cards` list unchanged, so your server can pass the
list through:

```kotlin
val cards = HesabeSavedCard.decodeList(answerFromYourServer)
title.text = cards[0].displayName  // Mastercard •••• 0008
```

To pay with a saved card, the app sends its `id` to your server, and your server charges
it. The card form does not list saved cards in an app, and it refuses a card the customer
has already saved: "This card is already saved. Please use your saved card to proceed."

Check: on the sandbox, add card `5123450000000008`. The sheet shows "Card saved", your
server's list has one card, and a charge of `0.250` on it answers `CAPTURED`.

## Step 6. Settle payments the app never saw finish

A customer can pay in a banking app and never come back, and Android can close the app
during 3-D Secure. The SDK writes each session token down before the payment page opens.
Call this once at launch:

```kotlin
val settled = HesabeClient(HesabeEnvironment.sandbox).recoverPayments(applicationContext)
```

It is a suspending function, and it returns the payments that have since been paid,
saved or failed. A payment whose sheet Android brought back with the app is returned by
that sheet too, so act on a result once per token. The
[integration guide](docs/INTEGRATION.md#settle-payments-the-app-never-saw-finish) shows
the demo's guard.

## Run the demo

The demo is the integration above as a complete app: one product, a quantity, the
checkout sheet four ways, and saved cards. Open this folder in Android Studio and run the
`demo` configuration on an emulator or a device, or run `./gradlew :demo:installDebug`.
There is nothing else to install or start.

### The keys in the demo are for the sandbox only

A demo that runs by itself has no server to keep the keys on, so
[`SandboxMerchantServer.kt`](demo/src/main/kotlin/com/hesabe/demo/SandboxMerchantServer.kt)
does a server's work inside the app: it holds Hesabe's published sandbox keys, encrypts
with them and calls `https://sandbox.hesabe.com`. It is fixed to the sandbox and it is
not part of the SDK. `hesabe/` and `hesabe-ui/` hold no keys and no encryption.

Do not ship that file and do not copy it into an app. Anything compiled into an app can
be read out of it, so keys in an app are keys anyone can use: to create sessions for any
amount, to read your transactions and to charge your customers' saved cards. In a live
app the merchant keys and that code are on your server, and each of the file's functions
is one endpoint the app calls over HTTPS:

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

### What the demo shows

- The stand-in server holds the price. The app sends a quantity and receives a session.
- A pay button shows a spinner from the tap until the payment has a result, and nothing
  else can be started meanwhile.
- "Indirect Method" opens Hesabe's hosted payment page, where the customer chooses the
  method.
- The pay buttons, the saved cards and the result screen show Hesabe's logo for the
  method, with `HesabeLogos.badge`.
- Every payment ends on a result screen: the status, Hesabe's details of the payment,
  what the SDK reported beside what the server confirmed with Hesabe, and Hesabe's
  answers as JSON with a Copy button. Only the server's answer may release an order.
- A failed payment offers "Try again", which takes a new session. A pending or
  unconfirmed one offers "Check status again".
- "Payment history" keeps the last 50 results on the device and reopens any of them.
- "Offer to save the card" puts the demo's customer on the session. "Add a card" saves one
  without a charge. Tapping a saved card asks "Pay KWD 0.250 with Mastercard •••• 0008?",
  then the server charges it. Edit shows Remove beside each card, which removes it after
  a confirmation. The demo creates one Hesabe customer and remembers it on the device.
- A payment the app never saw finish is settled at the next launch and opens as a
  result.
- What the app is told is in
  [`Config.kt`](demo/src/main/kotlin/com/hesabe/demo/Config.kt): the return URL and the
  price it shows.
- Its order references start with `AND-`, so the shared sandbox account shows which demo
  made an order.

## How the SDK works

Under `hesabe/src/main/kotlin/com/hesabe/sdk/` and
`hesabe-ui/src/main/kotlin/com/hesabe/sdk/ui/`:

| File | What it does |
|---|---|
| `hesabe`: `HesabeSession.kt` | Holds the session's `data`. Unwraps an embedded session. |
| `hesabe`: `HesabeClient.kt` | The keyless calls: session details, payment page and card form addresses, outcome. |
| `hesabe`: `HesabeTransaction.kt` | A payment as Hesabe recorded it, and the seven results. |
| `hesabe-ui`: `HesabeCheckoutSheet.kt` | The sheet as your app sees it: `present`, and the contract for Compose. |
| `hesabe-ui`: `HesabeCheckoutActivity.kt` | Reads the session, shows the method list, the card form or the page, settles the result. |
| `hesabe-ui`: `HesabeLogos.kt` | Hesabe's logo for each method, fetched once and drawn on a badge, for the method list and for your own screens. |
| `hesabe-ui`: `PaymentPage.kt` | Hesabe's page or card form in a web view: bank app hand-off, 3-D Secure popups, return detection. |
| `hesabe-ui`: `StatusView.kt` | What the sheet shows between pages: a loader with a line of text, the settled result, a failure with "Try again". |
| `hesabe`: `HesabeSavedCard.kt` | One saved card as Hesabe lists it, for your server to pass through. |
| `hesabe`: `HesabePendingPayments.kt` | The tokens of payments in flight, kept across launches. |

The Hesabe calls, as run on the sandbox in December 2026:

| Call | Answer |
|---|---|
| `GET api/checkout-details?data=<data>` | The session's token, amount, currency and enabled payment types. |
| `GET payment?data=<data>` | Hesabe's page with every method. |
| `GET payment?data=<data>&paymentType=1` | A redirect straight to KNET. |
| `GET pay/webview?data=<data>&locale=en` | The embedded card form. HTTP 403 to anything but an in-app web view. |
| `GET api/transaction/enquire/<token>` | The transaction once one exists; 404 "Transaction not found" before. `SUCCESSFUL` when paid, `AUTHORIZED` with amount `0.000` for a saved card. |

### Things that matter

- The result comes from `api/transaction/enquire`, never from the redirect. Reaching
  `responseUrl` proves nothing.
- The result is for the screen. Release the order from your server, which asks Hesabe's
  Transaction Enquiry itself or acts on the webhook by looking the payment up.
- A session is single use. After any result except `NotStarted`, the next attempt needs
  a new session.
- Send `response.data` to the app, not `token`. The payment page does not open with the
  token.
- Hesabe serves the card form to in-app web views only. The SDK leaves the web view's
  user agent as Android sets it: a browser's user agent, and a web view asking for
  desktop pages, get HTTP 403.
- The card form works with the plain session from Step 1. `channel` and `paymentType` 2
  are not needed for it.
- The card gateway behind the form is Hesabe's setting, and it can change: the sandbox's
  moved from MPGS to CyberSource between 17 and 26 November 2026 and was MPGS again on
  3 December 2026. The SDK reads it from the session, so pass `PaymentMethod.card` and
  build nothing on the gateway's id.
- A saved-card charge is one request with no page. Your server sends it once and never
  retries it: Hesabe has no idempotency keys.
- The SDK adds no JavaScript interface to its web view and runs no script of its own in
  a bank's page.
- The payment's web view has a store of its own, a web view profile, emptied when the
  payment ends. Your app's own web views and their cookies are not touched. If Android
  ends the app with a payment page open, that store is deleted when the next sheet opens.
- A System WebView without profiles has no such store. There the payment shares your
  app's web view store, and the SDK removes the storage and the site-wide cookies of the
  pages the payment went through.
  [How it works](docs/HOW-IT-WORKS.md#payments-the-app-never-saw-finish) says what stays.
- Amounts are shown as Hesabe reports them, never computed on the device.
- The logos come from `hesabe-assets-ir.s3.eu-west-1.amazonaws.com`, a host other than
  the gateway. Where an app or a network allows only named hosts, the list shows the
  names alone until that host is allowed.
- For Arabic, the sheet lays itself out from right to left. Android does that only in an
  app whose manifest says `android:supportsRtl="true"`.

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
  payment is settled by Step 6 at the next launch.
- The app stops with "attempting to register while current state is RESUMED": the
  `HesabeCheckoutSheet` was created too late. Create it as a property of the activity or
  fragment.
- `NotStarted(Configuration("this device has no working System WebView"))`: Android
  System WebView is disabled or is being updated on the device.
- The build stops at `checkDebugAarMetadata`: the app compiles against an API level
  below 34.

## Licence

MIT
