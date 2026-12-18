package com.clipvault.data.settings

data class AppSettings(
    val captureEnabled: Boolean = true,
    val maxItems: Int = 50, // 10..500
    val expiryHours: Int = 0, // 0 = off
    val lockTimeoutSec: Int = 30, // 15, 30, 60, 120, 300
    val maskPreviews: Boolean = true,
    val aggressiveDetection: Boolean = false,
    val bubbleEnabled: Boolean = true,
    val bubbleX: Int = 0,
    val bubbleY: Int = 300,
    val blocklist: Set<String> = emptySet(),
    val setupDismissed: Boolean = false,
) {
    companion object {
        const val MIN_ITEMS = 10
        const val MAX_ITEMS = 500
        val LOCK_TIMEOUTS_SEC = listOf(15, 30, 60, 120, 300)
    }
}
