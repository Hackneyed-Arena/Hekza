package com.hackneyed.hekza.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockerTest {

    private val hosts = setOf("doubleclick.net", "googlesyndication.com", "ads.example.org")

    @Test
    fun blocksExactHosts() {
        assertTrue(AdBlocker.matchesHost("doubleclick.net", hosts))
    }

    @Test
    fun blocksSubdomains() {
        assertTrue(AdBlocker.matchesHost("ad.doubleclick.net", hosts))
        assertTrue(AdBlocker.matchesHost("pagead2.googlesyndication.com", hosts))
    }

    @Test
    fun ignoresLookalikeAndUnrelatedHosts() {
        assertFalse(AdBlocker.matchesHost("notdoubleclick.net", hosts))
        assertFalse(AdBlocker.matchesHost("example.com", hosts))
        assertFalse(AdBlocker.matchesHost("doubleclick.net.evil.com", hosts))
    }

    @Test
    fun matchingIsCaseInsensitiveAndIgnoresTrailingDot() {
        assertTrue(AdBlocker.matchesHost("Ad.DoubleClick.NET.", hosts))
    }

    @Test
    fun emptyHostIsNotBlocked() {
        assertFalse(AdBlocker.matchesHost("", hosts))
    }

    @Test
    fun cosmeticCssAvoidsGenericAdClassSelectors() {
        // [class^="ad-"] matched YouTube's player container and stopped
        // playback; only concrete ad-slot selectors belong here.
        val script = AdBlocker.cosmeticScript()
        assertFalse(script.contains("[class^=\"ad-\"]"))
        assertFalse(script.contains("[class*=\" ad-\"]"))
        assertTrue(script.contains("ins.adsbygoogle"))
    }
}
