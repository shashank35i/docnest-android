package com.docnest.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityOcrSuccessBinding

class OcrSuccessActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOcrSuccessBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOcrSuccessBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val docId = intent.getStringExtra("DOC_ID")
        val title = intent.getStringExtra("DOC_TITLE") ?: "Scanned Document"
        val subtitle = intent.getStringExtra("DOC_SUBTITLE") ?: "Saved"
        val reminderText = intent.getStringExtra("REMINDER_TEXT")
        val reminderCount = intent.getIntExtra("REMINDER_COUNT", 0)

        binding.tvDocName.text = title
        binding.tvDocDetails.text = subtitle

        // ✅ Make reminder section dynamic (hide if none)
        if (reminderCount <= 0 || reminderText.isNullOrBlank() || reminderText == "No reminders created") {
            binding.ivReminderIcon.visibility = View.GONE
            binding.tvReminderText.visibility = View.GONE
        } else {
            binding.ivReminderIcon.visibility = View.VISIBLE
            binding.tvReminderText.visibility = View.VISIBLE
            binding.tvReminderText.text = reminderText
        }

        binding.btnViewDocument.setOnClickListener {
            val i = Intent(this, DocumentsSecureViewActivity::class.java).apply {
                if (!docId.isNullOrBlank()) putExtra("DOC_ID", docId)
                intent.getStringExtra("SAVED_URI")?.let { putExtra("SAVED_URI", it) }
                intent.getStringExtra("OCR_DETAILS_JSON")?.let { putExtra("OCR_DETAILS_JSON", it) }
            }
            startActivity(i)
        }

        binding.btnScanAnother.setOnClickListener {
            val intent = Intent(this, OcrScanActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
            startActivity(intent)
            finish()
        }

        binding.btnGoHome.setOnClickListener {
            val intent = Intent(this, MainActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            startActivity(intent)
            finish()
        }
    }
}
