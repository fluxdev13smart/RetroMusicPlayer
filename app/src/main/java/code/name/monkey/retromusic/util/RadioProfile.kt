package code.name.monkey.retromusic.util

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import code.name.monkey.retromusic.App

/**
 * Radio has its own copy of the player display and audio settings, so changing them for radio
 * never changes them for music (and the other way round).
 *
 * The rest of the app keeps reading the normal preference keys. This class swaps what those keys
 * hold: the values for music and for radio are each kept as a snapshot, and when the kind of
 * thing playing changes (or a settings screen is opened) the snapshot for the new kind is
 * written into the normal keys. A kind with no snapshot yet starts from the app defaults, which
 * are the same ones music starts from.
 */
object RadioProfile {

    private const val MUSIC = "music"
    private const val RADIO = "radio"
    private const val ACTIVE_KEY = "profile_active"

    /** The settings that exist separately for music and radio. */
    private val KEYS = listOf(
        "now_playing_screen_id",
        "extra_song_info",
        "snowfall",
        "circle_play_button",
        "swipe_anywhere_now_playing",
        "album_cover_style_id",
        "album_cover_transform",
        "carousel_effect",
        "swipe_to_dismiss",
        "toggle_add_controls",
        "toggle_volume",
        "expand_now_playing_panel",
        "new_blur_amount",
        "pause_on_zero_volume",
        "manage_audio_focus"
    )

    private val prefs: SharedPreferences
        get() = PreferenceManager.getDefaultSharedPreferences(App.getContext())

    private var playingRadio = false
    private var forcedBy: Any? = null

    /** Called by the player whenever the song changes. */
    @Synchronized
    fun onPlayingKind(radio: Boolean) {
        playingRadio = radio
        if (forcedBy == null) switchTo(if (radio) RADIO else MUSIC)
    }

    /**
     * A settings screen shows one kind of settings. While [owner] is on screen the normal keys
     * hold that kind's values.
     */
    @Synchronized
    fun force(owner: Any, radio: Boolean) {
        forcedBy = owner
        switchTo(if (radio) RADIO else MUSIC)
    }

    @Synchronized
    fun release(owner: Any) {
        if (forcedBy !== owner) return
        forcedBy = null
        switchTo(if (playingRadio) RADIO else MUSIC)
    }

    private fun switchTo(target: String) {
        val prefs = prefs
        val active = prefs.getString(ACTIVE_KEY, MUSIC) ?: MUSIC
        if (active == target) return
        val all = prefs.all
        prefs.edit {
            // Keep the values of the kind that was active.
            for (key in KEYS) {
                put(this, "profile_${active}_$key", all[key])
            }
            // Bring in the values of the kind that is now wanted.
            for (key in KEYS) {
                val saved = all["profile_${target}_$key"]
                if (saved == null) remove(key) else put(this, key, saved)
            }
            putString(ACTIVE_KEY, target)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun put(editor: SharedPreferences.Editor, key: String, value: Any?) {
        when (value) {
            null -> editor.remove(key)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is String -> editor.putString(key, value)
            is Set<*> -> editor.putStringSet(key, value as Set<String>)
        }
    }
}
