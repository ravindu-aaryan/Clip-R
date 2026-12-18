package com.clipvault.capture

import com.clipvault.data.settings.AppSettings
import com.clipvault.domain.MAX_CONTENT_CHARS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipFilterTest {
    private val own = "com.clipvault"
    private val on = AppSettings()

    private fun eval(
        text: String = "hello",
        sensitive: Boolean = false,
        pkg: String? = "com.other",
        settings: AppSettings = on,
    ) = ClipFilter.evaluate(text, sensitive, pkg, settings, own)

    private fun skip(r: SkipReason) = FilterDecision.Skip(r)

    @Test fun accepts() = assertEquals(FilterDecision.Accept, eval())
    @Test fun acceptsNullPackage() = assertEquals(FilterDecision.Accept, eval(pkg = null))
    @Test fun captureDisabled() = assertEquals(skip(SkipReason.CAPTURE_DISABLED), eval(settings = on.copy(captureEnabled = false)))
    @Test fun ownPackage() = assertEquals(skip(SkipReason.OWN_PACKAGE), eval(pkg = own))
    @Test fun blocklisted() = assertEquals(skip(SkipReason.BLOCKLISTED), eval(settings = on.copy(blocklist = setOf("com.other"))))
    @Test fun sensitive() = assertEquals(skip(SkipReason.SENSITIVE), eval(sensitive = true))
    @Test fun blank() = assertEquals(skip(SkipReason.BLANK), eval(text = "  \n\t"))
    @Test fun tooLarge() = assertEquals(skip(SkipReason.TOO_LARGE), eval(text = "a".repeat(MAX_CONTENT_CHARS + 1)))
    @Test fun exactlyMaxIsAccepted() = assertEquals(FilterDecision.Accept, eval(text = "a".repeat(MAX_CONTENT_CHARS)))

    @Test fun orderDisabledBeatsEverything() {
        val s = on.copy(captureEnabled = false, blocklist = setOf(own))
        assertEquals(skip(SkipReason.CAPTURE_DISABLED), eval(text = "", sensitive = true, pkg = own, settings = s))
    }

    @Test fun orderOwnBeforeBlocklist() {
        assertEquals(skip(SkipReason.OWN_PACKAGE), eval(pkg = own, settings = on.copy(blocklist = setOf(own))))
    }

    @Test fun orderBlocklistBeforeSensitive() {
        assertEquals(skip(SkipReason.BLOCKLISTED), eval(sensitive = true, settings = on.copy(blocklist = setOf("com.other"))))
    }

    @Test fun orderSensitiveBeforeBlank() = assertEquals(skip(SkipReason.SENSITIVE), eval(text = " ", sensitive = true))

    @Test fun preCheck() {
        assertNull(ClipFilter.preCheck("com.other", on, own))
        assertEquals(SkipReason.OWN_PACKAGE, ClipFilter.preCheck(own, on, own))
    }

    @Test fun recentDuplicateFilter() {
        val f = RecentDuplicateFilter(windowMs = 1_500)
        assertEquals(false, f.isDuplicate("h", CaptureTrigger.SIGNAL, 0))
        f.record("h", 0)
        assertEquals(true, f.isDuplicate("h", CaptureTrigger.SIGNAL, 1_500))
        assertEquals(false, f.isDuplicate("h", CaptureTrigger.SIGNAL, 1_501))
        assertEquals(false, f.isDuplicate("other", CaptureTrigger.SIGNAL, 10))
        assertEquals(false, f.isDuplicate("h", CaptureTrigger.MANUAL, 10))
        assertEquals(true, f.isDuplicate("h", CaptureTrigger.APP_FOCUS, 1_000_000))
        f.clear()
        assertEquals(false, f.isDuplicate("h", CaptureTrigger.APP_FOCUS, 1_000_000))
    }
}
