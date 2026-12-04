package com.hesabe.sdk.ui

/** What the sheet does with a link in the payment page, by the link's scheme. */
internal enum class LinkRoute {
    /** A page, or a frame's own document: the web view loads it. */
    Load,

    /**
     * One of the device's files, or another app's content. A payment page has no business
     * with either: the link is not loaded, and it is not handed to another app.
     */
    Refuse,

    /** Anything else is for another app: a banking app's own scheme, `intent:`, `tel:`. */
    Outside;

    companion object {
        fun of(scheme: String?): LinkRoute = when (scheme?.lowercase()) {
            "http", "https" -> Load
            // Frames keep their about:, blob: and data: documents.
            null, "about", "blob", "data", "javascript" -> Load
            "file", "content" -> Refuse
            else -> Outside
        }
    }
}
