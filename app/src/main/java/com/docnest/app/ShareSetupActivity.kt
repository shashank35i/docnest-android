package com.docnest.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityShareSetupBinding

class ShareSetupActivity : AppCompatActivity(), ShareDurationBottomSheet.ShareDurationListener {

    companion object {
        const val EXTRA_DOC_ID = "DOC_ID"
        const val EXTRA_TITLE = "TITLE"
        const val EXTRA_FILE_URI = "FILE_URI"
        const val EXTRA_DURATION_MINUTES = "DURATION_MINUTES"
    }

    private lateinit var binding: ActivityShareSetupBinding

    private var docId: String? = null
    private var fileUri: Uri? = null
    private var title: String = "Document"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityShareSetupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        docId = intent.getStringExtra(EXTRA_DOC_ID)
        title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "Document"
        fileUri = intent.getStringExtra(EXTRA_FILE_URI)?.let { runCatching { Uri.parse(it) }.getOrNull() }

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        binding.btnContinue.setOnClickListener {
            if (fileUri == null) {
                Toast.makeText(this, getString(R.string.no_file_to_share), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val sheet = ShareDurationBottomSheet()
            sheet.listener = this
            sheet.show(supportFragmentManager, ShareDurationBottomSheet.TAG)
        }
    }

    override fun onDurationSelected(duration: ShareDurationBottomSheet.Duration) {
        val minutes = when (duration) {
            ShareDurationBottomSheet.Duration.HOUR_1 -> 60
            ShareDurationBottomSheet.Duration.DAY_1 -> 24 * 60
            ShareDurationBottomSheet.Duration.WEEK_1 -> 7 * 24 * 60
            ShareDurationBottomSheet.Duration.NEVER -> 0
        }

        val u = fileUri
        if (u == null) {
            Toast.makeText(this, getString(R.string.no_file_to_share), Toast.LENGTH_SHORT).show()
            return
        }

        val i = Intent(this, SharePasswordActivity::class.java).apply {
            putExtra(SharePasswordActivity.EXTRA_DOC_ID, docId)
            putExtra(SharePasswordActivity.EXTRA_FILE_URI, u.toString())
            putExtra(SharePasswordActivity.EXTRA_TITLE, title)
            putExtra(SharePasswordActivity.EXTRA_DURATION_MINUTES, minutes)
        }
        startActivity(i)
    }
}
