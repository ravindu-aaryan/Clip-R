package com.clipvault.ui.common

import android.content.Context
import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap

/** Resolves package names to user-visible app labels, with a cache. Falls back to the package name. */
class AppLabels(context: Context) {
    private val pm: PackageManager = context.applicationContext.packageManager
    private val cache = ConcurrentHashMap<String, String>()

    fun labelFor(pkg: String?): String? {
        if (pkg.isNullOrBlank()) return null
        return cache.getOrPut(pkg) {
            try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) {
                pkg
            }
        }
    }
}
