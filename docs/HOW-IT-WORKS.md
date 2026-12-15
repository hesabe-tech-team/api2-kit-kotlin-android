# Hesabe Android SDK: how it works

The SDK takes one payment session from your server and does the rest on the device: it
shows the payment, follows the customer through KNET or 3-D Secure, asks Hesabe how the
payment ended, and returns that to your app.

This page explains what happens at each step and why it is built that way. The
[integration guide](INTEGRATION.md) has the steps and the code.

## A session, not a key

Hesabe's APIs are called with a merchant's access code, secret key and IV key. Anything
compiled into an app can be read out of it, so keys in an app are keys anyone can use: to
create sessions for any amount, to read the merchant's transactions and to charge its
customers' saved cards.

So the SDK is built on a session. Your server creates it with the Checkout API and sends
the app one string, `response.data`. That string opens one payment and cannot create
another.

| | Your server | The app and the SDK | Hesabe |
|---|---|---|---|
| Merchant keys | Holds them. | Never sees them. | Issued them. |
| The price | Computes it. | Sends what was ordered, never what it costs. | Charges what the session says. |
| The session's `data` | Receives it from Hesabe. | Holds it for one payment. | Created it. |
| The session's `token` | Stores it with the order. | Reads it from the session, to ask for the outcome. | Records the payment under it. |
| The card number | Never sees it. | Never sees it: it is typed into Hesabe's page. | Receives it. |
| The result | Confirms it with its keys before releasing the order. | Shows it to the customer. | Is the source of it. |

The SDK contains no encryption. Everything it sends to Hesabe is the session's `data`
or the session's token.

## A payment, step by step

```text
Customer        App and SDK                Your server              Hesabe
   |  taps Pay      |                           |                      |
   |--------------->|  POST /payments/session   |                      |
   |                |-------------------------->|  POST /checkout      |
   |                |                           |--------------------->|
   |                |                           |  token, data         |
   |                |  data                     |<---------------------|
   |                |<--------------------------|                      |
   |                |  GET api/checkout-details?data=                  |
   |                |------------------------------------------------->|
   |                |  token, amount, enabled methods                  |
   |                |<-------------------------------------------------|
   |  method list   |                           |                      |
   |<---------------|                           |                      |
   |  chooses KNET  |  GET payment?data=&paymentType=1                 |
   |--------------->|------------------------------------------------->|
   |  KNET's page, in the sheet                                        |
   |<------------------------------------------------------------------|
   |  pays          |                           |                      |
   |------------------------------------------------------------------>|
   |                |  navigation to responseUrl, stopped by the SDK   |
   |                |<-------------------------------------------------|
   |                |  GET api/transaction/enquire/<token>             |
   |                |------------------------------------------------->|
   |                |  SUCCESSFUL                                      |
   |                |<-------------------------------------------------|
   |  "Payment      |  POST /payments/confirm   |                      |
   |   complete"    |-------------------------->|  GET api/transaction/<token>
   |<---------------|                           |--------------------->|
   |                |  paid                     |  SUCCESSFUL          |
   |  receipt       |<--------------------------|<---------------------|
   |<---------------|                           |                      |
```

1. The app asks your server for a session. It sends what was ordered.
2. Your server computes the amount, calls `POST /checkout` with `paymentType` `0`, stores
   the `token` with the order and returns `response.data` to the app.
3. The app presents the checkout sheet with the session. The sheet is on screen at once,
   with a loader.
4. The SDK reads the session with `GET api/checkout-details?data=<data>`. Hesabe answers
   with the session's token, amount, currency and the payment types enabled for it.
5. The SDK writes the token down on the device, then opens the payment in a web view
   inside the sheet.
6. The customer pays on Hesabe's, KNET's or the bank's page.
7. Hesabe navigates to the session's `responseUrl` or `failureUrl`. The SDK stops that
   navigation before it loads and covers the page with "Confirming your payment…".
8. The SDK asks Hesabe how the payment ended, with
   `GET api/transaction/enquire/<token>`, and returns the result to the app.
9. The app shows the result. Your server confirms it with its own keys before it
   releases the order.

Steps 4 and 8 need no key. The session's `data` and token are enough for them and for
nothing else.

## What the checkout sheet shows

| The method list | Opening the method | KNET's page | Hesabe's card form |
|---|---|---|---|
| <img src="images/method-list.png" width="180" alt="The method list"> | <img src="images/sheet-connecting.png" width="180" alt="Connecting to KNET"> | <img src="images/knet-page.png" width="180" alt="KNET's page in the sheet"> | <img src="images/card-form.png" width="180" alt="Hesabe's card form in the sheet"> |

- The sheet is an activity of the SDK's own, over your app's screen. It is started the
  moment `present` is called, and the request for the session's details runs behind its
  loader.
- A lost connection while the session is read is reported in the sheet with a "Try
  again" button. Reading a session changes nothing at Hesabe, so it is safe to repeat.
- The method list is native. It shows the methods you asked for that the account has,
  each with Hesabe's logo and the amount above them.
- The payment page is Hesabe's, in a web view under your app's title bar. A loader with
  a line of text ("Connecting to KNET…", "Opening secure card form…") covers it until
  the first page has finished loading.
- When the flow ends the page is covered again while Hesabe is asked, and the settled
  outcome stays on screen for a moment before the sheet closes: "Payment complete",
  "Card saved" or "Payment not completed".
- Cancel is the way out, and the system Back button does what Cancel does. Back never
  steps through the payment's pages and never closes the sheet unasked, so the end of
  every payment is seen and looked up.
- The sheet keeps its page through rotation, a change to dark mode and a change of
  language: it handles those changes itself, because a new activity would lose the
  payment half-way.

## How each method opens

`methods` in `present` decides what the SDK opens. One session, created with
`paymentType` `0`, serves all of them.

| The app passes | The SDK opens | What Hesabe serves |
|---|---|---|
| `listOf(PaymentMethod.knet)` | `GET payment?data=<data>&paymentType=1` | A redirect straight to KNET's page. |
| `listOf(PaymentMethod.card)` | `GET pay/webview?data=<data>&locale=en` | The embedded card form: the card fields and a pay button, with 3-D Secure in the same page. |
| Several methods | The native list, then the chosen method as above. | |
| No methods | `GET payment?data=<data>` | Hesabe's Indirect Method page, with every method enabled on the account. |

Apple Pay, payment types 9 to 14, and Google Pay, type 16, are left out of the method
list whatever the app passes.

### Cards and card gateways

Hesabe has one payment type per card gateway: 2 is Visa and Mastercard through MPGS, 5
is the same cards through CyberSource, and 7 and 8 are American Express. Which gateway
an account has is Hesabe's setting, and it can change: the sandbox account listed MPGS on
17 November 2026, CyberSource from 26 November 2026 and MPGS again on 3 December 2026.

The SDK reads the gateway from the session and does not ask the app to know it:

- `PaymentMethod.card` is offered as whichever of 2 and 5 the account has.
  `PaymentMethod.amex` stands for 7 and 8 the same way.
- A card opens in the embedded card form when the account has the Direct Method. The
  form uses the account's gateway whichever card type was asked for.
- A card on an account without the Direct Method, and American Express until the form
  lists it for the account, opens Hesabe's payment page for that card type instead.

Hesabe serves the card form to in-app web views only. An Android web view names itself
with a `wv` token in its user agent, and the form answered HTTP 200 to it. A browser's
user agent, and a web view asking for desktop pages, got HTTP 403 (sandbox, December
2026). The SDK leaves the user agent as Android sets it.

## How the result is decided

The flow in the web view ends in one of four ways: Hesabe navigates to a return URL, the
customer taps Cancel or goes back, the first page fails to load, or a later page fails.
None of them says how the payment ended. Reaching `responseUrl` proves nothing. So in
every case the SDK asks Hesabe, with `GET api/transaction/enquire/<token>`:

| What Hesabe has for the token | How the flow ended | Result |
|---|---|---|
| An attempt with status `SUCCESSFUL` | Any way | `Paid` |
| An attempt with status `AUTHORIZED` and amount `0.000` | Any way | `CardSaved` |
| An attempt with status `FAILED`, `CANCELLED` or `DECLINED` | Any way | `Failed` |
| An attempt with any other status | Any way | `Pending` |
| No transaction: HTTP 404 "Transaction not found" | A return | `Unconfirmed(NoTransaction)` |
| No transaction | Cancel, or the system Back button | `Canceled` |
| No transaction | The first page never loaded | `NotStarted` |
| No transaction | A page failed, or the web view stopped, after the first page was shown | `Unconfirmed(NoTransaction)` |
| No answer from Hesabe | Any way | `Unconfirmed` |

- After a return a transaction is expected, so the lookup is repeated for about ten
  seconds while Hesabe records it: five lookups at most, because Hesabe limits lookups.
- After Cancel there is one lookup. A customer who paid and then tapped Cancel still gets
  `Paid`.
- When the first page never loaded there is one lookup. No transaction then means that
  nothing was paid: `NotStarted`.
- When a page fails after the first one was shown, or the web view's process stops, the
  customer may already have paid on the page or in a banking app. Hesabe is asked as
  after a return. No transaction is then `Unconfirmed(NoTransaction)`, never
  `NotStarted`: the token stays written down, and `recoverPayments` asks again at the
  next launch.
- A session Hesabe has recorded several attempts for is paid if any of them is.

`SUCCESSFUL`, for a paid KNET and card payment, and `AUTHORIZED` with amount `0.000`, for
a card saved without a charge, were read with this SDK on the sandbox in December 2026.
`FAILED`, for a declined card and for an abandoned 3-D Secure, was read on the sandbox in
November 2026 with Hesabe's iOS SDK, which decides the result the same way.

### Why your server confirms it

The result the SDK returns is Hesabe's answer, read on the customer's device. A device
can be tampered with, so that answer is for the screen. Your server stored the session's
token when it created the session. It asks Hesabe's Transaction Enquiry API by that
token, with its keys, and releases the order when the record is paid and its amount and
order reference are the order's. A webhook from Hesabe is a prompt for the same lookup.

The demo shows both answers on its result screen, "What the SDK reported" beside "What
the server confirmed with Hesabe".

## Payments the app never saw finish

A customer can pay in a banking app and never come back, and Android can close the app
during 3-D Secure. Hesabe has no idempotency keys, so a payment must never be sent twice
to find out.

The SDK writes the session's token to a `SharedPreferences` file of its own,
`com.hesabe.sdk`, before the payment page opens. It removes the token when Hesabe reports
the payment paid, failed or never attempted. A token that is still there at the next
launch is a payment whose end the app did not see: `HesabeClient.recoverPayments` asks
Hesabe about each and returns those that have since been paid, saved or failed. Tokens
older than a week are dropped.

Android can also close the app's process while the sheet is open, for example while the
customer is in a banking app. When the customer comes back, Android creates the sheet
again. The page and what was typed in it are gone, and a session cannot be opened twice,
so the sheet goes straight to asking Hesabe and returns what it finds. A payment Hesabe
has no record of is then `Unconfirmed`, never `Canceled`, and its token stays written
down for `recoverPayments`.

So the same payment can reach the app twice: from the sheet Android brought back, and
from a `recoverPayments` called at that launch. An app acts on a result once per token,
and does not call `recoverPayments` while a sheet of its own is open.

The token is the only thing the SDK itself keeps on the device. What the payment's pages
keep is in the web view's store, and the SDK removes it:

- On a System WebView with profiles, the payment has a store of its own, a profile named
  `hesabe-checkout`. Its cookies, storage and cache are emptied when the payment ends,
  and your app's own web views are not touched.
- When Android ends the app with a payment page open, nothing empties the profile at
  that moment. It is deleted, with its files, when the next sheet opens, and that
  includes the sheet Android brings back for the same payment.
- On a System WebView without profiles, the payment shares your app's web view store.
  When the payment ends, the SDK deletes the storage of the pages the payment went
  through and expires those pages' cookies that were set for the whole site (`Path=/`).
  A cookie set for a narrower path, the cookies and storage of a frame from another
  site, and the shared cache stay. When Android ends the app with the page open, nothing
  is removed.

The logos are public images, fetched with the platform's own HTTP client and kept in
memory while the app runs.

## Saved cards

A saved card belongs to a Hesabe customer, and every call that creates the customer,
lists the cards, charges one or removes one needs the merchant keys. So those calls are
your server's, and the SDK has none of them.

| What happens | Who does it | Hesabe call |
|---|---|---|
| Create the customer, once per user | Your server | `POST api/direct-payment/customer` |
| Offer to save the card during a payment | Your server, in the session | `POST checkout` with `saveCard` and `customer_id` |
| Save a card without a charge | Your server, in the session | `POST checkout` with amount `0.000`, `saveCard` and `customer_id` |
| Enter the card | The SDK | Hesabe's card form |
| List the customer's cards | Your server | `GET api/direct-payment/cards` |
| Pay with a saved card | Your server | `POST api/direct-payment/charge-card` |
| Remove a card | Your server | `DELETE api/direct-payment/cards/{cardId}` |

The SDK's part is the card form. The session tells it what to show:

- A session with `saveCard` and a customer makes the form show "I agree that my card
  details will be securely saved", once a card number has been typed.
- A session with amount `0.000` and a customer makes the form's button read "Save Card".
  Hesabe authenticates the card, stores it and charges nothing. It records that as
  `AUTHORIZED` with amount `0.000`, which the SDK returns as `CardSaved`.

A charge on a saved card is one request from your server with no page and no 3-D Secure:
Hesabe authenticated the card when it was saved. The answer is the result, `CAPTURED`
when paid. Your server sends it once and never retries it, because a retry is a second
charge.

## What the web view has to do

`PaymentPage` is the web view behind the sheet. An app that draws its own screen with the
`hesabe` module has to do the same things:

- **Stop the return.** Hesabe returns to `responseUrl` with a redirect, and a bank can
  return with a posted form, which `shouldOverrideUrlLoading` is not asked about. The SDK
  checks the URL in `shouldOverrideUrlLoading`, `shouldInterceptRequest`,
  `onPageStarted` and `doUpdateVisitedHistory`, and ends the flow in each, so a slow or
  missing page on the merchant's site cannot strand a customer who has paid. Nothing is
  ever fetched from a return URL.
- **Hand off to banking apps.** KNET and several issuers send the customer to a banking
  app with a link that is not a web address: a custom URL scheme, or Android's
  `intent://`. A web view shows an error page for those. The SDK opens them with the
  system, as a browser would: only an activity that declares itself browsable, and never
  a component the page picked by name. A link to one of the device's files or to another
  app's content is refused, and a link the system cannot read is ignored.
- **Open popups in place.** Some 3-D Secure pages open with `target="_blank"` or
  `window.open`. With multiple windows off, the web view loads them in the same view.
- **Turn on what the pages need.** JavaScript and DOM storage are off in a new Android
  web view. KNET's page, Hesabe's card form and 3-D Secure pages need both.
- **Leave the cookie rules alone.** An Android web view refuses cookies set from a
  frame of another site. The card form's 3-D Secure frame was paid through with that
  rule in place (sandbox, December 2026), so the SDK does not relax it.
- **Leave the user agent alone.** Hesabe's card form answers a browser's user agent with
  HTTP 403.
- **Keep as little as the web view allows.** The payment has its own web view profile,
  emptied when the payment ends and deleted at the next sheet if the app was ended first.
  [Payments the app never saw finish](#payments-the-app-never-saw-finish) says what
  stays on a System WebView without profiles.
- **Inject no script.** No `addJavascriptInterface` and no `evaluateJavascript`: the SDK
  reads everything off navigations.
- **Accept no bad certificate.** A page whose certificate the device does not trust ends
  the flow, and Hesabe is asked what happened.
- **Treat an early HTTP error as a refusal.** An error status on the first page is
  Hesabe refusing the session, and the result is `NotStarted`.
- **Make Back a Cancel.** The system Back button ends the flow the way Cancel does, with
  a lookup. A web view's own Back would walk through a bank's pages.

## The Hesabe calls

As run on the sandbox in December 2026:

| Call | Who makes it | Answer |
|---|---|---|
| `POST checkout` | Your server | The session's `token` and `response.data`. |
| `GET api/checkout-details?data=<data>` | The SDK | The session's token, amount, currency and enabled payment types. HTTP 400 "Failed to decrypt data parameter" for 192 hex characters that are not a session. HTTP 404 "Checkout session not found or already processed" for a session that was paid. |
| `GET payment?data=<data>` | The SDK | Hesabe's page with every method. |
| `GET payment?data=<data>&paymentType=1` | The SDK | A redirect straight to KNET. |
| `GET pay/webview?data=<data>&locale=en` | The SDK | The embedded card form. HTTP 403 to anything but an in-app web view. |
| `GET api/transaction/enquire/<token>` | The SDK | The transaction once one exists; 404 "Transaction not found" before. |
| `GET api/transaction/<token>` | Your server | Hesabe's record of the payment, for the confirmation. |
| `POST api/direct-payment/customer` | Your server | The `customer_id` saved cards belong to. |
| `GET api/direct-payment/cards` | Your server | The customer's saved cards. |
| `POST api/direct-payment/charge-card` | Your server | The charge, `CAPTURED` when paid. |
| `DELETE api/direct-payment/cards/{cardId}` | Your server | The card is removed. |

The hosts an app using the SDK reaches:

| Host | For |
|---|---|
| `sandbox.hesabe.com` or `api.hesabe.com` | The session, the payment pages, the card form and the outcome. |
| KNET's, the bank's and the card gateway's own hosts | The pages the customer pays and authenticates on, inside the web view. |
| `hesabe-assets-ir.s3.eu-west-1.amazonaws.com` | The method logos. |

## The files

Under `hesabe/src/main/kotlin/com/hesabe/sdk/` and
`hesabe-ui/src/main/kotlin/com/hesabe/sdk/ui/`:

| File | What it does |
|---|---|
| `hesabe`: `HesabeSession.kt` | Holds the session's `data`. Unwraps an embedded session. |
| `hesabe`: `HesabeClient.kt` | The keyless calls: session details, payment page and card form addresses, outcome. |
| `hesabe`: `CheckoutDetails.kt` | What Hesabe says about a session: amount, enabled methods, the card gateway. |
| `hesabe`: `HesabeTransaction.kt` | A payment as Hesabe recorded it, and the seven results. |
| `hesabe`: `HesabePendingPayments.kt` | The tokens of payments in flight, kept across launches. |
| `hesabe`: `HesabeSavedCard.kt` | One saved card as Hesabe lists it, for your server to pass through. |
| `hesabe-ui`: `HesabeCheckoutSheet.kt` | The sheet as your app sees it: `present`, and the Activity Result contract. |
| `hesabe-ui`: `HesabeCheckoutActivity.kt` | Reads the session, shows the method list, the card form or the page, settles the result. |
| `hesabe-ui`: `MethodPickerView.kt` | The native method list. |
| `hesabe-ui`: `PaymentPage.kt` | Hesabe's page or card form in a web view: bank app hand-off, 3-D Secure popups, return detection. |
| `hesabe-ui`: `LinkRoute.kt` | Which links the page loads, which go to another app and which are refused. |
| `hesabe-ui`: `Settlement.kt` | How Hesabe is asked once the page has ended, and what no transaction means then. |
| `hesabe-ui`: `PaymentWebData.kt` | The payment's own web view store, and emptying it. |
| `hesabe-ui`: `StatusView.kt` | What the sheet shows between pages: a loader with a line of text, the settled result, a failure with "Try again". |
| `hesabe-ui`: `HesabeLogos.kt` | Hesabe's logo for each method, fetched once and drawn on a badge. |
| `hesabe-ui`: `HesabeStrings.kt` | The SDK's own texts, in English and Arabic. |

## Things that matter

- The result comes from `api/transaction/enquire`, never from the redirect.
- The result is for the screen. Release the order from your server.
- A session is single use. After any result except `NotStarted`, the next attempt needs a
  new session.
- Send `response.data` to the app, not `token`. The payment page does not open with the
  token.
- A saved-card charge is one request with no page. Your server sends it once and never
  retries it.
- Amounts are shown as Hesabe reports them, never computed on the device.
- `HesabeTransaction.rawJSON` holds the customer's name, email and mobile number. Keep it
  out of logs.

## What has been run

- Every Hesabe call above was run against the sandbox in December 2026.
- The two modules and the demo app are compiled, and both modules unit tested (37 tests
  in `hesabe`, 7 in `hesabe-ui`), by GitHub Actions on every push. The same run publishes
  the two modules to a local Maven repository with the command in `jitpack.yml`.
- The demo built from commit `ade35cf` was driven by a script on an Android emulator
  (Android 17, API 37, System WebView 145) against the sandbox on 3 December 2026. Each
  run ended on the demo's result screen, which shows what the SDK reported beside what
  the demo's server stand-in read from Hesabe:

  | Run | What the SDK reported | What the server read from Hesabe |
  |---|---|---|
  | KNET from the method list | `Paid`, status `SUCCESSFUL` | `SUCCESSFUL` |
  | KNET, closed with Cancel | `Canceled` | No transaction |
  | A card through the card form and 3-D Secure | `Paid`, status `SUCCESSFUL` | `SUCCESSFUL` |
  | A card saved with a `0.000` session | `CardSaved`, status `AUTHORIZED` | `AUTHORIZED` |
  | A charge on that saved card | Not involved: the server charges | `CAPTURED` |
  | That card removed | Not involved | The customer's list of cards came back empty |
  | A card payment that saves the card | `Paid`, status `SUCCESSFUL` | `SUCCESSFUL`, and the card was in the customer's list |
  | The Indirect Method page, KNET chosen on it | `Paid`, status `SUCCESSFUL` | `SUCCESSFUL` |

  The screenshots in these guides were taken in those runs.
- On that build, the same day, with KNET's page shown in the sheet:
  - The page was sent to five links a web view has no use for: an `intent:` link the
    system cannot read, a `file:` link, a `content:` link, and an `intent:` link carrying
    each of those two. The app kept running, the page stayed, and Cancel returned
    `Canceled`.
  - The page was sent to a host that does not exist. The sheet showed "Confirming your
    payment…" and returned `Unconfirmed(NoTransaction)`, and the token stayed written
    down.
  - The web view's renderer process was ended. The app kept running, and the sheet
    returned `Unconfirmed(NoTransaction)` the same way.
  - The app's process was ended. On return the sheet came back, returned
    `Unconfirmed(NoTransaction)`, and the payment's web view profile was gone from the
    app's data.
- On earlier commits of this branch, the same emulator and day, and not repeated on
  `ade35cf`: a payment cancelled with the system Back button, the sheet in Arabic and in
  dark mode, and "Try again" after the connection was turned off and on again. A cookie
  and a storage entry written by one payment's pages were looked for in the next
  payment's web view, and were not there.
- Also on earlier commits: the two modules, published to a local Maven repository, were
  built into a separate app that compiles against API 34 with Kotlin 2.2.10. Its debug
  build and, with the modules of commit `9ba5fe4`, its release build minified with R8
  each opened the method list and KNET's page and returned `Canceled`.
- Version `1.0.0`, as JitPack built it from the tag, was installed into a separate app
  from `https://jitpack.io`, the way
  [Step 1 of the integration guide](INTEGRATION.md#step-1-add-the-sdk) describes, and run
  on an Android emulator (Android 16, API 36, System WebView 133) against the sandbox on
  14 December 2026. The app writes the result it receives to the log, and Hesabe's
  transaction enquiry was read for each payment:

  | Run | What the SDK reported | What the enquiry said |
  |---|---|---|
  | KNET from the method list | `Paid` | `SUCCESSFUL` |
  | American Express from the method list, test card `340000000002708` in the card form | `Paid` | `SUCCESSFUL`, `payment_type` `AMEX` |
  | The same with test card `370000000000002`, which the test gateway declines | `Failed`, status `FAILED` | `FAILED`, `payment_type` `AMEX` |

  American Express was turned on for the sandbox account on 13 December 2026. The card
  form lists it as `AMEX`, so the sheet opens the form for it, and the form asked no 3-D
  Secure question for either card.
- Not run: a physical device, a production account, an Android release older than 16, a
  System WebView without profiles, a Visa or Mastercard that is declined, a banking app
  taking over from KNET's page, a first page that fails to load, rotation with a payment
  open, and a screen reader.
- Google Pay on Hesabe's Indirect Method page was tapped once in the sheet, on an earlier
  commit and the same emulator, which has no Google account. Google's sign-in page opened
  in place of Hesabe's page, and Cancel returned `Canceled`. No Google Pay payment has
  been made.
- JitPack has built the tag `1.0.0`, with both modules (read on 14 December 2026). It
  builds a tag the first time an app asks for it.
