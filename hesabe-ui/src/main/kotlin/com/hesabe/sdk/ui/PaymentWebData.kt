package com.hesabe.sdk.ui

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Where a payment's cookies and site storage live, and how they are removed when it ends.
 * Card entry and gateway cookies must not outlive the payment inside the app.
 *
 * An Android web view has no store that forgets by itself. So the payment page gets a
 * profile of its own, which is deleted with everything in it, and the app's own web views
 * and their cookies are never touched. A System WebView too old to have profiles shares
 * the app's store: there the SDK removes the cookies and the storage of the pages the
 * payment visited, and nothing else.
 */
internal class PaymentWebData private constructor(private val hasOwnProfile: Boolean) {
    /** The pages the payment went through, for the store that is shared. */
    private val visited = LinkedHashSet<String>()

    /** Notes a page of the payment. */
    fun visit(url: String) {
        if (!hasOwnProfile && (url.startsWith("https://") || url.startsWith("http://"))) visited += url
    }

    /** Removes what the payment left. Call it once the web view is destroyed. */
    fun forget() {
        if (hasOwnProfile) {
            deleteProfile()
            return
        }
        val cookies = CookieManager.getInstance()
        for (url in visited) {
            val page = Uri.parse(url)
            val host = page.host ?: continue
            WebStorage.getInstance().deleteOrigin("${page.scheme}://${page.authority}")

            // A cookie is removed by setting it again, expired, for the domain it was set
            // for: the host itself, or any domain above it.
            val names = cookies.getCookie(url)?.split(';')?.map { it.substringBefore('=').trim() }.orEmpty()
            val domains = generateSequence(host) { domain ->
                domain.substringAfter('.', "").takeIf { '.' in it }
            }
            for (name in names) {
                cookies.setCookie(url, "$name=; Max-Age=0; Path=/")
                for (domain in domains) cookies.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=$domain")
            }
        }
        cookies.flush()
    }

    companion object {
        private const val PROFILE = "hesabe-checkout"

        /**
         * Gives [webView] its store. It must be called before the web view is asked to
         * do anything else.
         */
        fun attach(webView: WebView): PaymentWebData {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                return PaymentWebData(hasOwnProfile = false)
            }
            // A payment that the system ended early left its profile behind.
            deleteProfile()
            ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            WebViewCompat.setProfile(webView, PROFILE)
            return PaymentWebData(hasOwnProfile = true)
        }

        /** Deletes the payment profile, if one is there and no web view is using it. */
        fun deleteProfile() {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
            try {
                ProfileStore.getInstance().deleteProfile(PROFILE)
            } catch (_: IllegalStateException) {
                // A web view still holds it. The next payment deletes it before it starts.
            }
        }
    }
}
