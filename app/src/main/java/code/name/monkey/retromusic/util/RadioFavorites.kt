package code.name.monkey.retromusic.util

import code.name.monkey.retromusic.model.RadioStation

/** The radio stations the person marked with a heart. They are listed first. */
object RadioFavorites {

    private fun key(name: String) = name.lowercase()

    fun isFavorite(station: RadioStation): Boolean =
        key(station.name) in PreferenceUtil.radioFavorites

    /** Flips the heart of [station]; returns true if it is a favourite now. */
    fun toggle(station: RadioStation): Boolean {
        val favorites = PreferenceUtil.radioFavorites.toMutableSet()
        val nowFavorite = favorites.add(key(station.name))
        if (!nowFavorite) favorites.remove(key(station.name))
        PreferenceUtil.radioFavorites = favorites
        return nowFavorite
    }

    /** Favourites first; everything else keeps the order it had (stable sort). */
    fun sorted(stations: List<RadioStation>): List<RadioStation> {
        val favorites = PreferenceUtil.radioFavorites
        return stations.sortedBy { key(it.name) !in favorites }
    }
}
