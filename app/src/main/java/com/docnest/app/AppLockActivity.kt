package com.docnest.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.docnest.app.databinding.ActivityAppLockBinding

class AppLockActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAppLockBinding

    private var biometricAutoPrompted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAppLockBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Prevent bypassing by back button when vault is locked
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                toast("Unlock to continue")
            }
        })

        // If no master password is set, don't finish silently.
        // Guide user to set one (otherwise Lock Vault feels broken).
        if (!SecurityCore.hasPin()) {
            toast("Set a master password to enable Vault Lock")
            startActivity(Intent(this, SecurityPasswordActivity::class.java))
            finish()
            return
        }

        binding.btnUnlock.setOnClickListener {
            val pwdChars = binding.etPassword.text?.toString()?.toCharArray() ?: charArrayOf()
            if (pwdChars.isEmpty()) {
                toast("Enter master password")
                return@setOnClickListener
            }

            val ok = try {
                SecurityCore.verifyPin(pwdChars)
            } finally {
                // Clear sensitive data
                pwdChars.fill('\u0000')
            }

            if (ok) {
                SecurityCore.markUnlocked("Master Password")
                finish()
            } else {
                toast("Wrong password")
            }
        }

        // Biometric visibility + click
        if (SecurityCore.isBiometricEnabled() && isBiometricAvailable()) {
            binding.btnUseBiometric.visibility = View.VISIBLE
            binding.btnUseBiometric.setOnClickListener { tryBiometric() }

            // Auto-prompt once
            if (!biometricAutoPrompted) {
                biometricAutoPrompted = true
                tryBiometric()
            }
        } else {
            binding.btnUseBiometric.visibility = View.GONE
        }
    }

    private fun isBiometricAvailable(): Boolean {
        val bm = BiometricManager.from(this)
        val can = bm.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        return can == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun tryBiometric() {
        if (!isBiometricAvailable()) {
            toast("Biometric not available")
            return
        }

        val executor = ContextCompat.getMainExecutor(this)

        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {

                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    SecurityCore.markUnlocked("Biometric")
                    finish()
                }

                override fun onAuthenticationFailed() {
                    toast("Biometric failed")
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // User cancelled / lockout etc. -> do nothing (stay on lock screen)
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock DocNest")
            .setSubtitle("Use biometric to access your vault")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()

        prompt.authenticate(info)
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
