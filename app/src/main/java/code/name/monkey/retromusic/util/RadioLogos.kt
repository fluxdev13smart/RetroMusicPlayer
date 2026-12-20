package code.name.monkey.retromusic.util

import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers which logo belongs to which radio stream, so the player can show the station logo
 * where a song shows its album cover. Filled in whenever the station list is loaded.
 */
object RadioLogos {

    private val logos = ConcurrentHashMap<String, String>()

    fun put(streamUrl: String?, logoUrl: String?) {
        if (!streamUrl.isNullOrBlank() && !logoUrl.isNullOrBlank()) {
            logos[streamUrl] = logoUrl
        }
    }

    fun get(streamUrl: String): String? = logos[streamUrl]
}
