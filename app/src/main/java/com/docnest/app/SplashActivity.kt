package com.docnest.app

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat

class SplashActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "secure_vault_prefs"
        private const val KEY_DONE = "onboarding_done"
        private const val MIN_SPLASH_MS = 280L   // ✅ ultra-fast, still visible
    }

    private val h = Handler(Looper.getMainLooper())
    private var routed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        setContentView(R.layout.activity_splash)

        // ✅ Route after a tiny delay so user sees branding, still feels instant
        h.postDelayed({ routeNow() }, MIN_SPLASH_MS)
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun routeNow() {
        if (routed) return
        routed = true

        SecurityCore.init(applicationContext)

        val sp = getSharedPreferences(PREFS, MODE_PRIVATE)
        val onboardingDone = sp.getBoolean(KEY_DONE, false)
        val permsOk = PermissionGate.allRequiredGranted(this)

        val next = if (!onboardingDone || !permsOk) {
            Intent(this, OnboardingActivity::class.java)
        } else {
            if (SecurityCore.hasPin()) {
                // ✅ strict: unlock first, then route to main
                Intent(this, VaultUnlockActivity::class.java).apply {
                    putExtra(VaultUnlockActivity.EXTRA_ROUTE_TO_MAIN, true)
                }
            } else {
                Intent(this, MainActivity::class.java)
            }
        }

        startActivity(next)
        finish()
        overridePendingTransition(0, 0)
    }


    private object PermissionGate {
        fun allRequiredGranted(ctx: android.content.Context): Boolean {
            return requiredPermissions().all { p ->
                ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
            }
        }

        fun requiredPermissions(): List<String> {
            val list = ArrayList<String>()
            list.add(android.Manifest.permission.CAMERA)

            if (Build.VERSION.SDK_INT >= 33) {
                list.add(android.Manifest.permission.READ_MEDIA_IMAGES)
                list.add(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                @Suppress("DEPRECATION")
                list.add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            return list
        }
    }
}
