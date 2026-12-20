package code.name.monkey.retromusic.fragments.radio

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.getSystemService
import androidx.lifecycle.LiveData

/**
 * Whether the device has a network that can reach the internet. Only listens while someone is
 * observing it.
 *
 * It deliberately checks for NET_CAPABILITY_INTERNET and not NET_CAPABILITY_VALIDATED: some car
 * head units cannot reach the server Android uses to validate a connection, and would be reported
 * as offline even though the internet works.
 */
class NetworkLiveData(context: Context) : LiveData<Boolean>() {

    private val manager = context.applicationContext.getSystemService<ConnectivityManager>()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            postValue(true)
        }

        override fun onLost(network: Network) {
            postValue(isOnline())
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            postValue(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        }
    }

    fun isOnline(): Boolean {
        val manager = manager ?: return true // cannot tell, so do not block the radio
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onActive() {
        value = isOnline()
        try {
            manager?.registerDefaultNetworkCallback(callback)
        } catch (e: RuntimeException) {
            // Too many callbacks registered, or not allowed: keep the value read above.
        }
    }

    override fun onInactive() {
        try {
            manager?.unregisterNetworkCallback(callback)
        } catch (e: IllegalArgumentException) {
            // It was never registered.
        }
    }
}
