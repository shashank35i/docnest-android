package com.docnest.app

import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.docnest.app.databinding.ActivitySecurityPasswordBinding

/**
 * Uses SAME layout: activity_security_password.xml
 * PIN-only (4-digit):
 * - If PIN not set: Create PIN flow (hides current field)
 * - If PIN set: Change PIN flow (requires current PIN)
 *
 * NOTE: With PIN-only + offline + privacy-first, there is no "forgot PIN" recovery
 * without weakening security. We provide optional "Reset app data" (clear vault).
 */
class SecurityPinActivity : LockedActivity() {

    private lateinit var binding: ActivitySecurityPasswordBinding
    private var lastClickAt = 0L
    private var hasPin = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivitySecurityPasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        // numeric pin behavior
        enforcePinInput(binding.etCurrentPassword)
        enforcePinInput(binding.etNewPassword)
        enforcePinInput(binding.etConfirmPassword)

        attachValidationWatchers()

        binding.etConfirmPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                handleSavePin()
                true
            } else false
        }

        binding.btnUpdatePassword.setOnClickListener {
            val now = SystemClock.elapsedRealtime()
            if (now - lastClickAt < 650) return@setOnClickListener
            lastClickAt = now
            handleSavePin()
        }
    }

    override fun onResume() {
        super.onResume()
        hasPin = SecurityCore.hasPin()
        renderMode()
    }

    private fun renderMode() {
        if (hasPin) {
            binding.toolbar.title = "Change App PIN"
            binding.btnUpdatePassword.text = "Update PIN"
        } else {
            binding.toolbar.title = "Create App PIN"
            binding.btnUpdatePassword.text = "Save PIN"
        }

        // Update labels (your layout labels have no ids, so we match text)
        setLabelText("Current Password *", "Current PIN *")
        setLabelText("New Password *", "New PIN *")
        setLabelText("Confirm New Password *", "Confirm PIN *")

        // Update the warning message inside Important card
        replaceAnyText(
            old = "Make sure to remember your new password. It cannot be recovered if forgotten.",
            new = "Make sure to remember your PIN. It cannot be recovered if forgotten."
        )

        binding.etCurrentPassword.hint = "Current PIN (4 digits)"
        binding.etNewPassword.hint = "New PIN (4 digits)"
        binding.etConfirmPassword.hint = "Confirm PIN"

        if (!hasPin) {
            hideCurrentFieldAndLabel()
            binding.etCurrentPassword.setText("")
        } else {
            showCurrentFieldAndLabel()
        }

        // clear
        binding.etNewPassword.setText("")
        binding.etConfirmPassword.setText("")
        if (hasPin) binding.etCurrentPassword.setText("")
    }

    private fun handleSavePin() {
        val newPin = binding.etNewPassword.text?.toString()?.trim().orEmpty()
        val confirm = binding.etConfirmPassword.text?.toString()?.trim().orEmpty()
        val current = binding.etCurrentPassword.text?.toString()?.trim().orEmpty()

        if (!isValidPin(newPin)) {
            binding.etNewPassword.error = "Enter 4-digit PIN"
            toast("Enter a 4-digit PIN")
            return
        }
        if (confirm != newPin) {
            binding.etConfirmPassword.error = "PINs do not match"
            toast("PINs do not match")
            return
        }

        if (!hasPin) {
            SecurityCore.setPin(newPin.toCharArray())
            SecurityCore.markUnlocked("PIN created")
            SecurityCore.addLog("PIN Created", "User created PIN", true)
            toast("PIN created successfully")
            finish()
            return
        }

        if (!isValidPin(current)) {
            binding.etCurrentPassword.error = "Enter current 4-digit PIN"
            toast("Enter current PIN")
            return
        }
        if (current == newPin) {
            binding.etNewPassword.error = "New PIN must be different"
            toast("Choose a different new PIN")
            return
        }

        val ok = SecurityCore.changePin(
            oldPin = current.toCharArray(),
            newPin = newPin.toCharArray()
        )

        if (ok) {
            SecurityCore.markUnlocked("PIN changed")
            SecurityCore.addLog("PIN Updated", "User changed PIN", true)
            toast("PIN updated successfully")
            finish()
        } else {
            binding.etCurrentPassword.error = "Wrong PIN"
            SecurityCore.addLog("PIN Update Failed", "Wrong current PIN", false)
            toast("Wrong current PIN")
            showNoRecoveryDialog()
        }
    }

    private fun showNoRecoveryDialog() {
        AlertDialog.Builder(this)
            .setTitle("Forgot PIN?")
            .setMessage("For privacy-first offline security, PIN cannot be recovered. If you forget it, you must clear app data to reset the vault.")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun hideCurrentFieldAndLabel() {
        binding.etCurrentPassword.visibility = View.GONE
        findTextViewByExactText(binding.root, "Current PIN *")?.visibility = View.GONE
        findTextViewByExactText(binding.root, "Current Password *")?.visibility = View.GONE
    }

    private fun showCurrentFieldAndLabel() {
        binding.etCurrentPassword.visibility = View.VISIBLE
        findTextViewByExactText(binding.root, "Current PIN *")?.visibility = View.VISIBLE
    }

    private fun enforcePinInput(et: android.widget.EditText) {
        et.keyListener = DigitsKeyListener.getInstance("0123456789")
        et.filters = arrayOf(InputFilter.LengthFilter(4))
        et.inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        et.maxLines = 1
    }

    private fun isValidPin(s: String): Boolean = s.length == 4 && s.all { it.isDigit() }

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

    private fun setLabelText(old: String, new: String) {
        findTextViewByExactText(binding.root, old)?.text = new
        findTextViewByExactText(binding.root, new)?.text = new
    }

    private fun replaceAnyText(old: String, new: String) {
        findTextViewByExactText(binding.root, old)?.text = new
    }

    private fun findTextViewByExactText(root: View, text: String): TextView? {
        fun dfs(v: View): TextView? {
            if (v is TextView && v.text?.toString() == text) return v
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) {
                    val r = dfs(v.getChildAt(i))
                    if (r != null) return r
                }
            }
            return null
        }
        return dfs(root)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
