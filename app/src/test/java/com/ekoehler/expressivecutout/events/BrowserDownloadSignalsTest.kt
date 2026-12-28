package com.ekoehler.expressivecutout.events

import org.junit.Assert.assertEquals
import org.junit.Test

/** Unit tests for [BrowserDownloadSignals]. */
class BrowserDownloadSignalsTest {

    private fun check(
        expected: Boolean,
        title: String?,
        text: String? = null,
        hasBar: Boolean = false,
        ongoing: Boolean = false,
        isMedia: Boolean = false,
    ) = assertEquals(expected, BrowserDownloadSignals.isDownload(hasBar, ongoing, isMedia, title, text))

    @Test
    fun recognisesDownloads() {
        check(true, "video", hasBar = true)
        check(true, "Informe final.PDF", "Descarga completada")
        check(true, "Descargando", "45 %", ongoing = true)
    }

    @Test
    fun ignoresOtherBrowserNotices() {
        check(false, "Oferta", "50% de descuento")
        check(false, "noticias.com", "Nueva entrada")
        check(false, "cancion.mp3", hasBar = true, ongoing = true, isMedia = true)
    }
}
