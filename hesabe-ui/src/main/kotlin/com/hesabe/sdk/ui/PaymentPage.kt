package com.hesabe.sdk.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.hesabe.sdk.HesabeError
import com.hesabe.sdk.ReturnURLs
import java.io.ByteArrayInputStream
import java.net.URISyntaxException

/**
 * Shows Hesabe's payment page and reports when the payment flow has ended. It never says
 * how it ended: the checkout sheet asks Hesabe for that.
 *
 * @param onShown called once, when the first page has finished loading. Until then the
 *   sheet covers the page with a loader.
 * @param onProgress called with `true` while a later page of the flow loads: the bank's
 *   page after KNET's, or the way back to Hesabe. The sheet spins in its bar meanwhile.
 * @param onOutcome called once, with how the flow ended.
 * @throws RuntimeException when the device has no working System WebView.
 */
internal class PaymentPage(
    private val activity: Activity,
    private val pageURL: String,
    private val returnURLs: ReturnURLs,
    private val onShown: () -> Unit,
    private val onProgress: (Boolean) -> Unit,
    private val onOutcome: (Outcome) -> Unit,
) {
    sealed interface Outcome {
        /** Hesabe navigated to a return URL. */
        data object Returned : Outcome

        /** The customer tapped Cancel, or went back. */
        data object Canceled : Outcome

        /**
         * The page could not be loaded, or it stopped.
         *
         * @property pageWasShown true when the first page had loaded before that. From
         *   then on the customer may have paid on it or in a banking app behind it, so
         *   the failure is no proof that nothing happened.
         */
        data class Failed(val error: HesabeError, val pageWasShown: Boolean) : Outcome
    }

    private val webView = WebView(activity)
    private val data = PaymentWebData.attach(webView)

    /** The web view, for the sheet to place under its status. */
    val view: View get() = webView

    private val mainThread = Handler(Looper.getMainLooper())
    private var hasFinished = false

    /**
     * False until the first page has finished loading. An HTTP error before that is
     * Hesabe refusing the session, not a step of the payment.
     */
    private var hasShownPage = false

    /** The page the main frame last asked for. Written on the web view's own thread. */
    @Volatile
    private var mainFrameURL = pageURL

    init {
        configure(webView.settings)
        // Android's web view refuses cookies set from a frame of another site, and Chrome
        // takes them. An issuer's 3-D Secure page runs in such a frame inside Hesabe's
        // card form, so the web view is set to do what the browser it was built for does.
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.webViewClient = Client()
        apply(Palette.of(activity))
    }

    // No addJavascriptInterface and no evaluateJavascript anywhere in this class: the
    // SDK reads everything off navigations and puts no script of its own into a bank's
    // page.
    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(settings: WebSettings) {
        // Both are off by default in an Android web view, and KNET's page, Hesabe's card
        // form and 3-D Secure pages need both.
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // A new window opens in place: with multiple windows off, `target="_blank"` and
        // `window.open` load in this web view, which is where some 3-D Secure pages send
        // the customer. The second setting lets a page do that without a tap.
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = true
        // What a browser does with a page that was not built for a phone: lay it out at
        // its own width and let the customer zoom.
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        // A payment page has no business with the device's files.
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        // The user agent is left alone. Hesabe serves the card form to an Android web
        // view, which its `wv` token names, and answers HTTP 403 to a browser's user
        // agent (sandbox, December 2026).
    }

    /** Takes the colours of light or dark mode. */
    fun apply(palette: Palette) {
        // Hesabe's card form has a transparent page around the fields, so the sheet's
        // background shows through.
        webView.setBackgroundColor(palette.background)
    }

    fun load() {
        webView.loadUrl(pageURL)
    }

    /**
     * Cancel, and system Back. Not "payment failed": a charge may be in flight, or
     * already taken in a banking app. The sheet asks Hesabe before it says anything.
     */
    fun cancel() {
        finish(Outcome.Canceled)
    }

    /** Stops the page where it is. The sheet covers it while Hesabe is asked what happened. */
    fun stop() {
        webView.stopLoading()
        onProgress(false)
    }

    /** Ends the web view and removes what the payment left in it. */
    fun destroy() {
        hasFinished = true
        mainThread.removeCallbacksAndMessages(null)
        webView.stopLoading()
        (webView.parent as? ViewGroup)?.removeView(webView)
        data.forget(webView)
        webView.destroy()
    }

    private fun finish(outcome: Outcome) {
        if (hasFinished) return
        hasFinished = true
        onOutcome(outcome)
    }

    private fun fail(error: HesabeError) {
        finish(Outcome.Failed(error, pageWasShown = hasShownPage))
    }

    /** Every callback funnels through here, so they cannot disagree. */
    private fun endIfReturn(url: String?): Boolean {
        if (url == null || !returnURLs.matches(url)) return false
        finish(Outcome.Returned)
        return true
    }

    // MARK: - Banking apps

    /**
     * KNET and several issuers hand the customer to a banking app with a link that is
     * not a web address: a custom scheme, or Android's `intent://`. A web view shows an
     * error page for those. The system opens them, as a browser would.
     */
    private fun openOutside(url: String) {
        val intent = try {
            if (url.startsWith("intent:", ignoreCase = true)) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
        } catch (_: URISyntaxException) {
            return
        } catch (_: RuntimeException) {
            // The link is the page's own text, and the platform's reader throws more than
            // it declares: a NumberFormatException for `intent:#Intent;launchFlags=zz;end`
            // (Android 17).
            return
        }
        // An intent link names its own data. The device's files and other apps' content
        // are never handed on: Android ends an app that passes a `file:` link to another
        // one (FileUriExposedException, Android 17).
        if (LinkRoute.of(intent.scheme) == LinkRoute.Refuse) return
        // What a browser allows a page: activities that declare themselves browsable,
        // and never a component the page picked by name.
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.component = null
        intent.selector = null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // No app takes the link. An intent link can name a page to show in its place.
            val fallback = intent.getStringExtra("browser_fallback_url") ?: return
            if (fallback.startsWith("https://")) webView.loadUrl(fallback)
        } catch (_: RuntimeException) {
            // A SecurityException when the app that takes the link does not let other
            // apps start it. Whatever else the system throws for a page's link, the
            // payment page stays as it is: a link never ends the app.
        }
    }

    // MARK: - WebViewClient

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            // The return URL is never loaded: a slow or missing page on the merchant's
            // site must not strand a customer who has paid.
            if (request.isForMainFrame && endIfReturn(url)) return true

            return when (LinkRoute.of(request.url.scheme)) {
                LinkRoute.Load -> false
                LinkRoute.Refuse -> true
                LinkRoute.Outside -> {
                    // 3-D Secure runs in a frame inside Hesabe's card form, so a link to
                    // a banking app can come from a frame. There it has to be the
                    // customer's own tap.
                    if (request.isForMainFrame || request.hasGesture()) openOutside(url)
                    true
                }
            }
        }

        /**
         * Every request passes here before it reaches the network, on a thread of the
         * web view's own. `shouldOverrideUrlLoading` is not asked about a form that is
         * posted, so a return by POST is stopped here, and nothing is ever fetched from
         * a return URL.
         */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!request.isForMainFrame) return null
            val url = request.url.toString()
            mainFrameURL = url
            if (!returnURLs.matches(url)) return null
            mainThread.post {
                if (endIfReturn(url)) webView.stopLoading()
            }
            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (endIfReturn(url)) {
                view.stopLoading()
                return
            }
            data.visit(url)
            if (hasShownPage && !hasFinished) onProgress(true)
        }

        override fun onPageFinished(view: WebView, url: String) {
            onProgress(false)
            // Once the flow has ended the cover stays: it is showing the confirmation
            // by then.
            if (hasFinished || endIfReturn(url)) return
            // The first page is on screen.
            if (!hasShownPage) {
                hasShownPage = true
                onShown()
            }
        }

        /** A page that reached a return URL without loading anything, by script. */
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            endIfReturn(url)
        }

        override fun onReceivedHttpError(
            view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse,
        ) {
            if (!request.isForMainFrame || hasShownPage || errorResponse.statusCode < 400) return
            fail(HesabeError.Rejected("the payment page answered HTTP ${errorResponse.statusCode}"))
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            onProgress(false)
            fail(HesabeError.Connection(error.description?.toString() ?: "the page did not load"))
        }

        /** A certificate the device does not trust is never accepted. */
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            // A picture or a script from a host with a bad certificate is left out of the
            // page. Only the page itself ends the payment.
            if (error.url == mainFrameURL) {
                fail(HesabeError.Connection("the payment page's certificate is not trusted"))
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            fail(HesabeError.Connection("the payment page stopped"))
            // The sheet goes on to ask Hesabe. Without this the app would be closed.
            return true
        }
    }
}
