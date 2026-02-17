package com.docnest.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.docnest.app.databinding.ActivityVaultUnlockBinding
import kotlin.concurrent.thread

class VaultUnlockActivity : LockedActivity() {

    companion object {
        const val EXTRA_ROUTE_TO_MAIN = "route_to_main"
        private const val PIN_LEN = 4
    }

    private lateinit var binding: ActivityVaultUnlockBinding

    private val pin = StringBuilder(PIN_LEN)

    private var autoPrompted = false

    private val routeToMain: Boolean by lazy(LazyThreadSafetyMode.NONE) {
        intent?.getBooleanExtra(EXTRA_ROUTE_TO_MAIN, false) == true
    }

    // Lazy prompt (do NOT create during launch)
    private var biometricPrompt: BiometricPrompt? = null
    private var promptInfo: BiometricPrompt.PromptInfo? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ✅ 1) Render UI ASAP (fast open)
        binding = ActivityVaultUnlockBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // ✅ Back closes app if still locked (no loop)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (SecurityCore.isLockedNow()) {
                        if (Build.VERSION.SDK_INT >= 21) finishAndRemoveTask() else finishAffinity()
                    } else finish()
                }
            }
        )

        wireKeypad()
        updateDots(animated = false)

        // ✅ 2) Instant “best guess” visibility (NO device calls)
        // If user disabled biometric in app settings, hide immediately.
        // We will refine it after background check.
        applyBiometricVisibilityFastGuess()

        // ✅ 3) Do heavy stuff AFTER first frame + off main thread
        binding.root.post {
            fastWarmupAndDecideBiometric(savedInstanceState)
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-evaluate after returning from settings / biometric enrollment
        binding.root.post { fastWarmupAndDecideBiometric(null) }
    }

    override fun onPause() {
        super.onPause()
        if (pin.isNotEmpty()) {
            pin.clear()
            updateDots(animated = false)
        }
    }

    /**
     * Shows/hides biometric button instantly WITHOUT calling canAuthenticate().
     * This keeps launch extremely fast.
     */
    private fun applyBiometricVisibilityFastGuess() {
        val wantsBio =
            SecurityCore.isBiometricEnabled() &&
                    SecurityCore.isBiometricAppUnlockEnabled()

        binding.btnBio.visibility = if (wantsBio) View.VISIBLE else View.INVISIBLE
        binding.btnBio.isEnabled = false // enabled only after real device check
    }

    /**
     * Warm-up does NOT block UI.
     * - SecurityCore.init() runs on background thread
     * - canAuthenticate() runs after that and updates UI on main thread
     */
    private fun fastWarmupAndDecideBiometric(savedInstanceState: Bundle?) {
        // If PIN missing, redirect quickly (no background needed)
        // NOTE: This assumes hasPin() is cheap (SharedPreferences).
        if (!SecurityCore.hasPin()) {
            Toast.makeText(this, "Create your App PIN to secure the vault", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, SecurityPinActivity::class.java))
            finish()
            return
        }

        val wantsBio =
            SecurityCore.isBiometricEnabled() &&
                    SecurityCore.isBiometricAppUnlockEnabled()

        if (!wantsBio) {
            binding.btnBio.visibility = View.INVISIBLE
            binding.btnBio.isEnabled = false
            return
        }

        // Run heavy init + biometric availability check in background
        thread(start = true) {
            runCatching { SecurityCore.init(applicationContext) }

            val ready = canUseBiometricNowSafe()

            runOnUiThread {
                binding.btnBio.visibility = if (ready) View.VISIBLE else View.INVISIBLE
                binding.btnBio.isEnabled = ready

                // ✅ Auto prompt (only if actually ready)
                if (ready && savedInstanceState == null && !autoPrompted) {
                    autoPrompted = true
                    showBiometricPrompt()
                }
            }
        }
    }

    private fun wireKeypad() {
        fun pressDigit(d: Char) {
            if (pin.length >= PIN_LEN) return
            pin.append(d)
            hapticTap()
            updateDots(animated = true)

            if (pin.length == PIN_LEN) {
                // ✅ No delay = faster unlock feel
                verifyPin()
            }
        }

        binding.btn0.setOnClickListener { pressDigit('0') }
        binding.btn1.setOnClickListener { pressDigit('1') }
        binding.btn2.setOnClickListener { pressDigit('2') }
        binding.btn3.setOnClickListener { pressDigit('3') }
        binding.btn4.setOnClickListener { pressDigit('4') }
        binding.btn5.setOnClickListener { pressDigit('5') }
        binding.btn6.setOnClickListener { pressDigit('6') }
        binding.btn7.setOnClickListener { pressDigit('7') }
        binding.btn8.setOnClickListener { pressDigit('8') }
        binding.btn9.setOnClickListener { pressDigit('9') }

        binding.btnBackspace.setOnClickListener {
            if (pin.isNotEmpty()) {
                pin.deleteCharAt(pin.length - 1)
                hapticTap()
                updateDots(animated = true)
            } else hapticReject()
        }

        binding.btnBio.setOnClickListener {
            if (binding.btnBio.isEnabled) showBiometricPrompt() else hapticReject()
        }
    }

    private fun verifyPin() {
        val entered = pin.toString().toCharArray()
        val ok = SecurityCore.verifyPin(entered)

        if (ok) {
            SecurityCore.markUnlocked("PIN unlock")
            routeAfterUnlock()
        } else {
            SecurityCore.addLog("Unlock Failed", "Wrong PIN", false)
            hapticError()
            shakePinCard()
            pin.clear()
            updateDots(animated = false)
            toast("Wrong PIN")
        }
    }

    private fun routeAfterUnlock() {
        if (routeToMain) {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            )
        }
        finish()
        overridePendingTransition(0, 0)
    }

    private fun updateDots(animated: Boolean) {
        val dots = listOf(binding.dot1, binding.dot2, binding.dot3, binding.dot4)

        for (i in dots.indices) {
            val filled = i < pin.length
            val bg = if (filled) R.drawable.bg_pin_dot_filled else R.drawable.bg_pin_dot_empty
            dots[i].setBackgroundResource(bg)

            if (animated) {
                dots[i].animate().cancel()
                dots[i].scaleX = 1f
                dots[i].scaleY = 1f
                if (filled) {
                    dots[i].animate()
                        .scaleX(1.12f)
                        .scaleY(1.12f)
                        .setDuration(55) // faster
                        .setInterpolator(AccelerateDecelerateInterpolator())
                        .withEndAction {
                            dots[i].animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(70) // faster
                                .setInterpolator(AccelerateDecelerateInterpolator())
                                .start()
                        }
                        .start()
                }
            }
        }
    }

    private fun shakePinCard() {
        val v = binding.cardPin
        v.animate().cancel()
        v.translationX = 0f

        val d = 38L // faster shake
        v.animate().translationX(14f).setDuration(d).withEndAction {
            v.animate().translationX(-14f).setDuration(d).withEndAction {
                v.animate().translationX(9f).setDuration(d).withEndAction {
                    v.animate().translationX(-9f).setDuration(d).withEndAction {
                        v.animate().translationX(0f).setDuration(d).start()
                    }.start()
                }.start()
            }.start()
        }.start()
    }

    /**
     * Device check (safe).
     * Runs on background thread in our flow.
     */
    private fun canUseBiometricNowSafe(): Boolean {
        return runCatching {
            val bm = BiometricManager.from(this)
            val can = bm.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            can == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrElse { false }
    }

    private fun ensureBiometricPrompt() {
        if (biometricPrompt != null && promptInfo != null) return

        val executor = ContextCompat.getMainExecutor(this)
        biometricPrompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    SecurityCore.markUnlocked("Biometric unlock")
                    routeAfterUnlock()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // silent fallback to PIN
                }

                override fun onAuthenticationFailed() {
                    hapticReject()
                    toast("Biometric failed")
                }
            }
        )

        promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock DocNest")
            .setSubtitle("Confirm to continue")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
    }

    private fun showBiometricPrompt() {
        ensureBiometricPrompt()
        val p = biometricPrompt ?: return
        val info = promptInfo ?: return
        p.authenticate(info)
    }

    private fun hapticTap() = binding.root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    private fun hapticReject() = binding.root.performHapticFeedback(HapticFeedbackConstants.REJECT)
    private fun hapticError() = binding.root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
