package code.name.monkey.retromusic.fragments.radio

import android.content.Context
import androidx.fragment.app.Fragment
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.materialDialog
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.model.RadioStation
import code.name.monkey.retromusic.repository.RadioFailover
import code.name.monkey.retromusic.repository.RadioRepository

/** Playing radio stations and switching between the sources of a station. */
object RadioSources {

    /**
     * Plays [station] through the normal player. All stations that can be played go in the
     * queue, so the next and previous buttons switch between stations.
     */
    fun play(fragment: Fragment, stations: List<RadioStation>, station: RadioStation) =
        play(fragment.requireContext(), stations, station)

    fun play(context: Context, stations: List<RadioStation>, station: RadioStation) {
        RadioFailover.reset()
        val label = context.getString(R.string.radio)
        val playable = stations.filter { it.streamUrl != null }
        val queue = playable.map { it.toSong(label) }
        val start = playable.indexOfFirst { it.name == station.name }.coerceAtLeast(0)
        MusicPlayerRemote.openQueue(queue, start, true)
    }

    /**
     * Lets the person pick one of the station's sources. If the station is playing right now,
     * it carries on from the new source straight away.
     */
    fun showDialog(
        fragment: Fragment,
        repository: RadioRepository,
        station: RadioStation,
        onChanged: () -> Unit = {}
    ) {
        if (!station.hasSources) return
        val labels = station.sources.map { it.label }.toTypedArray()
        fragment.materialDialog(R.string.radio_source)
            .setSingleChoiceItems(labels, station.selectedSourceIndex) { dialog, which ->
                dialog.dismiss()
                if (which == station.selectedSourceIndex) return@setSingleChoiceItems
                val updated = repository.selectSource(station, which) ?: return@setSingleChoiceItems
                if (MusicPlayerRemote.currentSong.id == station.id) {
                    play(fragment, repository.cachedStations(), updated)
                }
                onChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
