package code.name.monkey.retromusic.fragments.settings

import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import code.name.monkey.retromusic.ALBUM_COVER_STYLE
import code.name.monkey.retromusic.ALBUM_COVER_TRANSFORM
import code.name.monkey.retromusic.NOW_PLAYING_SCREEN_ID
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.RADIO_CUSTOM_NOOR
import code.name.monkey.retromusic.repository.RadioRepository
import code.name.monkey.retromusic.util.PreferenceUtil
import org.koin.android.ext.android.inject

/**
 * Settings for the Radio section: the same player look and audio options as for music, kept
 * separately (see RadioProfile), plus the options that only radio has.
 */
class RadioSettingsFragment : AbsSettingsFragment(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    override val isRadioProfile: Boolean = true

    private val radioRepository: RadioRepository by inject()

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.pref_radio)
    }

    override fun invalidateSettings() {
        updateNowPlayingScreenSummary()
        updateAlbumCoverStyleSummary()
        findPreference<Preference>(ALBUM_COVER_TRANSFORM)?.setOnPreferenceChangeListener { prefs, value ->
            setSummary(prefs, value)
            true
        }
        setSummary(findPreference(ALBUM_COVER_TRANSFORM))
        setSummary(findPreference(code.name.monkey.retromusic.RADIO_SCAN_SECONDS))
        findPreference<EditTextPreference>(RADIO_CUSTOM_NOOR)?.apply {
            setOnPreferenceChangeListener { _, value ->
                // Reload the station list so Noor Dubai picks the new address up.
                radioRepository.invalidate()
                true
            }
        }
        findPreference<Preference>(code.name.monkey.retromusic.RADIO_SCAN_SECONDS)
            ?.setOnPreferenceChangeListener { prefs, value ->
                setSummary(prefs, value)
                true
            }
    }

    private fun updateAlbumCoverStyleSummary() {
        findPreference<Preference>(ALBUM_COVER_STYLE)?.setSummary(PreferenceUtil.albumCoverStyle.titleRes)
    }

    private fun updateNowPlayingScreenSummary() {
        findPreference<Preference>(NOW_PLAYING_SCREEN_ID)?.setSummary(PreferenceUtil.nowPlayingScreen.titleRes)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        PreferenceUtil.registerOnSharedPreferenceChangedListener(this)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        PreferenceUtil.unregisterOnSharedPreferenceChangedListener(this)
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        when (key) {
            NOW_PLAYING_SCREEN_ID -> updateNowPlayingScreenSummary()
            ALBUM_COVER_STYLE -> updateAlbumCoverStyleSummary()
        }
    }
}
