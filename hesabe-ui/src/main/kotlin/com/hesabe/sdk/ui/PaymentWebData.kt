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
 * profile of its own, which is emptied when the payment ends, and the app's own web views
 * and their cookies are never touched. When Android ends the app with the page open,
 * nothing empties the profile then: the next sheet deletes it.
 *
 * A System WebView too old to have profiles shares the app's store. There the SDK deletes
 * the storage of the pages the payment went through and expires their cookies that were
 * set for `Path=/`. A cookie set for a narrower path, the cookies and storage of a frame
 * from another site, and the shared cache stay.
 */
internal class PaymentWebData private constructor(private val hasOwnProfile: Boolean) {
    /** The pages the payment went through, for the store that is shared. */
    private val visited = LinkedHashSet<String>()

    /** Notes a page of the payment. */
    fun visit(url: String) {
        if (!hasOwnProfile && (url.startsWith("https://") || url.startsWith("http://"))) visited += url
    }

    /** Removes what the payment left. Call it last, before [webView] is destroyed. */
    fun forget(webView: WebView) {
        webView.clearHistory()
        webView.clearFormData()
        if (hasOwnProfile) {
            // The cache is the profile's own, so only the payment's pages go.
            webView.clearCache(true)
            // A profile cannot be deleted in the process that used it ("Cannot delete
            // in-use profile", System WebView 145), so it is emptied here and deleted when
            // the app next starts a payment in a new process.
            val profile = ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            profile.cookieManager.removeAllCookies(null)
            profile.cookieManager.flush()
            profile.webStorage.deleteAllData()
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
         * Deletes the profile an earlier process left on disk, with its cookies, storage
         * and cache. The first sheet of a process does that. Later ones find the profile
         * in use, and already emptied.
         *
         * @throws RuntimeException when the device has no working System WebView.
         */
        fun deleteStale() {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
            try {
                ProfileStore.getInstance().deleteProfile(PROFILE)
            } catch (_: IllegalStateException) {
                // In use by this process.
            }
        }

        /**
         * Gives [webView] its store. It must be called before the web view is asked to
         * do anything else.
         */
        fun attach(webView: WebView): PaymentWebData {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                return PaymentWebData(hasOwnProfile = false)
            }
            deleteStale()
            ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            WebViewCompat.setProfile(webView, PROFILE)
            return PaymentWebData(hasOwnProfile = true)
        }
    }
}
