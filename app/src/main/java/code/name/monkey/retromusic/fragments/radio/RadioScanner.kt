package code.name.monkey.retromusic.fragments.radio

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.model.RadioStation
import code.name.monkey.retromusic.repository.RadioFailover
import code.name.monkey.retromusic.util.PreferenceUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Radio Scan: plays each station for a few seconds, fading out and into the next one, until the
 * person taps Scan again (they stay on the station that is playing) or plays/pauses something
 * themselves.
 */
object RadioScanner {

    private const val FADE_MILLIS = 700L
    private const val START_TIMEOUT_MILLIS = 8000L
    private const val STEP_MILLIS = 50L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var level = 1f

    private val _scanning = MutableLiveData(false)
    val scanning: LiveData<Boolean> = _scanning

    @Volatile
    var isActive = false
        private set

    fun toggle(context: Context, stations: List<RadioStation>) {
        if (isActive) stop(context) else start(context, stations)
    }

    private fun start(context: Context, stations: List<RadioStation>) {
        val app = context.applicationContext
        val playable = stations.filter { it.streamUrl != null }
        if (playable.size < 2) {
            app.showToast(R.string.radio_unavailable)
            return
        }
        isActive = true
        _scanning.value = true
        level = if (MusicPlayerRemote.isPlaying) 1f else 0f
        app.showToast(R.string.radio_scan_started)
        job = scope.launch { scan(app, playable) }
    }

    /** Stops scanning and stays on the station that is playing. */
    fun stop(context: Context? = null) {
        if (!isActive) return
        job?.cancel()
        finish()
        context?.applicationContext?.showToast(R.string.radio_scan_stopped)
    }

    private fun finish() {
        isActive = false
        _scanning.value = false
        // Never leave the player quiet: bring the volume back up smoothly.
        scope.launch { ramp(level, 1f, 300L, force = true) }
    }

    private suspend fun scan(context: Context, playable: List<RadioStation>) {
        val label = context.getString(R.string.radio)
        val queue = playable.map { it.toSong(label) }
        val currentIndex = queue.indexOfFirst { it.id == MusicPlayerRemote.currentSong.id }
        var index = currentIndex + 1 // the station after the one playing (or the first)
        var failures = 0
        while (isActive) {
            val position = index % queue.size
            val song = queue[position]
            index++

            if (MusicPlayerRemote.isPlaying) ramp(level, 0f, FADE_MILLIS)
            setVolume(0f)

            RadioFailover.reset()
            MusicPlayerRemote.openQueue(queue, position, true)
            val started = waitUntil(START_TIMEOUT_MILLIS) {
                setVolume(0f) // keep it silent until the fade-in
                MusicPlayerRemote.isPlaying && MusicPlayerRemote.currentSong.id == song.id
            }
            if (!isActive) return
            if (!started) {
                // A station that will not play is skipped at once; if none play, stop.
                if (++failures >= queue.size) {
                    context.showToast(R.string.radio_sources_exhausted)
                    stopFromInside()
                    return
                }
                continue
            }
            failures = 0
            ramp(0f, 1f, FADE_MILLIS)
            if (!hold(PreferenceUtil.radioScanSeconds * 1000L, song.id)) {
                // The person did something themselves (changed song, paused): scanning is over.
                stopFromInside()
                return
            }
        }
    }

    private fun stopFromInside() {
        if (!isActive) return
        finish()
    }

    /** Waits while the station plays. False if the person changed song or paused meanwhile. */
    private suspend fun hold(millis: Long, songId: Long): Boolean {
        val until = SystemClock.uptimeMillis() + millis
        var notPlaying = 0
        while (SystemClock.uptimeMillis() < until) {
            if (!isActive) return true
            if (MusicPlayerRemote.currentSong.id != songId) return false
            // A short gap is normal while a station switches to another source.
            if (!MusicPlayerRemote.isPlaying) {
                if (++notPlaying > 20) return false
            } else notPlaying = 0
            delay(STEP_MILLIS * 5)
        }
        return true
    }

    private suspend fun waitUntil(timeout: Long, check: () -> Boolean): Boolean {
        val until = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < until) {
            if (!isActive) return false
            if (check()) return true
            delay(STEP_MILLIS)
        }
        return false
    }

    private fun setVolume(volume: Float) {
        level = volume
        MusicPlayerRemote.musicService?.setPlaybackVolume(volume)
    }

    /** A smooth volume change (eased at both ends so it does not sound like a ramp). */
    private suspend fun ramp(from: Float, to: Float, millis: Long, force: Boolean = false) {
        if (from == to) return
        val start = SystemClock.uptimeMillis()
        while (isActive || force) {
            val t = ((SystemClock.uptimeMillis() - start).toFloat() / millis).coerceIn(0f, 1f)
            val eased = t * t * (3f - 2f * t)
            setVolume(from + (to - from) * eased)
            if (t >= 1f) break
            delay(16)
        }
    }
}
