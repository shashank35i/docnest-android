package com.docnest.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivitySharePasswordBinding
import org.json.JSONObject

class SharePasswordActivity : AppCompatActivity() {

    companion object {
        // Use SAME key names across all share screens (string keys must match)
        const val EXTRA_DOC_ID = "DOC_ID"
        const val EXTRA_TITLE = "TITLE"
        const val EXTRA_FILE_URI = "FILE_URI"
        const val EXTRA_DURATION_MINUTES = "DURATION_MINUTES"
        const val EXTRA_PASSWORD = "PASSWORD"
        const val EXTRA_PASSWORD_HASH = "PASSWORD_HASH"
        const val EXTRA_PASSWORD_SALT = "PASSWORD_SALT"
        const val EXTRA_EXPIRES_AT_MILLIS = "EXPIRES_AT_MILLIS"
        const val EXTRA_RESTRICT_SCREENSHOTS = "RESTRICT_SCREENSHOTS"
        const val EXTRA_ONE_TIME_VIEW = "ONE_TIME_VIEW"
        const val EXTRA_PAYLOAD_JSON = "PAYLOAD_JSON"
    }

    private lateinit var binding: ActivitySharePasswordBinding

    private var docId: String? = null
    private var fileUri: Uri? = null
    private var title: String = "Document"
    private var durationMinutes: Int = 0
    private var expiresAtMillis: Long? = null
    private var restrictScreenshots: Boolean = true
    private var oneTimeView: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySharePasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Read extras (from Share setup flow)
        docId = intent.getStringExtra(EXTRA_DOC_ID)
        title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "Document"
        durationMinutes = intent.getIntExtra(EXTRA_DURATION_MINUTES, 0)
        fileUri = intent.getStringExtra(EXTRA_FILE_URI)?.let { runCatching { Uri.parse(it) }.getOrNull() }
        expiresAtMillis = intent.getLongExtra(EXTRA_EXPIRES_AT_MILLIS, -1L).takeIf { it > 0L }
        restrictScreenshots =
            intent.getBooleanExtra(EXTRA_RESTRICT_SCREENSHOTS, true)
        oneTimeView =
            intent.getBooleanExtra(EXTRA_ONE_TIME_VIEW, false)

        // Compatibility: if expiresAt not provided but duration is, compute approximate expiry
        if (expiresAtMillis == null && durationMinutes > 0) {
            expiresAtMillis = System.currentTimeMillis() + durationMinutes.toLong() * 60L * 1000L
        }

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        binding.btnCreate.setOnClickListener {
            val pwd = binding.etPassword.text?.toString()?.trim().orEmpty()
            val confirm = binding.etConfirmPassword.text?.toString()?.trim().orEmpty()

            // Clear previous errors
            binding.tilPassword.error = null
            binding.tilConfirmPassword.error = null

            when {
                pwd.isBlank() -> {
                    binding.tilPassword.error = "Required"
                    return@setOnClickListener
                }
                pwd.length != 6 || !pwd.all { it.isDigit() } -> {
                    binding.tilPassword.error = "Enter 6-digit PIN"
                    return@setOnClickListener
                }
                confirm.isBlank() -> {
                    binding.tilConfirmPassword.error = "Required"
                    return@setOnClickListener
                }
                pwd != confirm -> {
                    binding.tilConfirmPassword.error = "Passwords do not match"
                    return@setOnClickListener
                }
            }

            val u = fileUri
            if (u == null) {
                Toast.makeText(this, "File not available to share", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Convert duration minutes -> expiresAt millis (nullable)
            val computedExpiresAt: Long? = if (durationMinutes > 0) {
                System.currentTimeMillis() + durationMinutes.toLong() * 60L * 1000L
            } else null

            val finalExpiresAt = computedExpiresAt ?: this.expiresAtMillis

            val hashPack = SharePinCrypto.hashPin(pwd)

            // Build payload that QR encodes (ShareSuccessActivity will show QR)
            val payloadJson = JSONObject().apply {
                put("docId", docId ?: "")
                put("title", title)
                put("expiresAt", finalExpiresAt ?: JSONObject.NULL)

                put("restrictScreenshots", restrictScreenshots)
                put("passwordProtection", true)
                put("oneTimeView", oneTimeView)

                put("pinAlgo", hashPack.algo)
                put("pinSaltB64", hashPack.saltB64)
                put("pinHashB64", hashPack.hashB64)
                put("v", 3)
            }.toString()

            ShareSession.save(this, payloadJson)

            val i = Intent(this, ShareSuccessActivity::class.java).apply {
                putExtra(EXTRA_DOC_ID, docId)
                putExtra(EXTRA_FILE_URI, u.toString())
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_DURATION_MINUTES, durationMinutes)
                putExtra(EXTRA_PASSWORD, pwd)
                putExtra(EXTRA_PASSWORD_HASH, hashPack.hashB64)
                putExtra(EXTRA_PASSWORD_SALT, hashPack.saltB64)
                putExtra(EXTRA_EXPIRES_AT_MILLIS, finalExpiresAt ?: -1L)
                putExtra(EXTRA_RESTRICT_SCREENSHOTS, restrictScreenshots)
                putExtra(EXTRA_ONE_TIME_VIEW, oneTimeView)
                putExtra(EXTRA_PAYLOAD_JSON, payloadJson)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(i)
            finish()
        }
    }
}
