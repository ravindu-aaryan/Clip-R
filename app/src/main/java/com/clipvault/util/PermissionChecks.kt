package com.clipvault.util

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat

private const val A11Y_SERVICE_CLASS = "com.clipvault.capture.ClipCaptureAccessibilityService"

/** True if ClipVault's capture accessibility service is currently enabled by the user. */
fun isAccessibilityServiceEnabled(ctx: Context): Boolean {
    val am = ctx.getSystemService(AccessibilityManager::class.java) ?: return false
    val target = ComponentName(ctx.packageName, A11Y_SERVICE_CLASS)
    return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { info ->
            val si = info.resolveInfo.serviceInfo
            ComponentName(si.packageName, si.name) == target
        }
}

/** True if the app may draw over other apps (TYPE_APPLICATION_OVERLAY). */
fun canDrawOverlays(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

/** True if the device has a PIN, pattern, or password set. */
fun isDeviceSecure(ctx: Context): Boolean =
    ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

/** True if notifications may be shown (always true below Android 13). */
fun notificationsGranted(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
}
