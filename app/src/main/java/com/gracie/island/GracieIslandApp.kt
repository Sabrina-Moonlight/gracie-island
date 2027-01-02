package com.gracie.island

import kotlinx.coroutines.launch
import com.gracie.island.system.ShizukuStatus
import com.gracie.island.permissions.Permissions
import android.app.Application
import android.content.Context
import com.gracie.island.data.LanguagePreferences
import com.gracie.island.system.AppLocale
import com.gracie.island.system.PermissionUsageMonitor
import com.gracie.island.system.ShizukuState
import com.gracie.island.system.StatusBarIconController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Application entry point. Owns the process-lifetime pieces of the Shizuku bridge: the hidden-API
 * exemption, the binder listeners behind [ShizukuState], and the coroutine scope that re-applies the
 * status-bar flags and re-reads permission usage whenever Shizuku reconnects.
 */
class GracieIslandApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Localises anything reading strings off the application context. See [AppLocale]. */
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    /**
     * Starts the singletons that have to outlive any single service or activity, and lifts the
     * hidden-API restriction they need, before anything else in the process runs.
     */
    override fun onCreate() {
        super.onCreate()
        LanguagePreferences(this).applyStored()
        // IStatusBarService is a non-SDK interface, so plain reflection on it is blocked for apps
        // targeting a recent SDK. This lifts the restriction for our process only.
        HiddenApiBypass.addHiddenApiExemptions("")
        ShizukuState.start(this)
        StatusBarIconController.start(this, appScope)
        PermissionUsageMonitor.start(this, appScope)
        // Grants itself headphone battery access whenever Shizuku becomes usable.
        appScope.launch(Dispatchers.IO) {
            ShizukuState.status.collect { status ->
                if (status == ShizukuStatus.READY) Permissions.grantBluetoothWithShizuku(this@GracieIslandApp)
            }
        }
    }
}
