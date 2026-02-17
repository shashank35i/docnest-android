package com.docnest.app

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class ImportSharedFileActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uri: Uri? = intent?.getParcelableExtra(android.content.Intent.EXTRA_STREAM)
        if (uri == null) {
            toast(getString(R.string.no_file_to_share))
            finish(); return
        }

        val payload = ShareSession.load(this)
        if (payload.isNullOrBlank()) {
            toast(getString(R.string.share_scan_qr_first))
            finish(); return
        }

        val obj = runCatching { JSONObject(payload) }.getOrNull()
        val expiresAt = obj?.opt("expiresAt")

        val isExpired = (expiresAt != null && expiresAt != JSONObject.NULL &&
                runCatching { (expiresAt as Number).toLong() }.getOrNull()?.let { it < System.currentTimeMillis() } == true)

        if (isExpired) {
            startActivity(android.content.Intent(this, ShareExpiredActivity::class.java))
            finish(); return
        }

        // Save received file as a “new document”
        val details = OcrDetails(
            productName = obj?.optString("title", "Shared Document"),
            purchaseDate = null,
            warrantyMonths = null,
            warrantyExpiry = null,
            totalAmount = null,
            seller = null,
            invoiceOrSerial = null,
            rawText = "Shared via QR + Bluetooth",
            confidence = emptyMap()
        )

        val res = DocumentStore.saveOcrDocument(this, uri, details)

        toast(getString(R.string.import_success))
        startActivity(android.content.Intent(this, DocumentsSecureViewActivity::class.java).apply {
            putExtra("DOC_ID", res.docId)
        })
        finish()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
