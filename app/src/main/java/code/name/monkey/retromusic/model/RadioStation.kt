package code.name.monkey.retromusic.model

/**
 * A live radio station. [streamUrl] is null when no working stream address could be found
 * (the station is still listed, and tapping it says it is unavailable). [logoUrl] is the
 * station's logo, when the directory has one.
 */
data class RadioStation(
    val name: String,
    val frequency: String?,
    val streamUrl: String?,
    val logoUrl: String? = null
) {

    /** Stable id for lists. Always negative so it can never clash with a MediaStore song id. */
    val id: Long
        get() = -1_000_000L - (name.lowercase().hashCode().toLong() and 0x7FFFFFFFL)

    /**
     * Radio is played through the normal player as a "song" whose data is the stream address.
     * [radioLabel] is the translated word "Radio", shown where a song shows its album.
     */
    fun toSong(radioLabel: String): Song = Song(
        id = id,
        title = name,
        trackNumber = 0,
        year = 0,
        duration = 0,
        data = streamUrl.orEmpty(),
        dateModified = 0,
        albumId = -1,
        albumName = radioLabel,
        artistId = -1,
        artistName = frequency ?: radioLabel,
        composer = null,
        albumArtist = null
    )
}
