package com.clipvault.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class MaskingTest {
    private val dots6 = "\u2022".repeat(6)

    @Test fun unmaskedShowsContent() {
        assertEquals("hello", Masking.preview("hello", ClipType.TEXT, masked = false))
        assertEquals("123456", Masking.preview("123456", ClipType.OTP, masked = false))
    }

    @Test fun unmaskedTruncatesTo200() {
        val s = "a".repeat(250)
        assertEquals("a".repeat(200), Masking.preview(s, ClipType.TEXT, false))
    }

    @Test fun unmaskedReplacesNewlines() {
        assertEquals("a \u23CE b", Masking.preview("a\nb", ClipType.TEXT, false))
        assertEquals("a \u23CE b", Masking.preview("a\r\nb", ClipType.TEXT, false))
        assertEquals("a \u23CE b", Masking.preview("a\rb", ClipType.TEXT, false))
    }

    @Test fun maskedOtpIsSixDots() {
        assertEquals(dots6, Masking.preview("12345678", ClipType.OTP, true))
    }

    @Test fun maskedTextShowsTwoCharsAndLength() {
        assertEquals("He$dots6 (11 chars)", Masking.preview("Hello world", ClipType.TEXT, true))
        assertEquals("ht$dots6 (13 chars)", Masking.preview("https://a.com", ClipType.URL, true))
    }

    @Test fun maskedShortContent() {
        assertEquals("a$dots6 (1 chars)", Masking.preview("a", ClipType.TEXT, true))
    }

    @Test fun maskedNeverLeaksBeyondTwoChars() {
        val p = Masking.preview("supersecretpassword", ClipType.TEXT, true)
        assertEquals(false, p.contains("secret"))
    }
}
