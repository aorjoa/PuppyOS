package dev.pettyos.home

import org.junit.Assert.*
import org.junit.Test

class YouTubeSiteTest {
    @Test fun acceptsHomeSearchAndChannelNavigation() {
        for (url in listOf(
            YouTubeSite.home, "https://m.youtube.com/results?search_query=happy+puppies",
            "https://www.youtube.com/@YouTube", "https://YOUTUBE.COM/shorts/Ab_cD-E5678"
        )) assertTrue(url, YouTubeSite.accepts(url))
    }

    @Test fun rejectsOtherOriginsAndAmbiguousAuthorities() {
        for (url in listOf(
            "https://youtube.com.attacker.example", "https://m.youtube.com@attacker.example/",
            "https://user@www.youtube.com", "https://m.youtube.com:443/", "https://m.youtube.com./",
            "https://accounts.google.com/", "https://example.com/?to=https://youtube.com/",
            "http://www.youtube.com/", "file://youtube.com/", "intent://youtube.com",
            "javascript:alert(1)", "data:text/html,a", "//m.youtube.com/", "https:///youtube.com",
            "https://youtube.com\\@example.org", "", "not a url"
        )) assertFalse(url, YouTubeSite.accepts(url))
    }

    @Test fun onlyVideoPagesOfferTheEmbeddedPlayer() {
        val site = YouTubeSite.home
        val id = "Ab_cD-E5678"
        assertNull(YouTube.parse(site))
        assertNull(YouTube.parse("${site}results?search_query=https://youtu.be/$id"))
        assertNull(YouTube.parse("${site}playlist?list=$id"))
        assertEquals(id, YouTube.parse("${site}watch?v=$id&list=abc")?.id)
        assertEquals(id, YouTube.parse("${site}shorts/$id?feature=share")?.id)
    }
}
