package com.myt.nshhost

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build

/**
 * Native default-network query for `myt.android.network.status`.
 *
 * Uses ConnectivityManager + NetworkCapabilities on API 23+ (`NetworkInfo` below that, unreachable
 * on minSdk 26 but kept for API compatibility). Reuses the normal install-time permission
 * ACCESS_NETWORK_STATE; when it is missing, the active network is absent or the platform throws,
 * the result degrades to `unknown` with a reason instead of crashing.
 */
internal object HostNetwork {
    fun status(context: Context): Map<String, Any?> {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) {
            return HostNetworkRules.unknown("permission_missing")
        }
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return HostNetworkRules.unknown("connectivity_unavailable")
        return try {
            if (HostNetworkRules.supportsCapabilities(Build.VERSION.SDK_INT)) {
                statusFromCapabilities(manager)
            } else {
                @Suppress("DEPRECATION")
                statusFromLegacy(manager)
            }
        } catch (error: SecurityException) {
            HostNetworkRules.unknown("permission_missing")
        } catch (error: Throwable) {
            HostNetworkRules.unknown("query_failed")
        }
    }

    private fun statusFromCapabilities(manager: ConnectivityManager): Map<String, Any?> {
        val active = manager.activeNetwork ?: return HostNetworkRules.unknown("no_active_network")
        val activeCaps = manager.getNetworkCapabilities(active) ?: return HostNetworkRules.unknown("no_capabilities")
        val vpn = activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        // A VPN network sometimes reports only TRANSPORT_VPN; follow it to the underlying network
        // so Wi-Fi-only downloads are not rejected just because a VPN is active.
        val effective = if (vpn && !hasDirectTransport(activeCaps)) {
            underlyingCapabilities(manager) ?: activeCaps
        } else {
            activeCaps
        }
        val snapshot = HostNetworkRules.classify(
            hasWifi = effective.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            hasEthernet = effective.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
            hasCellular = effective.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
            hasOtherTransport = effective.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH),
            metered = !effective.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            validated = effective.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            vpn = vpn,
        )
        return HostNetworkRules.toMap(snapshot)
    }

    private fun hasDirectTransport(caps: NetworkCapabilities): Boolean =
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)

    @Suppress("DEPRECATION")
    private fun underlyingCapabilities(manager: ConnectivityManager): NetworkCapabilities? {
        var fallback: NetworkCapabilities? = null
        for (network in manager.allNetworks) {
            val caps = manager.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!hasDirectTransport(caps)) continue
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return caps
            if (fallback == null) fallback = caps
        }
        return fallback
    }

    @Suppress("DEPRECATION")
    private fun statusFromLegacy(manager: ConnectivityManager): Map<String, Any?> {
        val info = manager.activeNetworkInfo
        if (info == null || !info.isConnected) return HostNetworkRules.unknown("no_active_network")
        val type = info.type
        val snapshot = HostNetworkRules.classify(
            hasWifi = type == ConnectivityManager.TYPE_WIFI,
            hasEthernet = type == ConnectivityManager.TYPE_ETHERNET,
            hasCellular = type == ConnectivityManager.TYPE_MOBILE || type == ConnectivityManager.TYPE_WIMAX,
            hasOtherTransport = type == ConnectivityManager.TYPE_VPN || type == ConnectivityManager.TYPE_BLUETOOTH,
            metered = manager.isActiveNetworkMetered,
            validated = info.isConnected,
            vpn = type == ConnectivityManager.TYPE_VPN,
        )
        return HostNetworkRules.toMap(snapshot)
    }
}
