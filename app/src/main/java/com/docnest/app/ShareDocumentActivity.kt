package com.docnest.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityShareDocumentBinding
import org.json.JSONObject

class ShareDocumentActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DOC_ID = "DOC_ID"
        const val EXTRA_TITLE = "TITLE"
        const val EXTRA_FILE_URI = "FILE_URI"
        const val EXTRA_PAYLOAD_JSON = "PAYLOAD_JSON"
    }

    private lateinit var binding: ActivityShareDocumentBinding

    private var fileUri: Uri? = null
    private var docId: String? = null
    private var title: String = "Document"

    private var isTimedFlow = false

    private var restrictScreenshots = true
    private var passwordProtection = true
    private var oneTimeView = false

    private var lastExpiresAt: Long? = null

    private val permissionsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode != RESULT_OK || res.data == null) return@registerForActivityResult

            val data = res.data!!
            restrictScreenshots =
                data.getBooleanExtra(SharePermissionsActivity.EXTRA_RESTRICT_SCREENSHOTS, true)
            passwordProtection =
                data.getBooleanExtra(SharePermissionsActivity.EXTRA_PASSWORD_PROTECTION, true)
            oneTimeView =
                data.getBooleanExtra(SharePermissionsActivity.EXTRA_ONE_TIME_VIEW, false)

            if (isTimedFlow) {
                durationLauncher.launch(Intent(this, SetDurationActivity::class.java))
            } else {
                continueShareFlow(expiresAtMillis = null)
            }
        }

    private val durationLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode != RESULT_OK || res.data == null) return@registerForActivityResult
            val expiresAt =
                res.data!!.getLongExtra(SetDurationActivity.EXTRA_EXPIRES_AT_MILLIS, -1L)
            continueShareFlow(expiresAtMillis = if (expiresAt > 0L) expiresAt else null)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityShareDocumentBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }

        docId = intent.getStringExtra(EXTRA_DOC_ID)
        title = intent.getStringExtra(EXTRA_TITLE) ?: title

        val uriStr = intent.getStringExtra(EXTRA_FILE_URI)
            ?: intent.getStringExtra("SAVED_URI")
            ?: intent.getStringExtra("uri")
        fileUri = uriStr?.let { runCatching { Uri.parse(it) }.getOrNull() }

        // ✅ Make both cards fully clickable even if children steal clicks
        forceCardClickable(binding.cardQr) {
            val uri = fileUri ?: return@forceCardClickable toast(getString(R.string.no_file_to_share))
            isTimedFlow = false
            permissionsLauncher.launch(Intent(this, SharePermissionsActivity::class.java))
        }

        forceCardClickable(binding.cardTimed) {
            val uri = fileUri ?: return@forceCardClickable toast(getString(R.string.no_file_to_share))
            isTimedFlow = true
            permissionsLauncher.launch(Intent(this, SharePermissionsActivity::class.java))
        }
    }

    /**
     * Fixes the exact issue you have:
     * - Child views inside MaterialCardView are clickable/focusable and steal touch
     * - We forward clicks from ALL descendants to the card action
     */
    private fun forceCardClickable(card: View, action: () -> Unit) {
        // parent click
        card.isClickable = true
        card.isFocusable = true
        card.setOnClickListener { action() }

        // forward from children too (this fixes your cardQr)
        forwardClicksToParent(card, card, action)
    }

    private fun forwardClicksToParent(root: View, parentCard: View, action: () -> Unit) {
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)

                // If it is clickable/focusable, it may consume clicks -> forward it
                child.setOnClickListener { parentCard.performClick() }
                child.isClickable = true
                child.isFocusable = true

                // recurse
                forwardClicksToParent(child, parentCard, action)
            }
        } else {
            // leaf view: forward click as well
            root.setOnClickListener { parentCard.performClick() }
            root.isClickable = true
            root.isFocusable = true
        }
    }

    private fun continueShareFlow(expiresAtMillis: Long?) {
        val uri = fileUri ?: return
        lastExpiresAt = expiresAtMillis

        // If password protection is enabled, collect custom password before success screen
        if (passwordProtection) {
            val durationMinutes = expiresAtMillis?.let { millis ->
                val remaining = millis - System.currentTimeMillis()
                (remaining / 60000L).toInt().coerceAtLeast(1)
            } ?: 0

            startActivity(Intent(this, SharePasswordActivity::class.java).apply {
                putExtra(SharePasswordActivity.EXTRA_DOC_ID, docId)
                putExtra(SharePasswordActivity.EXTRA_FILE_URI, uri.toString())
                putExtra(SharePasswordActivity.EXTRA_TITLE, title)
                putExtra(SharePasswordActivity.EXTRA_DURATION_MINUTES, durationMinutes)
                putExtra(SharePasswordActivity.EXTRA_EXPIRES_AT_MILLIS, expiresAtMillis ?: -1L)
                putExtra(SharePasswordActivity.EXTRA_RESTRICT_SCREENSHOTS, restrictScreenshots)
                putExtra(SharePasswordActivity.EXTRA_ONE_TIME_VIEW, oneTimeView)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            return
        }

        val payloadJson = JSONObject().apply {
            put("docId", docId ?: "")
            put("title", title)
            put("expiresAt", expiresAtMillis ?: JSONObject.NULL)

            // share controls
            put("restrictScreenshots", restrictScreenshots)
            put("passwordProtection", passwordProtection)
            put("oneTimeView", oneTimeView)

            put("v", 2)
        }.toString()

        ShareSession.save(this, payloadJson)

        startActivity(Intent(this, ShareSuccessActivity::class.java).apply {
            putExtra(EXTRA_DOC_ID, docId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_FILE_URI, uri.toString())
            putExtra(EXTRA_PAYLOAD_JSON, payloadJson)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
