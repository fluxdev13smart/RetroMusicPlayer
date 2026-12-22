package code.name.monkey.retromusic.repository

import android.content.Context
import android.os.Handler
import android.os.Looper
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.model.RadioStation
import code.name.monkey.retromusic.model.Song
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * When a radio source does not play, moves on to the station's next source on its own, so a
 * station with several sources keeps working even if one of them is down or blocked.
 */
object RadioFailover : KoinComponent {

    private val repository: RadioRepository by inject()
    private val handler = Handler(Looper.getMainLooper())

    /** Addresses that already failed since the person last started the station. */
    private val failed = mutableSetOf<String>()

    /** Forget earlier failures; called when a station starts playing or the person picks one. */
    fun reset() {
        failed.clear()
    }

    /**
     * Returns true if another source is being tried, false if there is nothing left to try
     * (the caller then shows its usual "could not play" message).
     */
    fun onStreamFailed(context: Context, song: Song): Boolean {
        val stations = repository.cachedStations()
        val station = stations.firstOrNull { it.id == song.id } ?: return false
        if (!station.hasSources) return false
        failed.add(song.data)

        val size = station.sources.size
        val nextIndex = (1 until size)
            .map { (station.selectedSourceIndex + it) % size }
            .firstOrNull { station.sources[it].url !in failed }
        if (nextIndex == null) {
            failed.clear()
            context.showToast(R.string.radio_sources_exhausted)
            return true // the message is already shown
        }
        val updated = repository.selectSource(station, nextIndex) ?: return false
        context.showToast(R.string.radio_source_failed)
        handler.postDelayed({ playAgain(context, updated) }, RETRY_DELAY_MS)
        return true
    }

    private fun playAgain(context: Context, station: RadioStation) {
        val label = context.getString(R.string.radio)
        val playable = repository.cachedStations().filter { it.streamUrl != null }
        val start = playable.indexOfFirst { it.name == station.name }.coerceAtLeast(0)
        MusicPlayerRemote.openQueue(playable.map { it.toSong(label) }, start, true)
    }

    private const val RETRY_DELAY_MS = 400L
}
