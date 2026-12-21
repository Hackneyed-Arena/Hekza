package com.hackneyed.hekza.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceWorkerProbeTest {

    @Test
    fun detectsTheInternalHeaderCaseInsensitively() {
        assertTrue(
            ServiceWorkerProbe.carriesProbeHeader(
                mapOf("x-hekza-probe-abc123" to "1"),
                name = "X-Hekza-Probe-abc123",
            ),
        )
        assertFalse(
            ServiceWorkerProbe.carriesProbeHeader(
                mapOf("User-Agent" to "WebView"),
                name = "X-Hekza-Probe-abc123",
            ),
        )
        assertFalse(ServiceWorkerProbe.carriesProbeHeader(null))
    }

    @Test
    fun headerNameIsUnpredictable() {
        assertTrue(ServiceWorkerProbe.headerName.startsWith("X-Hekza-Probe-"))
        assertTrue(ServiceWorkerProbe.headerName.length > "X-Hekza-Probe-".length)
    }
}
