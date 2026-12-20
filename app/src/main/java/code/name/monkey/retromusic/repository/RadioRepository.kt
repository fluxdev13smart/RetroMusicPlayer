package code.name.monkey.retromusic.repository

import code.name.monkey.retromusic.model.RadioStation
import code.name.monkey.retromusic.util.RadioLogos
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * @param stations the stations to show, always starting with the pinned ones
 * @param directoryReached false when the online station directory could not be reached, so only
 *   the pinned stations are listed
 */
data class RadioListing(val stations: List<RadioStation>, val directoryReached: Boolean)

/** One station as returned by the radio-browser.info directory. */
class RadioDirectoryStation(
    @SerializedName("name") val name: String?,
    @SerializedName("url") val url: String?,
    @SerializedName("url_resolved") val urlResolved: String?,
    @SerializedName("lastcheckok") val lastCheckOk: Int?,
    @SerializedName("hls") val hls: Int?,
    @SerializedName("favicon") val favicon: String?,
    @SerializedName("countrycode") val countryCode: String?,
    @SerializedName("tags") val tags: String?
) {
    val logo: String?
        get() = favicon?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

    val address: String?
        get() = (urlResolved?.takeIf { it.isNotBlank() } ?: url)?.trim()

    /** Plain http(s) audio streams only (the player cannot open HLS playlists or rtmp). */
    fun isPlayable(): Boolean {
        val address = address ?: return false
        return !name.isNullOrBlank() &&
                countryCode.equals("AE", ignoreCase = true) &&
                lastCheckOk != 0 &&
                hls != 1 &&
                !address.contains(".m3u8", ignoreCase = true) &&
                (address.startsWith("http://") || address.startsWith("https://"))
    }
}

/**
 * Loads the UAE radio stations (UAE only, Quran stations first). The list comes from the open radio-browser.info directory, with
 * Radio Shoma and Noor Dubai always pinned to the top (looked up by name in the directory).
 */
class RadioRepository(baseClient: OkHttpClient) {

    private class Pinned(
        val name: String,
        val frequency: String,
        val searchNames: List<String>,
        val fallbackUrl: String?,
        val logoUrl: String? = null
    )

    private val client = baseClient.newBuilder()
        .cache(null)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()

    @Volatile
    private var cached: RadioListing? = null

    @Volatile
    private var cachedAt = 0L

    suspend fun stations(forceRefresh: Boolean = false): RadioListing =
        withContext(Dispatchers.IO) {
            val listing = cached
            val fresh = System.currentTimeMillis() - cachedAt < CACHE_MILLIS
            if (!forceRefresh && listing != null && listing.directoryReached && fresh) {
                return@withContext listing
            }
            load().also {
                cached = it
                cachedAt = System.currentTimeMillis()
            }
        }

    private fun load(): RadioListing {
        val country = fetch(
            listOf("stations", "bycountrycodeexact", "AE"),
            mapOf(
                "hidebroken" to "true",
                "order" to "votes",
                "reverse" to "true",
                "limit" to "400"
            )
        )
        // Quran stations of the UAE that the country list may have missed (tagged or named so).
        val quranExtras = if (country != null) {
            QURAN_QUERIES.flatMap { (param, value) ->
                searchUae(mapOf(param to value)).orEmpty()
            }
        } else emptyList()

        val directory = (country.orEmpty() + quranExtras)
            .filter { it.isPlayable() }
            .distinctBy { it.address }

        val pinned = PINNED.map { pin ->
            val match = directory.firstOrNull { it.matches(pin) }
                // Not in the list: look it up by name, but only when the directory answered at
                // all (otherwise this would just wait for another timeout).
                ?: if (country != null) searchByName(pin) else null
            RadioStation(
                pin.name,
                pin.frequency,
                match?.address ?: pin.fallbackUrl,
                pin.logoUrl ?: match?.logo
            )
        }

        val rest = directory
            .filterNot { station -> PINNED.any { station.matches(it) } }
            .distinctBy { key(it.name.orEmpty()) }
        // Quran stations first, then the other UAE stations.
        val (quran, others) = rest.partition { it.isQuran() }

        val stations = pinned + (quran + others).map {
            RadioStation(
                it.name.orEmpty().trim(),
                frequencyOf(it.name.orEmpty()),
                it.address,
                it.logo
            )
        }
        stations.forEach { RadioLogos.put(it.streamUrl, it.logoUrl) }
        return RadioListing(stations, directoryReached = country != null)
    }

    /** Searches the directory, always limited to stations registered in the UAE. */
    private fun searchUae(query: Map<String, String>): List<RadioDirectoryStation>? =
        fetch(
            listOf("stations", "search"),
            query + mapOf(
                "countrycode" to "AE",
                "hidebroken" to "true",
                "order" to "votes",
                "reverse" to "true",
                "limit" to "100"
            )
        )

    private fun searchByName(pin: Pinned): RadioDirectoryStation? {
        for (searchName in pin.searchNames) {
            val found = searchUae(mapOf("name" to searchName))
                ?: return null // the directory did not answer, so the other names would not either
            found.firstOrNull { it.isPlayable() && it.matches(pin) }?.let { return it }
        }
        return null
    }

    /** Asks the directory, trying its servers in turn. Null if none of them answered. */
    private fun fetch(path: List<String>, query: Map<String, String>): List<RadioDirectoryStation>? {
        for (host in SERVERS) {
            try {
                val url = HttpUrl.Builder().scheme("https").host(host).addPathSegment("json")
                    .apply {
                        path.forEach { addPathSegment(it) }
                        query.forEach { (name, value) -> addQueryParameter(name, value) }
                    }
                    .build()
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body?.string() ?: return@use
                    val type = object : TypeToken<List<RadioDirectoryStation>>() {}.type
                    val parsed: List<RadioDirectoryStation>? = gson.fromJson(body, type)
                    if (parsed != null) return parsed
                }
            } catch (e: Exception) {
                // Try the next server.
            }
        }
        return null
    }

    private fun RadioDirectoryStation.matches(pin: Pinned): Boolean =
        pin.searchNames.any { name.orEmpty().contains(it, ignoreCase = true) }

    private fun RadioDirectoryStation.isQuran(): Boolean {
        val text = "${name.orEmpty()} ${tags.orEmpty()}"
        return QURAN_WORDS.any { text.contains(it, ignoreCase = true) }
    }

    private fun key(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    private fun frequencyOf(name: String): String? =
        FREQUENCY.find(name)?.value?.replace(',', '.')?.let { "$it FM" }

    companion object {
        private const val CACHE_MILLIS = 6 * 60 * 60 * 1000L

        private val SERVERS = listOf(
            "all.api.radio-browser.info",
            "de1.api.radio-browser.info",
            "nl1.api.radio-browser.info",
            "at1.api.radio-browser.info"
        )

        private val QURAN_WORDS = listOf(
            "quran", "qur'an", "koran", "tilawa", "قرآن", "القرآن", "قران", "القران", "تلاوة"
        )

        private val QURAN_QUERIES = listOf("tag" to "quran", "name" to "quran", "name" to "القرآن")

        private val FREQUENCY = Regex("""\b\d{2,3}[.,]\d\b""")

        private val PINNED = listOf(
            Pinned(
                name = "Radio Shoma",
                frequency = "93.4 FM",
                searchNames = listOf("Radio Shoma", "Shoma"),
                fallbackUrl = "https://n09.radiojar.com/rzcfw4cbsxquv",
                // The directory's icon for this station is wrong, so use TuneIn's official one.
                logoUrl = "https://cdn-radiotime-logos.tunein.com/s144016g.png"
            ),
            Pinned(
                name = "Noor Dubai",
                frequency = "93.9 FM",
                searchNames = listOf("Noor Dubai", "Noor FM Dubai", "نور دبي"),
                fallbackUrl = null
            )
        )
    }
}
