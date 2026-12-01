package com.zerotoone.bottlemap.telemetry

import android.content.pm.PackageManager
import com.zerotoone.bottlemap.BuildConfig
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class TelemetryManifestTest {
    @Test fun debugBuildOmitsFirebaseRuntimeAndManifestConfiguration() {
        val app=RuntimeEnvironment.getApplication()
        val info=app.packageManager.getApplicationInfo(app.packageName,PackageManager.GET_META_DATA)
        assertFalse(BuildConfig.FIREBASE_ENABLED)
        assertFalse(BuildConfig.TELEMETRY_BUILD_ALLOWED)
        assertThrows(ClassNotFoundException::class.java) { Class.forName("com.google.firebase.FirebaseApp") }
        for (key in listOf("firebase_analytics_collection_enabled","firebase_crashlytics_collection_enabled",
            "firebase_analytics_collection_deactivated",
            "google_analytics_adid_collection_enabled","google_analytics_default_allow_ad_personalization_signals",
            "google_analytics_automatic_screen_reporting_enabled")) {
            assertFalse(key,info.metaData?.containsKey(key) == true)
        }
        val pkg=app.packageManager.getPackageInfo(app.packageName,
            PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS)
        assertFalse(pkg.providers.orEmpty().any { it.name=="com.google.firebase.provider.FirebaseInitProvider" })
        assertFalse(pkg.receivers.orEmpty().any { it.name.endsWith(".DebugCrashReceiver") })
        for (permission in listOf("com.google.android.gms.permission.AD_ID",
            "android.permission.ACCESS_ADSERVICES_AD_ID", "android.permission.ACCESS_ADSERVICES_ATTRIBUTION")) {
            assertFalse(permission,pkg.requestedPermissions.orEmpty().contains(permission))
        }
    }
}
