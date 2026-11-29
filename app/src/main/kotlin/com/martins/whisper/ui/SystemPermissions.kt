package com.martins.whisper.ui

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.martins.whisper.accessibility.DictationAccessibilityService

/** Reads and opens the real system permission state; nothing is cached. */
object SystemPermissions {

    fun read(context: Context): PermissionSnapshot = PermissionSnapshot(
        microphone = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED,
        overlay = Settings.canDrawOverlays(context),
        accessibility = accessibilityEnabled(context),
        notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED,
    )

    /**
     * The authoritative Settings.Secure list first (it is current the moment the user flips the
     * switch), AccessibilityManager as a fallback.
     */
    fun accessibilityEnabled(context: Context): Boolean {
        val component = ComponentName(context, DictationAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        )
        if (PermissionGate.accessibilityServiceEnabled(enabled, component.packageName, component.className)) {
            return true
        }
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return false
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.packageName == context.packageName }
    }

    fun overlaySettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

    fun accessibilitySettingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    /**
     * Android 13+ greys out the accessibility switch for sideloaded apps until "Allow restricted
     * settings" is chosen in the app's own info page.
     */
    fun appInfoIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    fun needsRestrictedSettingsGuide(sdk: Int = Build.VERSION.SDK_INT): Boolean =
        sdk >= Build.VERSION_CODES.TIRAMISU
}
