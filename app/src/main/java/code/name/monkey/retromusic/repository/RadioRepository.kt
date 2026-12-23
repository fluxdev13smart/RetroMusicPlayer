package code.name.monkey.retromusic.repository

import code.name.monkey.retromusic.model.RadioSource
import code.name.monkey.retromusic.model.RadioStation
import code.name.monkey.retromusic.util.PreferenceUtil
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
    fun isPlayable(requireUae: Boolean = true): Boolean {
        val address = address ?: return false
        return !name.isNullOrBlank() &&
                (!requireUae || countryCode.equals("AE", ignoreCase = true)) &&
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
        val logoUrl: String? = null,
        /** Also gather the same station's other addresses, so the listener can switch. */
        val multiSource: Boolean = false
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
            val missingPinned = listing?.stations?.any { it.streamUrl == null } == true
            val fresh = System.currentTimeMillis() - cachedAt <
                    (if (missingPinned) RETRY_MILLIS else CACHE_MILLIS)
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
            val found = directory.filter { it.matches(pin) }.toMutableList()
            if (country != null) {
                if (pin.multiSource) {
                    found += searchAllSources(pin)
                } else if (found.isEmpty()) {
                    searchByName(pin)?.let { found += it }
                }
            }
            val custom = if (pin.multiSource) customAddress() else null
            val addresses = (found.mapNotNull { it.address } + listOfNotNull(pin.fallbackUrl))
                .filter { it != custom }
                .distinct()
                .take(MAX_SOURCES)
            val sources = listOfNotNull(custom?.let { RadioSource("Custom address", it) }) +
                    addresses.mapIndexed { index, url ->
                        RadioSource(sourceLabel(index, url), url)
                    }
            val chosen = sources.getOrNull(PreferenceUtil.radioSourceIndex(pin.name)) ?: sources.firstOrNull()
            RadioStation(
                pin.name,
                pin.frequency,
                chosen?.url,
                pin.logoUrl ?: found.firstNotNullOfOrNull { it.logo },
                if (pin.multiSource) sources else emptyList()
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

    /**
     * Other addresses of the same station. These are not limited to UAE-registered entries,
     * because the same Dubai station is often listed under another country by whoever added it.
     */
    private fun searchAllSources(pin: Pinned): List<RadioDirectoryStation> {
        val result = mutableListOf<RadioDirectoryStation>()
        for (searchName in pin.searchNames) {
            val found = fetch(
                listOf("stations", "byname", searchName),
                mapOf("hidebroken" to "true", "order" to "votes", "reverse" to "true", "limit" to "30")
            ) ?: return result
            result += found.filter {
                it.isPlayable(requireUae = false) &&
                        it.matches(pin) &&
                        !it.name.orEmpty().contains(" tv", ignoreCase = true)
            }
        }
        return result
    }

    private fun sourceLabel(index: Int, url: String): String {
        val host = try {
            java.net.URI(url).host?.removePrefix("www.")
        } catch (e: Exception) {
            null
        }
        return if (host.isNullOrBlank()) "Source ${index + 1}" else "Source ${index + 1} · $host"
    }

    /** The stream address typed in Radio settings for Noor Dubai, if it looks like a web address. */
    private fun customAddress(): String? =
        PreferenceUtil.radioCustomNoor.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }

    /** Forget the loaded list so the next request reads the directory again. */
    fun invalidate() {
        cachedAt = 0L
    }

    /** The stations from the last load, if any (used by the player to find a station's sources). */
    fun cachedStations(): List<RadioStation> = cached?.stations.orEmpty()

    /** Remembers the chosen source of [station] and returns the station set to it. */
    fun selectSource(station: RadioStation, index: Int): RadioStation? {
        val source = station.sources.getOrNull(index) ?: return null
        PreferenceUtil.setRadioSourceIndex(station.name, index)
        val updated = station.copy(streamUrl = source.url)
        RadioLogos.put(source.url, station.logoUrl)
        cached = cached?.let { listing ->
            listing.copy(stations = listing.stations.map { if (it.name == station.name) updated else it })
        }
        return updated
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
        private const val MAX_SOURCES = 6
        private const val CACHE_MILLIS = 6 * 60 * 60 * 1000L
        /** A station that has no working address is looked up again after this long. */
        private const val RETRY_MILLIS = 10 * 60 * 1000L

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
                fallbackUrl = null,
                multiSource = true
            )
        )
    }
}
