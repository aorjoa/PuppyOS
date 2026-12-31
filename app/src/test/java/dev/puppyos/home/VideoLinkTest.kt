package dev.puppyos.home

import org.junit.Assert.*
import org.junit.Test

class VideoLinkTest {
    private val id = "Ab_cD-E5678"
    private val canonical = "https://www.youtube.com/watch?v=$id"

    @Test fun normalizesVideoSharesAndDropsTracking() {
        for (link in listOf(
            "$canonical&list=someList&feature=related",
            "https://youtu.be/$id?si=abc_123",
            "https://m.youtube.com/shorts/$id/",
            "https://youtube.com/live/$id",
            "http://www.youtube.com/embed/$id",
            "YOUTUBE.COM/watch?feature=shared&v=$id",
            "Look at this!\n(https://youtu.be/$id).",
            "youtu.be/$id"
        )) assertEquals(link, VideoLink(id, canonical, 0), YouTube.parse(link))
    }

    @Test fun preservesRequestedPlaybackPosition() {
        assertEquals(VideoLink(id, "$canonical&t=75s", 75), YouTube.parse("$canonical&t=1m15s"))
        assertEquals(75, YouTube.parse("https://youtu.be/$id?start=75")?.startSeconds)
        assertEquals(3725, YouTube.parse("$canonical#t=1h2m5s")?.startSeconds)
        assertEquals(0, YouTube.parse("$canonical&t=99999999999999999")?.startSeconds)
        assertEquals(0, YouTube.parse("$canonical&t=-20")?.startSeconds)
    }

    @Test fun onlyAcceptsRecognizedHostsAndExactVideoPaths() {
        for (link in listOf(
            "https://youtube.com.attacker.example/watch?v=$id", "https://example.org/youtu.be/$id",
            "https://user@youtube.com/watch?v=$id", "https://youtube.com:444/watch?v=$id",
            "file://youtube.com/watch?v=$id", "javascript:youtube.com/watch?v=$id",
            "https://youtu.be/$id/more", "https://youtube.com/shorts/extra/$id",
            "https://youtube.com/channel/$id", "https://youtube.com/playlist?list=$id",
            "https://youtube.com/watch?notv=$id", "https://youtu.be/too-short",
            "$canonical%27", "$canonical'/>", "${canonical}a", "", "x".repeat(8200)
        )) assertNull(link.take(90), YouTube.parse(link))
    }
}
