package com.myt.cover

import com.myt.cover.data.DownloadNetworkRules
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNetworkRulesTest {
    @Test fun wifiOnlyBlocksOutsideWifiOrEthernet() {
        assertTrue(DownloadNetworkRules.shouldBlock(wifiOnly = true, onUnmeteredTransport = false))
        assertFalse(DownloadNetworkRules.shouldBlock(wifiOnly = true, onUnmeteredTransport = true))
    }

    @Test fun disabledWifiOnlyAllowsAnyNetwork() {
        assertFalse(DownloadNetworkRules.shouldBlock(wifiOnly = false, onUnmeteredTransport = false))
        assertFalse(DownloadNetworkRules.shouldBlock(wifiOnly = false, onUnmeteredTransport = true))
    }
}