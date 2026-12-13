package com.mdmesh.agent.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle

/** Copies the private SeatTap enrollment handoff from provisioning into managed-app restrictions. */
object SeatTapKioskRestrictions {
    const val PACKAGE_NAME = "com.seattap.kiosk"
    const val EXTRA_ENROLLMENT_ID = "com.seattap.kiosk.ENROLLMENT_ID"
    const val EXTRA_ENROLLMENT_TOKEN = "com.seattap.kiosk.ENROLLMENT_TOKEN"
    const val EXTRA_PORTAL_URL = "com.seattap.kiosk.PORTAL_URL"

    private const val PREFS = "seattap_kiosk_handoff"

    fun captureFromProvisioning(context: Context, intent: Intent) {
        val extras = extras(intent) ?: return
        val enrollmentId = extras.getString(EXTRA_ENROLLMENT_ID)?.trim().orEmpty()
        val enrollmentToken = extras.getString(EXTRA_ENROLLMENT_TOKEN)?.trim().orEmpty()
        val portalUrl = extras.getString(EXTRA_PORTAL_URL)?.trim().orEmpty()
        if (enrollmentId.isEmpty() || enrollmentToken.isEmpty() || portalUrl.isEmpty()) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(EXTRA_ENROLLMENT_ID, enrollmentId)
            .putString(EXTRA_ENROLLMENT_TOKEN, enrollmentToken)
            .putString(EXTRA_PORTAL_URL, portalUrl)
            .commit()
        applyIfInstalled(context)
    }

    fun applyIfInstalled(context: Context, packageName: String = PACKAGE_NAME) {
        if (packageName != PACKAGE_NAME) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val enrollmentId = prefs.getString(EXTRA_ENROLLMENT_ID, null)?.takeIf(String::isNotBlank) ?: return
        val enrollmentToken = prefs.getString(EXTRA_ENROLLMENT_TOKEN, null)?.takeIf(String::isNotBlank) ?: return
        val portalUrl = prefs.getString(EXTRA_PORTAL_URL, null)?.takeIf(String::isNotBlank) ?: return
        runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return
            if (!dpm.isDeviceOwnerApp(context.packageName)) return
            context.packageManager.getApplicationInfo(PACKAGE_NAME, PackageManager.GET_META_DATA)
            dpm.setApplicationRestrictions(
                AdminReceiver.componentName(context),
                PACKAGE_NAME,
                Bundle().apply {
                    putString(EXTRA_ENROLLMENT_ID, enrollmentId)
                    putString(EXTRA_ENROLLMENT_TOKEN, enrollmentToken)
                    putString(EXTRA_PORTAL_URL, portalUrl)
                },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT).forEach { permission ->
                    dpm.setPermissionGrantState(AdminReceiver.componentName(context), PACKAGE_NAME, permission,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
                }
            } else {
                dpm.setPermissionGrantState(
                    AdminReceiver.componentName(context), PACKAGE_NAME, android.Manifest.permission.ACCESS_FINE_LOCATION,
                    DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                )
            }
            dpm.setLockTaskPackages(AdminReceiver.componentName(context), arrayOf(PACKAGE_NAME))
            dpm.addPersistentPreferredActivity(
                AdminReceiver.componentName(context),
                IntentFilter().apply {
                    addAction(Intent.ACTION_MAIN)
                    addCategory(Intent.CATEGORY_HOME)
                    addCategory(Intent.CATEGORY_DEFAULT)
                },
                ComponentName(PACKAGE_NAME, "com.seattap.kiosk.SeatTapHomeAlias"),
            )
        }
    }

    private fun extras(intent: Intent): PersistableBundle? {
        @Suppress("DEPRECATION")
        return intent.getParcelableExtra<PersistableBundle>(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
    }
}
