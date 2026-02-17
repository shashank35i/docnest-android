package com.docnest.app

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Locks the vault when app goes background (if enabled),
 * and logs lifecycle events.
 *
 * PIN-only model:
 * - Only applies lock behavior if a PIN is configured.
 */
class AppLifecycleObserver(
    private val appContext: Context
) : DefaultLifecycleObserver {

    override fun onStop(owner: LifecycleOwner) {
        // App went background
        if (!SecurityCore.hasPin()) return

        if (SecurityCore.isLockOnBackgroundEnabled()) {
            SecurityCore.lockNow("App backgrounded")
        } else {
            // If background-lock disabled, we still keep time-based auto lock via isLockedNow()
            SecurityCore.addLog("App Backgrounded", "Background lock disabled", true)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        // App came foreground
        if (!SecurityCore.hasPin()) return
        SecurityCore.addLog("App Foreground", "Returned to app", true)
    }
}
