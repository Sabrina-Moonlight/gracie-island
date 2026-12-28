package com.ekoehler.expressivecutout.events

/** Tells whether a web browser's notification is about a download, going by what it shows. */
object BrowserDownloadSignals {

    private val FILE_NAME = Regex(
        "\\.(apk|apks|apkm|xapk|zip|rar|7z|gz|tar|iso|exe|msi|dmg|torrent|bin|pdf|docx?|xlsx?|pptx?|txt|csv|" +
            "json|epub|jpe?g|png|gif|webp|heic|mp3|m4a|flac|wav|ogg|mp4|mkv|webm|mov|avi)$",
        RegexOption.IGNORE_CASE,
    )
    private val PERCENT = Regex("\\d{1,3}\\s?%")

    /**
     * True with a progress bar, with a file name as [title], or while [ongoing] with a percentage in
     * [text]. A playing video or song ([isMedia]) never counts, and a web page's own notice has none
     * of these.
     */
    fun isDownload(hasBar: Boolean, ongoing: Boolean, isMedia: Boolean, title: String?, text: String?): Boolean =
        !isMedia && (
            hasBar ||
                FILE_NAME.containsMatchIn(title?.trim().orEmpty()) ||
                (ongoing && PERCENT.containsMatchIn(text.orEmpty()))
            )
}
