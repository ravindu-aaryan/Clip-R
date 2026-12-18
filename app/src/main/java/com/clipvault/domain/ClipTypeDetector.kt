package com.clipvault.domain

/** Pure-Kotlin smart type detection (no android.util.Patterns, so JVM-testable). */
object ClipTypeDetector {
    private val OTP_PLAIN = Regex("^\\d{4,8}$")
    private val OTP_GROUPED = Regex("^\\d{3,4}[ -]\\d{3,4}$")
    private val URL_SCHEME = Regex("^(https?://|www\\.)\\S+$", RegexOption.IGNORE_CASE)
    // Bare domains (no scheme/www) only count with a well-known TLD, so "file.txt" or "3.14" stay TEXT.
    private val URL_BARE = Regex(
        "^[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(com|org|net|io|in|co|dev|app|edu|gov|me|ai|uk|us|info|xyz)(/\\S*)?$",
        RegexOption.IGNORE_CASE,
    )
    private val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val PHONE = Regex("^\\+?[\\d\\s().-]{7,20}$")

    fun detect(content: String): ClipType {
        val t = content.trim()
        if (t.isEmpty()) return ClipType.TEXT
        if (t.contains('\n') || t.contains('\r')) return ClipType.TEXT
        if (OTP_PLAIN.matches(t) || OTP_GROUPED.matches(t)) return ClipType.OTP
        if (URL_SCHEME.matches(t) || URL_BARE.matches(t)) return ClipType.URL
        if (EMAIL.matches(t)) return ClipType.EMAIL
        if (PHONE.matches(t)) {
            val digits = t.count { it.isDigit() }
            if (digits in 7..15) return ClipType.PHONE
        }
        return ClipType.TEXT
    }
}
