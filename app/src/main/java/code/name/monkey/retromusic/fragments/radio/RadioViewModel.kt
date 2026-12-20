package code.name.monkey.retromusic.fragments.radio

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import code.name.monkey.retromusic.repository.RadioListing
import code.name.monkey.retromusic.repository.RadioRepository
import kotlinx.coroutines.launch

class RadioViewModel(private val repository: RadioRepository) : ViewModel() {

    private val _listing = MutableLiveData<RadioListing>()
    val listing: LiveData<RadioListing> = _listing

    private var loading = false
    private var warnedAboutDirectory = false

    init {
        load()
    }

    fun load(forceRefresh: Boolean = false) {
        if (loading) return
        loading = true
        viewModelScope.launch {
            try {
                _listing.value = repository.stations(forceRefresh)
            } finally {
                loading = false
            }
        }
    }

    /** True only the first time it is asked, so the "could not load" message is not repeated. */
    fun shouldWarnAboutDirectory(): Boolean {
        if (warnedAboutDirectory) return false
        warnedAboutDirectory = true
        return true
    }
}
