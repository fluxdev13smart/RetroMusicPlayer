package code.name.monkey.retromusic.fragments.radio

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.provider.Settings
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import code.name.monkey.retromusic.fragments.search.SearchFragment
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import code.name.monkey.appthemehelper.common.ATHToolbarActivity
import code.name.monkey.appthemehelper.util.ToolbarContentTintHelper
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.util.RadioFavorites
import code.name.monkey.retromusic.adapter.RadioAdapter
import code.name.monkey.retromusic.extensions.accentColor
import code.name.monkey.retromusic.extensions.showToast
import code.name.monkey.retromusic.fragments.base.AbsRecyclerViewFragment
import code.name.monkey.retromusic.helper.MusicPlayerRemote
import code.name.monkey.retromusic.model.RadioStation
import code.name.monkey.retromusic.repository.RadioRepository
import org.koin.android.ext.android.inject
import com.google.android.material.button.MaterialButton
import org.koin.androidx.viewmodel.ext.android.viewModel

class RadioFragment : AbsRecyclerViewFragment<RadioAdapter, LinearLayoutManager>() {

    private val radioViewModel: RadioViewModel by viewModel()
    private val radioRepository: RadioRepository by inject()

    private var offlineView: View? = null
    private var pulses: List<Animator> = emptyList()

    /** The stations in the order the directory gave them; favourites are moved up from here. */
    private var baseOrder: List<RadioStation> = emptyList()

    private var networkOnline = true
    private var reachedWhileOffline = false
    private var awaitingRetry = false

    override val titleRes: Int
        get() = R.string.radio

    override val emptyMessage: Int
        get() = R.string.radio_loading

    override val searchArguments: Bundle
        get() = bundleOf(SearchFragment.RADIO_ONLY to true)

    override val isShuffleVisible: Boolean
        get() = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setUpOfflinePage()

        RadioScanner.scanning.observe(viewLifecycleOwner) {
            requireActivity().invalidateOptionsMenu()
        }

        radioViewModel.listing.observe(viewLifecycleOwner) { listing ->
            baseOrder = listing.stations
            adapter?.swapDataSet(RadioFavorites.sorted(baseOrder))
            if (awaitingRetry) {
                awaitingRetry = false
                if (listing.directoryReached) {
                    // The internet works even though Android reported no connection.
                    reachedWhileOffline = true
                    renderOfflinePage()
                } else if (!networkOnline) {
                    shakeOfflineIcon()
                }
            }
            if (!listing.directoryReached && networkOnline && radioViewModel.shouldWarnAboutDirectory()) {
                requireContext().showToast(R.string.radio_directory_unreachable)
            }
        }

        NetworkLiveData(requireContext()).observe(viewLifecycleOwner) { online ->
            val cameBack = online && !networkOnline
            networkOnline = online
            reachedWhileOffline = false
            renderOfflinePage()
            if (cameBack) radioViewModel.load(forceRefresh = true)
        }
    }

    private fun setUpOfflinePage() {
        val page = layoutInflater.inflate(R.layout.layout_radio_offline, container, false)
        container.addView(page)
        offlineView = page

        val accent = accentColor()
        listOf(R.id.offlineRing1, R.id.offlineRing2, R.id.offlineRing3).forEach {
            page.findViewById<View>(it).apply {
                backgroundTintList = ColorStateList.valueOf(accent)
                alpha = 0f
            }
        }
        page.findViewById<View>(R.id.offlineCore).backgroundTintList =
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 46))
        page.findViewById<android.widget.ImageView>(R.id.offlineIcon).imageTintList =
            ColorStateList.valueOf(accent)

        page.findViewById<MaterialButton>(R.id.offlineRetry).apply {
            accentColor()
            setOnClickListener {
                awaitingRetry = true
                radioViewModel.load(forceRefresh = true)
            }
        }
        page.findViewById<MaterialButton>(R.id.offlineSettings).apply {
            setTextColor(accent)
            setOnClickListener {
                try {
                    startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                } catch (e: ActivityNotFoundException) {
                    requireContext().showToast(R.string.radio_settings_unavailable)
                }
            }
        }
    }

    /** Offline: the list gives way to the offline page. Back online: the other way round. */
    private fun renderOfflinePage() {
        val offline = !networkOnline && !reachedWhileOffline
        offlineView?.isVisible = offline
        recyclerView.isVisible = !offline
        if (offline && isStarted()) startPulse() else stopPulse()
    }

    private fun isStarted() = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)

    /** Three rings spreading out from the icon, like a radio signal looking for a station. */
    private fun startPulse() {
        if (pulses.isNotEmpty()) return
        val page = offlineView ?: return
        pulses = listOf(R.id.offlineRing1, R.id.offlineRing2, R.id.offlineRing3)
            .mapIndexed { index, id ->
                ObjectAnimator.ofPropertyValuesHolder(
                    page.findViewById<View>(id),
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 0.48f, 1f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.48f, 1f),
                    PropertyValuesHolder.ofFloat(View.ALPHA, 0.6f, 0f)
                ).apply {
                    duration = 2700
                    startDelay = index * 900L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = DecelerateInterpolator()
                    start()
                }
            }
    }

    private fun stopPulse() {
        pulses.forEach { it.cancel() }
        pulses = emptyList()
    }

    /** A short side-to-side shake: "still no connection". */
    private fun shakeOfflineIcon() {
        val core = offlineView?.findViewById<View>(R.id.offlineCore) ?: return
        val d = resources.displayMetrics.density
        ObjectAnimator.ofFloat(
            core, View.TRANSLATION_X, 0f, -14f * d, 14f * d, -10f * d, 10f * d, -4f * d, 4f * d, 0f
        ).setDuration(380).start()
    }

    override fun onStart() {
        super.onStart()
        if (view != null) renderOfflinePage()
    }

    override fun onStop() {
        super.onStop()
        stopPulse()
    }

    override fun onDestroyView() {
        stopPulse()
        offlineView = null
        super.onDestroyView()
    }

    override fun createLayoutManager(): LinearLayoutManager {
        return LinearLayoutManager(requireContext())
    }

    override fun createAdapter(): RadioAdapter {
        val dataSet: List<RadioStation> = adapter?.dataSet ?: emptyList()
        return RadioAdapter(
            requireActivity(),
            dataSet,
            onStationClick = { station -> playStation(station) },
            onSourcesClick = { station ->
                RadioSources.showDialog(this, radioRepository, station) {
                    baseOrder = radioRepository.cachedStations()
                    adapter?.swapDataSet(RadioFavorites.sorted(baseOrder))
                }
            },
            onFavoriteClick = { station ->
                RadioFavorites.toggle(station)
                adapter?.swapDataSet(RadioFavorites.sorted(baseOrder))
            }
        )
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateMenu(menu, inflater)
        menu.add(Menu.NONE, R.id.action_radio_scan, 0, R.string.radio_scan)
            .setIcon(R.drawable.ic_radio_scan)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        ToolbarContentTintHelper.handleOnCreateOptionsMenu(
            requireContext(),
            toolbar,
            menu,
            ATHToolbarActivity.getToolbarBackgroundColor(toolbar)
        )
    }

    override fun onPrepareMenu(menu: Menu) {
        // The Scan button becomes a Stop button while scanning.
        menu.findItem(R.id.action_radio_scan)?.apply {
            val scanning = RadioScanner.isActive
            setIcon(if (scanning) R.drawable.ic_radio_scan_stop else R.drawable.ic_radio_scan)
            setTitle(if (scanning) R.string.radio_scan_stop else R.string.radio_scan)
        }
        super.onPrepareMenu(menu)
    }

    override fun onMenuItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_radio_scan) {
            RadioScanner.toggle(requireContext(), adapter?.dataSet.orEmpty())
            return true
        }
        return super.onMenuItemSelected(item)
    }

    /**
     * Plays the tapped station through the normal player. All stations that can be played go in
     * the queue, so the next and previous buttons switch between stations.
     */
    private fun playStation(station: RadioStation) {
        if (station.streamUrl == null) {
            requireContext().showToast(R.string.radio_unavailable)
            return
        }
        RadioSources.play(this, adapter?.dataSet ?: listOf(station), station)
    }
}
