package com.multithreadedllc.prayercards.prayerkit.sharing

import com.multithreadedllc.prayercards.prayerkit.sharing.InboundShareRoute.LinkKind
import org.junit.Assert.assertEquals
import org.junit.Test

class InboundShareRouteTests {
    private val request = InboundShareRoute.Link(LinkKind.Request)
    private val card = InboundShareRoute.Link(LinkKind.Card)

    private fun route(link: String, fileName: String? = null) = InboundShareRoute(link, fileName)

    @Test
    fun requestPath() {
        assertEquals(request, route("https://practicingprayerapp.com/share/r?v=2&d=x"))
    }

    @Test
    fun cardPathTrailingSlash() {
        assertEquals(card, route("https://practicingprayerapp.com/share/c/?v=2&d=x"))
    }

    @Test
    fun uppercaseHost() {
        assertEquals(request, route("https://PracticingPrayerApp.COM/share/r"))
        assertEquals(card, route("HTTPS://practicingprayerapp.com/share/c"))
    }

    @Test
    fun prayercardUppercaseExtension() {
        assertEquals(InboundShareRoute.File, route("file:///tmp/Friends.PRAYERCARD"))
    }

    @Test
    fun foreignHost() {
        assertEquals(InboundShareRoute.Ignored, route("https://example.com/share/r?title=x"))
    }

    @Test
    fun unknownPath() {
        assertEquals(InboundShareRoute.Ignored, route("https://practicingprayerapp.com/about"))
    }

    @Test
    fun appScheme() {
        assertEquals(InboundShareRoute.Ignored, route("practicingprayer://share/r"))
        assertEquals(InboundShareRoute.Ignored, route("http://practicingprayerapp.com/share/r"))
        assertEquals(InboundShareRoute.Ignored, route("practicingprayerapp.com/share/r"))
    }

    @Test
    fun contentLinkRoutesByItsFileName() {
        val opaque = "content://com.example.provider/document/42"
        assertEquals(InboundShareRoute.File, route(opaque, "Friends.PrayerCard"))
        assertEquals(InboundShareRoute.Ignored, route(opaque))
        assertEquals(InboundShareRoute.Ignored, route("content://x/friends.prayercard", "notes.txt"))
    }

    @Test
    fun withoutAFileNameTheLastPathSegmentCounts() {
        assertEquals(InboundShareRoute.File, route("content://x/doc/primary%3ADownload%2Ffriends.prayercard?a=1"))
        assertEquals(InboundShareRoute.File, route("file:///tmp/My%20Friends.prayercard", ""))
        assertEquals(InboundShareRoute.Ignored, route("file:///tmp/friends.prayercard.zip"))
        assertEquals(InboundShareRoute.Ignored, route("file:///tmp/friends.prayercard/other"))
    }

    @Test
    fun hostileLinksReturnARoute() {
        assertEquals(request, route("https://practicingprayerapp.com/share/r?title=a b\"%"))
        assertEquals(InboundShareRoute.Ignored, route("https://practicingprayerapp.com/share/%zz"))
        assertEquals(InboundShareRoute.Ignored, route(""))
    }
}
