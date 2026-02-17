package com.docnest.app

import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivitySecurityPasswordBinding

class SecurityPasswordActivity : LockedActivity() {

    private lateinit var binding: ActivitySecurityPasswordBinding
    private var lastClickAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivitySecurityPasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        // If first-time, current password is not required
        val hasExisting = SecurityCore.hasPin()
        if (!hasExisting) {
            binding.etCurrentPassword.hint = "Set Master Password (First time)"
        }

        attachValidationWatchers()

        binding.etConfirmPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                handleUpdatePassword()
                true
            } else false
        }

        binding.btnUpdatePassword.setOnClickListener {
            // Debounce double taps
            val now = SystemClock.elapsedRealtime()
            if (now - lastClickAt < 700) return@setOnClickListener
            lastClickAt = now

            handleUpdatePassword()
        }

        SecurityCore.addLog("Opened Change Password", "User opened password screen", true)
    }

    private fun attachValidationWatchers() {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                binding.etCurrentPassword.error = null
                binding.etNewPassword.error = null
                binding.etConfirmPassword.error = null
            }
            override fun afterTextChanged(s: Editable?) {}
        }

        binding.etCurrentPassword.addTextChangedListener(watcher)
        binding.etNewPassword.addTextChangedListener(watcher)
        binding.etConfirmPassword.addTextChangedListener(watcher)
    }

    private fun handleUpdatePassword() {
        val hasExisting = SecurityCore.hasPin()

        val currentStr = binding.etCurrentPassword.text?.toString()?.trim().orEmpty()
        val newStr = binding.etNewPassword.text?.toString()?.trim().orEmpty()
        val confirmStr = binding.etConfirmPassword.text?.toString()?.trim().orEmpty()

        // ---------------- Validations (PIN-only: 4 digits) ----------------

        fun isValidPin(s: String) = s.length == 4 && s.all { it.isDigit() }

        if (hasExisting && !isValidPin(currentStr)) {
            binding.etCurrentPassword.error = "Enter current 4-digit PIN"
            toast("Enter current PIN")
            return
        }

        if (!isValidPin(newStr)) {
            binding.etNewPassword.error = "Enter 4-digit PIN"
            toast("Enter a 4-digit PIN")
            return
        }

        if (!isValidPin(confirmStr)) {
            binding.etConfirmPassword.error = "Confirm 4-digit PIN"
            toast("Confirm your PIN")
            return
        }

        if (newStr != confirmStr) {
            binding.etConfirmPassword.error = "PINs do not match"
            toast("PINs do not match")
            return
        }

        if (hasExisting && currentStr == newStr) {
            binding.etNewPassword.error = "New PIN must be different"
            toast("Choose a different new PIN")
            return
        }

        // ---------------- Secure update logic ----------------

        if (!hasExisting) {
            // First-time PIN setup
            SecurityCore.setPin(newStr.toCharArray())
            SecurityCore.markUnlocked("PIN Set")
            SecurityCore.addLog("PIN Set", "App PIN created", true)

            clearFields()
            toast("PIN created successfully")
            finish()
            return
        }

        // Change PIN (requires current PIN)
        val ok = SecurityCore.changePin(
            oldPin = currentStr.toCharArray(),
            newPin = newStr.toCharArray()
        )

        if (ok) {
            SecurityCore.markUnlocked("PIN Changed")
            SecurityCore.addLog("PIN Updated", "App PIN changed", true)

            clearFields()
            toast("PIN updated successfully")
            finish()
        } else {
            binding.etCurrentPassword.error = "Wrong PIN"
            SecurityCore.addLog("PIN Update Failed", "Wrong current PIN", false)
            toast("Wrong current PIN")
        }
    }

    private fun clearFields() {
        binding.etCurrentPassword.setText("")
        binding.etNewPassword.setText("")
        binding.etConfirmPassword.setText("")
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
