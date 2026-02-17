package com.docnest.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat

open class LockedActivity : BaseAnimActivity() {
    companion object {
        @Volatile private var launching = false
    }
    private var bannerView: View? = null
    private val bannerHandler = Handler(Looper.getMainLooper())
    private var bannerHideRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { SecurityCore.init(applicationContext) }
    }

    override fun onResume() {
        super.onResume()

        // 1) Auto-lock gate (plug your unlock screen here later if needed)
        if (SecurityCore.isLockedNow()) {
            // If you already have an AppLockActivity, you can launch it here.
            // startActivity(Intent(this, AppLockActivity::class.java))
            return
        }

        // 2) Apply screenshot protection based on settings
        applyScreenshotPolicy()


    }

    override fun onPause() {
        super.onPause()
        removeBanner()
    }

    private fun applyScreenshotPolicy() {
        val enabled = SecurityCore.isScreenshotProtectionEnabled()
        if (enabled) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }


    private fun enforceLockIfNeeded() {
        // Don’t block unlock screen itself
        if (this is VaultUnlockActivity) return

        SecurityCore.init(applicationContext)

        if (!SecurityCore.hasPin()) return
        if (!SecurityCore.isLockedNow()) return
        if (launching) return

        launching = true
        startActivity(
            Intent(this, VaultUnlockActivity::class.java).apply {
                putExtra(VaultUnlockActivity.EXTRA_ROUTE_TO_MAIN, false)
                addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
        )
        overridePendingTransition(0, 0)

        // reset flag shortly (prevents double-launch)
        window.decorView.postDelayed({ launching = false }, 350)
    }
    private fun restartAutoHide() {
        bannerHideRunnable?.let { bannerHandler.removeCallbacks(it) }
        val r = Runnable { removeBanner() }
        bannerHideRunnable = r
        bannerHandler.postDelayed(r, 3000L)
    }

    private fun removeBanner() {
        bannerHideRunnable?.let { bannerHandler.removeCallbacks(it) }
        bannerHideRunnable = null

        val root = findViewById<FrameLayout>(android.R.id.content) ?: return
        bannerView?.let { root.removeView(it) }
        bannerView = null
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
