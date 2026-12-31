package dev.pettyos.home

import java.net.URI

internal const val MAX_SHARE_LENGTH = 8192

/** Providers only return canonical URLs. Shared text never becomes executable player content. */
internal interface VideoProvider {
    fun parse(text: String): VideoLink?
}

internal data class VideoLink(val id: String, val url: String, val startSeconds: Int)

internal object YouTube : VideoProvider {
    private val hosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")
    private val videoId = Regex("[a-zA-Z0-9_-]{11}")
    private val timestamp = Regex("(?:(\\d{1,3})h)?(?:(\\d{1,3})m)?(?:(\\d{1,7})s?)?")
    private val urlInText = Regex("""(?:^|[\s(<])((?:https?://|(?:www\.|m\.|music\.)?youtube\.com/|youtu\.be/)[^\s<>]+)""", RegexOption.IGNORE_CASE)

    override fun parse(text: String): VideoLink? {
        if (text.length > MAX_SHARE_LENGTH) return null
        val raw = urlInText.find(text)?.groupValues?.get(1)?.trimEnd('.', ',', ')', ']', '!') ?: return null
        val uri = try {
            URI(if (raw.startsWith("http", true)) raw else "https://$raw")
        } catch (_: java.net.URISyntaxException) {
            return null
        }
        if (uri.rawUserInfo != null || uri.port != -1 || uri.rawAuthority != uri.host) return null
        val path = uri.rawPath.removeSuffix("/")
        val query = uri.rawQuery.orEmpty().split('&')
        fun param(name: String) = query.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')
        val id = when (uri.host?.lowercase()) {
            "youtu.be" -> path.removePrefix("/")
            in hosts -> when {
                path == "/watch" -> param("v")
                path.startsWith("/shorts/") || path.startsWith("/embed/") || path.startsWith("/live/") ->
                    path.drop(1).substringAfter('/')
                else -> null
            }
            else -> null
        } ?: return null
        if (!videoId.matches(id)) return null
        val time = param("t") ?: param("start") ?: uri.rawFragment?.removePrefix("t=")
        val seconds = time?.let { timestamp.matchEntire(it) }?.destructured?.let { (h, m, s) ->
            (h.toIntOrNull() ?: 0)*3600 + (m.toIntOrNull() ?: 0)*60 + (s.toIntOrNull() ?: 0)
        } ?: 0
        val url = "https://www.youtube.com/watch?v=$id" + if (seconds > 0) "&t=${seconds}s" else ""
        return VideoLink(id, url, seconds)
    }
}

/** Only YouTube's HTTPS pages can replace the document in the launcher. */
internal object YouTubeSite {
    const val appPackage = "com.google.android.youtube"
    const val home = "https://m.youtube.com/"
    private val domains = setOf("youtube.com", "www.youtube.com", "m.youtube.com")

    fun accepts(url: String): Boolean {
        val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return false }
        return uri.scheme.equals("https", true) && uri.rawAuthority == uri.host &&
            uri.host?.lowercase() in domains
    }
}
