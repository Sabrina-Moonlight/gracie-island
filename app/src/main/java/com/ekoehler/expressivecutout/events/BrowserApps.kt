package com.ekoehler.expressivecutout.events

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/**
 * Asks the system whether an app is a web browser (it opens any web address), so downloads are
 * recognised from whichever browser is installed. Answers are remembered: progress notifications
 * repost many times a second. Not thread-safe: the listener drives it from the main thread.
 */
class BrowserApps(private val packageManager: PackageManager) {

    private val known = HashMap<String, Boolean>()

    fun isBrowser(packageName: String): Boolean = known.getOrPut(packageName) {
        val webPage = Intent(Intent.ACTION_VIEW, Uri.parse("http://www.example.com"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(packageName)
        runCatching { packageManager.queryIntentActivities(webPage, PackageManager.MATCH_ALL).isNotEmpty() }
            .getOrDefault(false)
    }
}
