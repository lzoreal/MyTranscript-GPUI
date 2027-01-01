package com.myt.nshhost

/**
 * Pure (JVM-testable, no Android framework) network classification rules for the host network
 * bridge used by the downloads Wi-Fi-only guard.
 *
 * Ethernet is grouped with Wi-Fi: both are normally unmetered local links, and the download guard
 * only needs to tell them apart from cellular / other transports / unknown. Precedence when
 * several transports are reported: wifi/ethernet > cellular > other > unknown. A metered Wi-Fi
 * hotspot stays `wifi` with `metered = true`; the app decides whether to reject it.
 */
internal object HostNetworkRules {
    data class Snapshot(
        val kind: String,
        val metered: Boolean,
        val validated: Boolean,
        val vpn: Boolean,
    )

    const val KIND_WIFI = "wifi"
    const val KIND_CELLULAR = "cellular"
    const val KIND_OTHER = "other"
    const val KIND_UNKNOWN = "unknown"

    /** API 23+ exposes NetworkCapabilities for ConnectivityManager.activeNetwork; older releases use NetworkInfo. */
    fun supportsCapabilities(sdkInt: Int): Boolean = sdkInt >= 23

    fun classify(
        hasWifi: Boolean,
        hasEthernet: Boolean,
        hasCellular: Boolean,
        hasOtherTransport: Boolean,
        metered: Boolean,
        validated: Boolean,
        vpn: Boolean,
    ): Snapshot {
        val kind = when {
            hasWifi || hasEthernet -> KIND_WIFI
            hasCellular -> KIND_CELLULAR
            hasOtherTransport -> KIND_OTHER
            else -> KIND_UNKNOWN
        }
        return Snapshot(
            kind = kind,
            metered = metered && kind != KIND_UNKNOWN,
            validated = validated,
            vpn = vpn,
        )
    }

    fun toMap(snapshot: Snapshot, reason: String = ""): Map<String, Any?> = linkedMapOf(
        "kind" to snapshot.kind,
        "metered" to snapshot.metered,
        "validated" to snapshot.validated,
        "vpn" to snapshot.vpn,
        "reason" to reason,
    )

    /** Unknown/unavailable network payload; [reason] explains why (permission_missing, no_active_network, ...). */
    fun unknown(reason: String): Map<String, Any?> = toMap(Snapshot(KIND_UNKNOWN, metered = false, validated = false, vpn = false), reason)
}
