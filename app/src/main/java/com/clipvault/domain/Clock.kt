package com.clipvault.domain

import android.os.SystemClock
import javax.inject.Inject

/** Abstraction over time so auth and pruning logic can be tested with a fake clock. */
interface Clock {
    /** Wall-clock time in epoch milliseconds. */
    fun now(): Long

    /** Monotonic time since boot in milliseconds (unaffected by wall-clock changes). */
    fun elapsedRealtime(): Long
}

class SystemClockImpl @Inject constructor() : Clock {
    override fun now(): Long = System.currentTimeMillis()

    override fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()
}
