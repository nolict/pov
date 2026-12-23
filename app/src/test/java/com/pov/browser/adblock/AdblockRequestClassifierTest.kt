package com.pov.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Test

class AdblockRequestClassifierTest {
    @Test
    fun classifiesUsingSecFetchDestFirst() {
        assertEquals("script", AdblockRequestClassifier.classify("https://x.test/a", null, "script", "GET"))
        assertEquals("stylesheet", AdblockRequestClassifier.classify("https://x.test/a", null, "style", "GET"))
        assertEquals("image", AdblockRequestClassifier.classify("https://x.test/a", null, "img", "GET"))
        assertEquals("subdocument", AdblockRequestClassifier.classify("https://x.test/a", null, "iframe", "GET"))
        assertEquals("xmlhttprequest", AdblockRequestClassifier.classify("https://x.test/a", null, "empty", "POST"))
    }

    @Test
    fun fallsBackToAcceptHeaderThenExtension() {
        assertEquals(
            "stylesheet",
            AdblockRequestClassifier.classify("https://x.test/a", "text/css,*/*;q=0.1", null, "GET"),
        )
        assertEquals(
            "image",
            AdblockRequestClassifier.classify("https://x.test/a", "image/webp,*/*", null, "GET"),
        )
        assertEquals(
            "script",
            AdblockRequestClassifier.classify("https://x.test/assets/app.js?v=2", null, null, "GET"),
        )
        assertEquals(
            "image",
            AdblockRequestClassifier.classify("https://x.test/pic.PNG#frag", null, null, "GET"),
        )
        assertEquals(
            "script,xmlhttprequest",
            AdblockRequestClassifier.classify("https://x.test/api?x=1", null, null, "GET"),
        )
        assertEquals(
            "ping",
            AdblockRequestClassifier.classify("https://x.test/collect", "*/*", null, "POST", isLinkPing = true),
        )
    }

    @Test
    fun youtubeVideoStreamIsNotAPing() {
        assertEquals(
            "xmlhttprequest",
            AdblockRequestClassifier.classify("https://rr1.googlevideo.com/videoplayback?expire=1", "*/*", null, "POST"),
        )
    }

    @Test
    fun classifiesHeadWithoutFetchDestinationAsXmlHttpRequest() {
        assertEquals(
            "xmlhttprequest",
            AdblockRequestClassifier.classify("https://x.test/probe.html", null, null, "HEAD"),
        )
    }

    @Test
    fun choosesSourceUrlFromRefererThenPage() {
        assertEquals(
            "https://frame.test/",
            AdblockRequestClassifier.chooseSourceUrl(
                "https://site.test/page",
                "https://frame.test/",
                "https://ads.test/x.js",
            ),
        )
        assertEquals(
            "https://ref.test/",
            AdblockRequestClassifier.chooseSourceUrl(null, "https://ref.test/", "https://ads.test/x.js"),
        )
        assertEquals(
            "https://site.test/page",
            AdblockRequestClassifier.chooseSourceUrl("https://site.test/page", null, "https://ads.test/x.js"),
        )
        assertEquals("", AdblockRequestClassifier.chooseSourceUrl("pov://home", null, "https://ads.test/x.js"))
    }
}
