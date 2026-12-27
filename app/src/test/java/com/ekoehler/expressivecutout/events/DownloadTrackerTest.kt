package com.ekoehler.expressivecutout.events

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Unit tests for [DownloadTracker]. */
class DownloadTrackerTest {

    @Test
    fun sumsUpSeveralDownloads() {
        val tracker = DownloadTracker()
        tracker.put("a", DownloadTracker.Active("browser", "a.zip", 20))
        assertEquals("a.zip", tracker.summary()?.fileName)
        tracker.put("b", DownloadTracker.Active("browser", "b.zip", 60))
        tracker.put("c", DownloadTracker.Active("browser", "c.zip", null))
        assertEquals(DownloadTracker.Summary(3, "browser", null, 40), tracker.summary())
    }

    @Test
    fun emptiesOut() {
        val tracker = DownloadTracker()
        tracker.put("a", DownloadTracker.Active("browser", null, null))
        tracker.remove("a")
        assertNull(tracker.summary())
    }
}
