package com.docnest.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.biometric.BiometricManager
import com.docnest.app.databinding.ActivitySecurityBinding
import com.google.android.material.card.MaterialCardView

class SecurityActivity : LockedActivity() {

    private lateinit var binding: ActivitySecurityBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ensure storage is ready
        runCatching { SecurityCore.init(applicationContext) }

        binding = ActivitySecurityBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()

        // Defensive init (process restore / cold start)
        runCatching { SecurityCore.init(applicationContext) }

        val hasPin = SecurityCore.hasPin()
        val screenshotOn = SecurityCore.isScreenshotProtectionEnabled()

        val biometricState = computeBiometricState()
        val bioActuallyEnabled = biometricState == BiometricState.ENABLED_USABLE

        // If user had it ON before but now device can’t authenticate -> force disable
        if (SecurityCore.isBiometricEnabled() && biometricState != BiometricState.ENABLED_USABLE) {
            SecurityCore.setBiometricEnabled(false)
            SecurityCore.setBiometricAppUnlockEnabled(false)
            SecurityCore.setBiometricSensitiveActionsEnabled(false)
        }

        renderVaultCard(
            hasPin = hasPin,
            bioEnabled = bioActuallyEnabled,
            screenshotOn = screenshotOn
        )

        // 0) PIN
        setupOption(
            index = 0,
            icon = R.drawable.ic_key,
            title = if (hasPin) "Change App PIN" else "Create App PIN",
            subtitle = "PIN locks the entire app + vault",
            status = if (hasPin) "Set" else "Not Set"
        ) { startActivity(Intent(this, SecurityPinActivity::class.java)) }

        // 1) Biometric
        val bioSubtitle = when (biometricState) {
            BiometricState.BLOCKED_NO_PIN -> "Set App PIN first"
            BiometricState.UNAVAILABLE -> "Not available on this device"
            BiometricState.NOT_ENROLLED -> "Enroll fingerprint/face in device settings"
            BiometricState.DISABLED_USABLE -> "Turn on to use fingerprint/face unlock"
            BiometricState.ENABLED_USABLE -> "Use fingerprint/face to unlock"
        }
        val bioStatus = if (bioActuallyEnabled) "Enabled" else "Disabled"

        setupOption(
            index = 1,
            icon = R.drawable.fingerprint,
            title = "Biometric Authentication",
            subtitle = bioSubtitle,
            status = bioStatus,
            // Enabled only when usable; but still clickable to guide user to fix missing PIN/enrollment
            enabled = biometricState == BiometricState.ENABLED_USABLE || biometricState == BiometricState.DISABLED_USABLE,
            allowClickWhenDisabled = true
        ) {
            when (biometricState) {
                BiometricState.BLOCKED_NO_PIN -> {
                    startActivity(Intent(this, SecurityPinActivity::class.java))
                }
                BiometricState.NOT_ENROLLED -> {
                    openBiometricEnrollSettings()
                }
                BiometricState.UNAVAILABLE -> {
                    runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                }
                BiometricState.DISABLED_USABLE,
                BiometricState.ENABLED_USABLE -> {
                    startActivity(Intent(this, SecurityBiometricActivity::class.java))
                }
            }
        }

        // 2) Screenshot protection
        setupOption(
            index = 2,
            icon = R.drawable.eye,
            title = "Screenshot Protection",
            subtitle = "Prevent screen capture",
            status = if (screenshotOn) "Active" else "Off"
        ) { startActivity(Intent(this, SecurityScreenshotProtectionActivity::class.java)) }

        // 3) Encryption status
        setupOption(
            index = 3,
            icon = R.drawable.lock,
            title = "Encryption Status",
            subtitle = "View encryption details",
            status = if (hasPin) "Protected" else "Not Protected"
        ) { startActivity(Intent(this, SecurityEncryptionActivity::class.java)) }

        // 4) Auto-lock
        setupOption(
            index = 4,
            icon = R.drawable.clock,
            title = "Auto-Lock",
            subtitle = "Configure timeout settings",
            status = formatAutoLock(SecurityCore.getAutoLockMs())
        ) { startActivity(Intent(this, SecurityAutoLockActivity::class.java)) }

        // 5) Logs
        setupOption(
            index = 5,
            icon = R.drawable.history,
            title = "Security Log",
            subtitle = "View access history"
        ) { startActivity(Intent(this, SecurityLogActivity::class.java)) }
    }

    // ----------------------------
    // Strict biometric evaluation
    // ----------------------------

    private enum class BiometricState {
        BLOCKED_NO_PIN,
        UNAVAILABLE,
        NOT_ENROLLED,
        DISABLED_USABLE,
        ENABLED_USABLE
    }

    private fun computeBiometricState(): BiometricState {
        if (!SecurityCore.hasPin()) return BiometricState.BLOCKED_NO_PIN

        val bm = BiometricManager.from(this)

        val can = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            bm.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
        } else {
            @Suppress("DEPRECATION")
            bm.canAuthenticate()
        }

        return when (can) {
            BiometricManager.BIOMETRIC_SUCCESS -> {
                if (SecurityCore.isBiometricEnabled()) BiometricState.ENABLED_USABLE
                else BiometricState.DISABLED_USABLE
            }
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricState.NOT_ENROLLED
            else -> BiometricState.UNAVAILABLE
        }
    }

    private fun openBiometricEnrollSettings() {
        runCatching {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                    putExtra(
                        Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                BiometricManager.Authenticators.BIOMETRIC_WEAK
                    )
                }
            } else {
                @Suppress("DEPRECATION")
                Intent(Settings.ACTION_SECURITY_SETTINGS)
            }
            startActivity(intent)
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun renderVaultCard(hasPin: Boolean, bioEnabled: Boolean, screenshotOn: Boolean) {
        val card = findFirstCardRoot(binding.root) ?: return

        val title = if (hasPin) "Vault Secured" else "Vault Not Secured"
        val sub = if (hasPin) {
            when {
                bioEnabled && screenshotOn -> "PIN + Biometric + Screenshot protection active"
                bioEnabled -> "PIN + Biometric protection active"
                screenshotOn -> "PIN + Screenshot protection active"
                else -> "App is protected with PIN"
            }
        } else {
            "Create App PIN to secure your vault"
        }

        setCardTitleSubtitle(card, title, sub)
    }

    private fun formatAutoLock(ms: Long): String {
        return when (ms) {
            30_000L -> "30s"
            60_000L -> "1m"
            5 * 60_000L -> "5m"
            15 * 60_000L -> "15m"
            30 * 60_000L -> "30m"
            Long.MAX_VALUE -> "Never"
            else -> "${ms / 1000}s"
        }
    }

    private fun setupOption(
        index: Int,
        icon: Int,
        title: String,
        subtitle: String,
        status: String? = null,
        enabled: Boolean = true,
        allowClickWhenDisabled: Boolean = false,
        onClick: () -> Unit
    ) {
        val container = binding.optionContainer
        if (index >= container.childCount) return

        val optionView = container.getChildAt(index)

        // Preferred binding (if IDs exist)
        optionView.findViewById<ImageView?>(R.id.ivIcon)?.setImageResource(icon)
        optionView.findViewById<TextView?>(R.id.tvTitle)?.text = title
        optionView.findViewById<TextView?>(R.id.tvSubtitle)?.text = subtitle

        val statusView = optionView.findViewById<TextView?>(R.id.tvStatus)
        if (statusView != null) {
            if (status != null) {
                statusView.text = status
                statusView.visibility = View.VISIBLE
            } else {
                statusView.visibility = View.GONE
            }
        } else {
            // Fallback: bind by on-screen positions
            optionView.post {
                bindOptionRowByPosition(optionView, title, subtitle, status, icon)
            }
        }

        val clickable = enabled || allowClickWhenDisabled
        optionView.alpha = if (enabled) 1f else 0.45f
        optionView.isEnabled = clickable
        optionView.isClickable = clickable
        optionView.setOnClickListener(null)
        if (clickable) optionView.setOnClickListener { onClick() }
    }

    // ----------------------------
    // Robust UI binding helpers
    // ----------------------------

    private fun findFirstCardRoot(root: View): MaterialCardView? {
        fun dfs(v: View): MaterialCardView? {
            if (v is MaterialCardView) return v
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    val r = dfs(v.getChildAt(i))
                    if (r != null) return r
                }
            }
            return null
        }
        return dfs(root)
    }

    private fun setCardTitleSubtitle(card: View, title: String, subtitle: String) {
        card.post {
            val tvs = collectTextViews(card)
            if (tvs.isEmpty()) return@post

            val pos = tvs.map { tv ->
                val xy = IntArray(2)
                tv.getLocationOnScreen(xy)
                Triple(tv, xy[0], xy[1])
            }.sortedWith(compareBy({ it.third }, { it.second }))

            pos.getOrNull(0)?.first?.text = title
            pos.getOrNull(1)?.first?.text = subtitle
        }
    }

    private fun bindOptionRowByPosition(
        row: View,
        title: String,
        subtitle: String,
        status: String?,
        iconRes: Int
    ) {
        val tvs = collectTextViews(row)
        val ivs = collectImageViews(row)

        // icon: left-most ImageView
        val iconIv = ivs.minByOrNull { iv ->
            val xy = IntArray(2)
            iv.getLocationOnScreen(xy)
            xy[0]
        }
        iconIv?.setImageResource(iconRes)

        if (tvs.isEmpty()) return

        val positioned = tvs.map { tv ->
            val xy = IntArray(2)
            tv.getLocationOnScreen(xy)
            TvPos(tv, xy[0], xy[1])
        }

        // status: right-most TextView
        val statusTv = positioned.maxByOrNull { it.x }?.tv

        // left group: everything except statusTv, sorted top->bottom
        val left = positioned
            .filter { it.tv != statusTv }
            .sortedWith(compareBy({ it.y }, { it.x }))
            .map { it.tv }

        left.getOrNull(0)?.text = title
        left.getOrNull(1)?.text = subtitle

        if (statusTv != null) {
            if (status != null) {
                statusTv.text = status
                statusTv.visibility = View.VISIBLE
            } else {
                statusTv.visibility = View.GONE
            }
        }
    }

    private data class TvPos(val tv: TextView, val x: Int, val y: Int)

    private fun collectTextViews(root: View): List<TextView> {
        val out = ArrayList<TextView>()
        fun dfs(v: View) {
            if (v is TextView) out.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) dfs(v.getChildAt(i))
        }
        dfs(root)
        return out
    }

    private fun collectImageViews(root: View): List<ImageView> {
        val out = ArrayList<ImageView>()
        fun dfs(v: View) {
            if (v is ImageView) out.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) dfs(v.getChildAt(i))
        }
        dfs(root)
        return out
    }
}
