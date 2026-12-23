package code.name.monkey.retromusic.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.getSystemService
import code.name.monkey.retromusic.model.RadioStation

/** Finding radio stations by name or frequency, and telling whether the internet is there. */
object RadioSearch {

    /** Letters and digits only, lower case: "Radio  Shoma!" and "radioshoma" match. */
    private fun normalize(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

    /** Stations whose name or frequency contains [query]; the favourites come first. */
    fun match(stations: List<RadioStation>, query: String): List<RadioStation> {
        val wanted = normalize(query)
        if (wanted.isEmpty()) return emptyList()
        val found = stations.filter { station ->
            normalize(station.name).contains(wanted) ||
                    station.frequency?.let { normalize(it).contains(wanted) } == true
        }
        return RadioFavorites.sorted(found)
    }

    /** True when the device has an internet connection (or when that cannot be told). */
    fun isOnline(context: Context): Boolean {
        val manager = context.applicationContext.getSystemService<ConnectivityManager>()
            ?: return true
        return try {
            manager.getNetworkCapabilities(manager.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        } catch (e: SecurityException) {
            true
        }
    }
}
