package com.clipvault.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipTypeDetectorTest {
    private fun t(s: String) = ClipTypeDetector.detect(s)

    @Test fun urls() {
        assertEquals(ClipType.URL, t("https://example.com/path?q=1"))
        assertEquals(ClipType.URL, t("HTTP://EXAMPLE.COM"))
        assertEquals(ClipType.URL, t("www.example.com"))
        assertEquals(ClipType.URL, t("example.com"))
        assertEquals(ClipType.URL, t("sub.example.co.uk/a/b"))
        assertEquals(ClipType.URL, t("  https://example.com  "))
    }

    @Test fun emails() {
        assertEquals(ClipType.EMAIL, t("user@example.com"))
        assertEquals(ClipType.EMAIL, t("first.last+tag@sub.example.org"))
        assertEquals(ClipType.TEXT, t("user@localhost"))
        assertEquals(ClipType.TEXT, t("not an email@x.com"))
    }

    @Test fun phones() {
        assertEquals(ClipType.PHONE, t("+1 (415) 555-2671"))
        assertEquals(ClipType.PHONE, t("+44 20 7946 0958"))
        assertEquals(ClipType.PHONE, t("555 12 34"))
        assertEquals(ClipType.PHONE, t("4155552671"))
        // 16 digits is too long for a phone number
        assertEquals(ClipType.TEXT, t("1234567890123456"))
    }

    @Test fun otps() {
        assertEquals(ClipType.OTP, t("1234"))
        assertEquals(ClipType.OTP, t("123456"))
        assertEquals(ClipType.OTP, t("12345678"))
        assertEquals(ClipType.OTP, t("123 456"))
        assertEquals(ClipType.OTP, t("123-456"))
        assertEquals(ClipType.OTP, t("1234 5678"))
        assertEquals(ClipType.OTP, t(" 123456 "))
    }

    @Test fun sevenToEightDigitNumbersWithoutExtraSeparatorsAreOtpPerSection4() {
        // Documented ambiguity: OTP rules win over PHONE for 4-8 plain digits and "ddd-dddd".
        assertEquals(ClipType.OTP, t("1234567"))
        assertEquals(ClipType.OTP, t("555-1234"))
    }

    @Test fun shortDigitStringsAreText() {
        assertEquals(ClipType.TEXT, t("1"))
        assertEquals(ClipType.TEXT, t("123"))
        assertEquals(ClipType.TEXT, t("12 3"))
    }

    @Test fun nineDigitsIsPhoneNotOtpPerSection4Rules() {
        // SPEC §10 says "9 digits = TEXT" but §4 (PHONE: 7-15 digits) makes it PHONE. Code follows §4.
        assertEquals(ClipType.PHONE, t("123456789"))
    }

    @Test fun plainTextAndBlank() {
        assertEquals(ClipType.TEXT, t("hello world"))
        assertEquals(ClipType.TEXT, t(""))
        assertEquals(ClipType.TEXT, t("   "))
        assertEquals(ClipType.TEXT, t("see https://example.com now"))
    }

    @Test fun multilineIsAlwaysText() {
        assertEquals(ClipType.TEXT, t("123456\n789012"))
        assertEquals(ClipType.TEXT, t("https://a.com\nhttps://b.com"))
        assertEquals(ClipType.TEXT, t("a@b.com\r\nc@d.com"))
    }

    @Test fun trailingNewlineIsTrimmedSoSingleLine() {
        assertEquals(ClipType.OTP, t("123456\n"))
    }
}
