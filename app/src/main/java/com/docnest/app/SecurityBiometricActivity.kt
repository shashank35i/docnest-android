package com.docnest.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.docnest.app.databinding.ActivitySecurityBiometricBinding
import com.google.android.material.card.MaterialCardView

class SecurityBiometricActivity : LockedActivity() {

    private lateinit var binding: ActivitySecurityBiometricBinding
    private var bindingUi = false

    private val BIO_AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        runCatching { SecurityCore.init(applicationContext) }

        binding = ActivitySecurityBiometricBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        bindState()

        binding.switchEnableBiometric.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi) return@setOnCheckedChangeListener

            if (isChecked) {
                promptBiometricEnable()
            } else {
                SecurityCore.setBiometricEnabled(false)
                SecurityCore.setBiometricAppUnlockEnabled(false)
                SecurityCore.setBiometricSensitiveActionsEnabled(false)
                setChildrenEnabled(false)
                bindState()
            }
        }

        binding.switchAppUnlock.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi) return@setOnCheckedChangeListener
            if (!SecurityCore.isBiometricEnabled()) {
                bindingUi = true
                binding.switchAppUnlock.isChecked = false
                bindingUi = false
                return@setOnCheckedChangeListener
            }
            SecurityCore.setBiometricAppUnlockEnabled(isChecked)
            bindState()
        }

        binding.switchSensitiveActions.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi) return@setOnCheckedChangeListener
            if (!SecurityCore.isBiometricEnabled()) {
                bindingUi = true
                binding.switchSensitiveActions.isChecked = false
                bindingUi = false
                return@setOnCheckedChangeListener
            }
            SecurityCore.setBiometricSensitiveActionsEnabled(isChecked)
            bindState()
        }

        binding.btnReRegister.setOnClickListener { promptBiometricEnable() }
    }

    override fun onResume() {
        super.onResume()
        runCatching { SecurityCore.init(applicationContext) }
        bindState()
    }

    private fun bindState() {
        val hasPin = SecurityCore.hasPin()
        val can = biometricCanAuthenticate()

        // strict: if previously enabled but now not usable -> force off
        if (SecurityCore.isBiometricEnabled() && !(hasPin && can == BiometricManager.BIOMETRIC_SUCCESS)) {
            SecurityCore.setBiometricEnabled(false)
            SecurityCore.setBiometricAppUnlockEnabled(false)
            SecurityCore.setBiometricSensitiveActionsEnabled(false)
        }

        val enabledUsable = hasPin &&
                (can == BiometricManager.BIOMETRIC_SUCCESS) &&
                SecurityCore.isBiometricEnabled()

        bindingUi = true

        // IMPORTANT: still allow tapping switch when NOT enrolled / no pin -> we guide user
        binding.switchEnableBiometric.isEnabled = true
        binding.switchEnableBiometric.isChecked = enabledUsable

        binding.switchAppUnlock.isChecked = enabledUsable && SecurityCore.isBiometricAppUnlockEnabled()
        binding.switchSensitiveActions.isChecked = enabledUsable && SecurityCore.isBiometricSensitiveActionsEnabled()

        bindingUi = false

        setChildrenEnabled(enabledUsable)

        binding.btnReRegister.isEnabled = hasPin && (can == BiometricManager.BIOMETRIC_SUCCESS)

        renderTopCardStrict(hasPin, can, enabledUsable)
    }

    private fun biometricCanAuthenticate(): Int {
        val bm = BiometricManager.from(this)
        return bm.canAuthenticate(BIO_AUTHENTICATORS)
    }

    private fun renderTopCardStrict(hasPin: Boolean, can: Int, enabledUsable: Boolean) {
        val firstCard = findFirstCardRoot(binding.root) ?: binding.root

        val title: String
        val sub: String

        when {
            !hasPin -> {
                title = "Biometric Disabled"
                sub = "Set App PIN first to enable biometric"
            }
            can == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                title = "Biometric Disabled"
                sub = "Enroll fingerprint/face in your device settings"
            }
            can != BiometricManager.BIOMETRIC_SUCCESS -> {
                title = "Biometric Disabled"
                sub = "Biometric is not available on this device"
            }
            enabledUsable -> {
                val usingAppUnlock = SecurityCore.isBiometricAppUnlockEnabled()
                val usingSensitive = SecurityCore.isBiometricSensitiveActionsEnabled()

                title = "Biometric Enabled"
                sub = when {
                    usingAppUnlock && usingSensitive -> "Used for app unlock + sensitive actions"
                    usingAppUnlock -> "Used for app unlock"
                    usingSensitive -> "Used for sensitive actions"
                    else -> "Enabled (not configured for any action)"
                }
            }
            else -> {
                title = "Biometric Disabled"
                sub = "Turn on to use fingerprint/face unlock"
            }
        }

        setCardTitleSubtitle(firstCard, title, sub)
    }

    private fun setChildrenEnabled(enabled: Boolean) {
        binding.switchAppUnlock.isEnabled = enabled
        binding.switchSensitiveActions.isEnabled = enabled

        binding.switchAppUnlock.alpha = if (enabled) 1f else 0.45f
        binding.switchSensitiveActions.alpha = if (enabled) 1f else 0.45f

        if (!enabled) {
            bindingUi = true
            binding.switchAppUnlock.isChecked = false
            binding.switchSensitiveActions.isChecked = false
            bindingUi = false
        }
    }

    private fun promptBiometricEnable() {
        if (!SecurityCore.hasPin()) {
            toast("Set App PIN first")
            bindingUi = true
            binding.switchEnableBiometric.isChecked = false
            bindingUi = false
            setChildrenEnabled(false)
            return
        }

        val can = biometricCanAuthenticate()
        if (can != BiometricManager.BIOMETRIC_SUCCESS) {
            when (can) {
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                    toast("Enroll fingerprint/face in device settings")
                    openEnrollSettings()
                }
                else -> toast("Biometric not available on this device")
            }
            bindingUi = true
            binding.switchEnableBiometric.isChecked = false
            bindingUi = false
            setChildrenEnabled(false)
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {

                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    SecurityCore.setBiometricEnabled(true)
                    SecurityCore.setBiometricAppUnlockEnabled(true)
                    // keep sensitive off by default unless user turns it on
                    if (!SecurityCore.isBiometricSensitiveActionsEnabled()) {
                        SecurityCore.setBiometricSensitiveActionsEnabled(false)
                    }

                    bindingUi = true
                    binding.switchEnableBiometric.isChecked = true
                    binding.switchAppUnlock.isChecked = true
                    bindingUi = false

                    setChildrenEnabled(true)
                    bindState()
                    toast("Biometric enabled")
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    bindingUi = true
                    binding.switchEnableBiometric.isChecked = false
                    binding.switchAppUnlock.isChecked = false
                    binding.switchSensitiveActions.isChecked = false
                    bindingUi = false

                    SecurityCore.setBiometricEnabled(false)
                    SecurityCore.setBiometricAppUnlockEnabled(false)
                    SecurityCore.setBiometricSensitiveActionsEnabled(false)

                    setChildrenEnabled(false)
                    bindState()
                }

                override fun onAuthenticationFailed() {
                    // non-fatal, prompt stays open
                }
            }
        )

        // ✅ FIX: Negative button must be set (unless DEVICE_CREDENTIAL is allowed).
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Enable Biometric")
            .setSubtitle("Confirm with fingerprint/face to enable")
            .setAllowedAuthenticators(BIO_AUTHENTICATORS)
            .setNegativeButtonText("Cancel")
            .build()

        prompt.authenticate(info)
    }

    private fun openEnrollSettings() {
        runCatching {
            val i = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                    putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIO_AUTHENTICATORS)
                }
            } else {
                @Suppress("DEPRECATION")
                Intent(Settings.ACTION_SECURITY_SETTINGS)
            }
            startActivity(i)
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun findFirstCardRoot(root: View): View? {
        fun dfs(v: View): View? {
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

    private fun collectTextViews(root: View): List<TextView> {
        val out = ArrayList<TextView>()
        fun dfs(v: View) {
            if (v is TextView) out.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) dfs(v.getChildAt(i))
        }
        dfs(root)
        return out
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
