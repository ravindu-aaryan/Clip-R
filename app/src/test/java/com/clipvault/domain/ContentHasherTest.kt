package com.clipvault.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ContentHasherTest {
    @Test fun knownVectorAbc() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ContentHasher.sha256Hex("abc"),
        )
    }

    @Test fun emptyString() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            ContentHasher.sha256Hex(""),
        )
    }

    @Test fun lowercaseHexLength64() {
        val h = ContentHasher.sha256Hex("héllo wörld \u2022")
        assertEquals(64, h.length)
        assertEquals(h.lowercase(), h)
    }

    @Test fun exactContentIsHashed_noTrimming() {
        assertNotEquals(ContentHasher.sha256Hex("abc"), ContentHasher.sha256Hex("abc "))
    }
}
