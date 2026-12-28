package com.ekoehler.expressivecutout.events

import android.app.Notification
import android.service.notification.StatusBarNotification

/**
 * Recognises the notifications that stand for a file download — a browser's download, the system
 * download manager's — and tells whether the download is still running or has finished. The island
 * shows those as the Downloads system event instead of mirroring the notification itself.
 *
 * A notification counts as a download when it comes from the system download providers or is posted
 * on a channel with "download" in its id (browsers and file apps name theirs `downloads` and
 * `completed_downloads`), or comes from a web browser and looks like one (see
 * [BrowserDownloadSignals]), whatever its channel is called. Nothing here reads anything beyond the
 * notification's own title, text and flags.
 */
object DownloadNotificationParser {

    enum class State { IN_PROGRESS, COMPLETE }

    /** A recognised download: its [fileName] when the notification names one, and its [state]. */
    data class Download(val fileName: String?, val state: State)

    private val DOWNLOAD_PACKAGES = setOf(
        "com.android.providers.downloads",
        "com.android.providers.downloads.ui",
        "com.google.android.providers.downloads.ui",
    )

    private val BROWSER_PACKAGES = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.focus",
        "com.microsoft.emmx", "com.brave.browser", "com.vivaldi.browser", "com.kiwibrowser.browser",
        "com.opera.browser", "com.opera.gx", "com.opera.mini.native",
        "com.sec.android.app.sbrowser", "com.sec.android.app.sbrowser.beta",
        "com.duckduckgo.mobile.android", "com.mi.globalbrowser", "com.UCMobile.intl", "com.yandex.browser",
    )

    /**
     * Returns the download [sbn] stands for, or null when it is not a download notification.
     * [alreadyRunning] is true for a notification already followed as a download, so the update that
     * drops its bar still counts and ends it. [isBrowser] says the system knows the poster as a web
     * browser; the best known ones count even without it.
     */
    fun parse(sbn: StatusBarNotification, alreadyRunning: Boolean = false, isBrowser: Boolean = false): Download? {
        val notification = sbn.notification ?: return null
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null

        val channel = notification.channelId?.lowercase().orEmpty()
        val extras = notification.extras
        val max = extras?.getInt(Notification.EXTRA_PROGRESS_MAX, 0) ?: 0
        val current = extras?.getInt(Notification.EXTRA_PROGRESS, 0) ?: 0
        val indeterminate = extras?.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false) ?: false
        val ongoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0

        val isDownload = alreadyRunning ||
            sbn.packageName in DOWNLOAD_PACKAGES ||
            "download" in channel || "descarga" in channel ||
            (
                (isBrowser || sbn.packageName in BROWSER_PACKAGES) &&
                    BrowserDownloadSignals.isDownload(
                        hasBar = indeterminate || max > 0,
                        ongoing = ongoing,
                        isMedia = extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true,
                        title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                        text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                    )
                )
        if (!isDownload) return null

        // Still running: marked ongoing, or carrying a bar that has not reached its end. A finished
        // download is neither, whatever channel it is posted on.
        val running = ongoing || indeterminate || (max > 0 && current < max)
        val fileName = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }
        return Download(fileName, if (running) State.IN_PROGRESS else State.COMPLETE)
    }
}
