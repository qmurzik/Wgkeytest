package com.wireguard.android.util

internal object VkLoginWebMode {
    fun userAgent(original: String, desktop: Boolean): String {
        if (!desktop) return if (original.contains("Mobile")) original else original.replace(" Safari/", " Mobile Safari/")
        val chrome = Regex("Chrome/[0-9.]+").find(original)?.value
        val webkit = Regex("AppleWebKit/[0-9.]+").find(original)?.value ?: "AppleWebKit/537.36"
        val safari = Regex("Safari/[0-9.]+").find(original)?.value ?: "Safari/537.36"
        return "Mozilla/5.0 (X11; Linux x86_64) $webkit (KHTML, like Gecko) ${chrome?.plus(" ").orEmpty()}$safari"
    }
}
