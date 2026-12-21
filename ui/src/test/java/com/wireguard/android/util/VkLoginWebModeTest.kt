package com.wireguard.android.util

import org.junit.Assert.*
import org.junit.Test

class VkLoginWebModeTest {
    private val original="Mozilla/5.0 (Linux; Android 9; TV Build/ABC; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.200 Safari/537.36"
    @Test fun `desktop QR removes mobile markers while keeping actual engine`() {
        val ua=VkLoginWebMode.userAgent(original,true)
        assertFalse(ua.contains("Android"));assertFalse(ua.contains("Mobile"));assertFalse(ua.contains("wv"));assertTrue(ua.contains("Chrome/131.0.6778.200"))
        assertEquals(ua,VkLoginWebMode.userAgent(ua,true))
    }
    @Test fun `phone fallback preserves embedded browser identity`() {
        val ua=VkLoginWebMode.userAgent(original,false)
        assertTrue(ua.contains("Android 9"));assertTrue(ua.contains("wv"));assertTrue(ua.contains("Mobile Safari/"));assertEquals(ua,VkLoginWebMode.userAgent(ua,false))
    }
}
