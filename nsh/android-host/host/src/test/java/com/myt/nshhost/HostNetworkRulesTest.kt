package com.myt.nshhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostNetworkRulesTest {
    @Test
    fun wifiAndEthernetClassifyAsWifi() {
        val wifi = HostNetworkRules.classify(
            hasWifi = true,
            hasEthernet = false,
            hasCellular = false,
            hasOtherTransport = false,
            metered = false,
            validated = true,
            vpn = false,
        )
        assertEquals(HostNetworkRules.Snapshot("wifi", metered = false, validated = true, vpn = false), wifi)

        val ethernet = HostNetworkRules.classify(false, true, false, false, metered = false, validated = true, vpn = false)
        assertEquals("wifi", ethernet.kind)
        assertFalse(ethernet.metered)
    }

    @Test
    fun meteredWifiKeepsKindAndFlagsMetered() {
        val hotspot = HostNetworkRules.classify(true, false, false, false, metered = true, validated = false, vpn = false)
        assertEquals("wifi", hotspot.kind)
        assertTrue(hotspot.metered)
        assertFalse(hotspot.validated)
    }

    @Test
    fun cellularOtherAndUnknownAreDistinct() {
        val cellular = HostNetworkRules.classify(false, false, true, false, metered = true, validated = true, vpn = false)
        assertEquals("cellular", cellular.kind)
        assertTrue(cellular.metered)

        val other = HostNetworkRules.classify(false, false, false, true, metered = true, validated = false, vpn = true)
        assertEquals("other", other.kind)
        assertTrue(other.metered)
        assertTrue(other.vpn)

        val unknown = HostNetworkRules.classify(false, false, false, false, metered = true, validated = false, vpn = false)
        assertEquals("unknown", unknown.kind)
        // Nothing is metered when there is no network at all.
        assertFalse(unknown.metered)
    }

    @Test
    fun transportPrecedencePrefersLocalLinksOverCellular() {
        val both = HostNetworkRules.classify(true, false, true, true, metered = false, validated = true, vpn = true)
        assertEquals("wifi", both.kind)
        assertTrue(both.vpn)
    }

    @Test
    fun mapsCarryKindFlagsAndFailureReason() {
        val ok = HostNetworkRules.toMap(HostNetworkRules.Snapshot("cellular", metered = true, validated = true, vpn = false))
        assertEquals(setOf("kind", "metered", "validated", "vpn", "reason"), ok.keys)
        assertEquals("cellular", ok["kind"])
        assertEquals(true, ok["metered"])
        assertEquals(true, ok["validated"])
        assertEquals(false, ok["vpn"])
        assertEquals("", ok["reason"])

        val missing = HostNetworkRules.unknown("permission_missing")
        assertEquals("unknown", missing["kind"])
        assertEquals(false, missing["metered"])
        assertEquals(false, missing["validated"])
        assertEquals(false, missing["vpn"])
        assertEquals("permission_missing", missing["reason"])
    }

    @Test
    fun capabilitiesSupportedFromApi23() {
        assertFalse(HostNetworkRules.supportsCapabilities(22))
        assertTrue(HostNetworkRules.supportsCapabilities(23))
        assertTrue(HostNetworkRules.supportsCapabilities(34))
    }
}
