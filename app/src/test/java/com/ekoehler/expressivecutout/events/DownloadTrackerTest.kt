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

    @Test
    fun noRingLeftAfterLoadingJumpsToDone() {
        val tracker = DownloadTracker()
        fun at(percent: Int?) = DownloadTracker.Summary(1, "browser", "a.zip", percent)
        assertEquals(true, tracker.jumpedToDone(at(null), at(100)))
        assertEquals(true, tracker.jumpedToDone(at(0), at(100)))
        assertEquals(false, tracker.jumpedToDone(at(60), at(100)))
        assertEquals(false, tracker.jumpedToDone(at(null), at(40)))
        assertEquals(false, tracker.jumpedToDone(null, at(100)))
    }
}
