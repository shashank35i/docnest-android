package com.docnest.app

import android.app.DatePickerDialog
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.docnest.app.databinding.ActivityEditDocumentBinding
import com.docnest.app.databinding.ItemCategoryChipBinding
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale

class EditDocumentActivity : AppCompatActivity() {

    companion object {
        // existing (pending flow)
        const val EXTRA_PENDING_ID = "EXTRA_PENDING_ID"
        // ✅ new (saved-doc flow from viewer)
        const val EXTRA_DOC_ID = "EXTRA_DOC_ID"
    }

    private lateinit var binding: ActivityEditDocumentBinding

    private var pendingId: String? = null
    private var docId: String? = null

    private var selectedCategory: String? = null
    private var selectedChip: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEditDocumentBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }

        pendingId = intent.getStringExtra(EXTRA_PENDING_ID)
        docId = intent.getStringExtra(EXTRA_DOC_ID)

        setupPreview()
        setupChips()
        setupDatePicker()

        binding.btnCancel.setOnClickListener { finish() }
        binding.btnSave.setOnClickListener { onSave() }
    }

    private fun setupPreview() {
        // 1) Pending flow
        val pid = pendingId
        if (!pid.isNullOrBlank()) {
            val p = DocumentStore.getPending(this, pid)
            if (p == null) {
                toast("Unable to load document")
                finish()
                return
            }
            bindPreview(
                mimeType = p.mimeType,
                originalName = p.originalName,
                fileUri = p.fileUri
            )
            if (binding.etDocName.text.isNullOrBlank()) {
                val base = DocumentStore.safeBaseName(p.originalName ?: "Document")
                binding.etDocName.setText(base)
            }
            return
        }

        // 2) Saved-doc flow (from viewer)
        val id = docId
        if (id.isNullOrBlank()) {
            toast("Missing document")
            finish()
            return
        }

        val meta = readMetaFile(id)
        val uri = resolveFileUriForDocId(id)

        val title = meta?.optString("title", "")?.trim().orEmpty()
        val cat = meta?.optString("category", "")?.trim().orEmpty()
        val expiry = meta?.optString("expiryDate", "")?.trim().orEmpty()
        val notes = meta?.optString("notes", "")?.trim().orEmpty()

        if (title.isNotBlank() && binding.etDocName.text.isNullOrBlank()) {
            binding.etDocName.setText(title)
        }
        if (notes.isNotBlank() && binding.etNotes.text.isNullOrBlank()) {
            binding.etNotes.setText(notes)
        }
        if (expiry.isNotBlank()) {
            binding.tvExpiryDate.text = expiry
            binding.tvExpiryHint.isVisible = false
        }

        // set selectedCategory from meta (after chips are built we will click)
        selectedCategory = cat.takeIf { it.isNotBlank() }

        // Bind preview using uri (if available)
        val mime = if (uri != null) (contentResolver.getType(uri) ?: guessMimeFromUri(uri)) else "application/octet-stream"
        val originalName = meta?.optString("originalName", "Document") ?: "Document"
        bindPreview(mime, originalName, uri)
    }

    private fun bindPreview(mimeType: String?, originalName: String?, fileUri: Uri?) {
        val mime = (mimeType ?: "").lowercase(Locale.US)
        val name = originalName ?: "Document"

        binding.tvFileName.text = name
        binding.tvFileType.text = when {
            mime.contains("pdf") -> "PDF"
            mime.contains("png") -> "PNG"
            mime.contains("webp") -> "WEBP"
            mime.contains("jpg") || mime.contains("jpeg") -> "JPG"
            mime.startsWith("image/") -> "IMAGE"
            else -> "FILE"
        }

        if (mime.contains("pdf")) {
            binding.ivPreview.setImageResource(R.drawable.ic_pdf)
            binding.ivPreview.scaleType = ImageView.ScaleType.FIT_CENTER
            binding.ivPreview.setPadding(dp(10), dp(10), dp(10), dp(10))
        } else if (fileUri != null) {
            binding.ivPreview.setPadding(0, 0, 0, 0)
            binding.ivPreview.scaleType = ImageView.ScaleType.FIT_CENTER
            setImageSafe(binding.ivPreview, fileUri)
        } else {
            binding.ivPreview.setImageResource(R.drawable.ic_file)
            binding.ivPreview.scaleType = ImageView.ScaleType.FIT_CENTER
            binding.ivPreview.setPadding(dp(10), dp(10), dp(10), dp(10))
        }
    }

    private fun setImageSafe(iv: ImageView, uri: Uri) {
        try {
            iv.setImageURI(null)
            iv.setImageURI(uri)
        } catch (_: Exception) {
            iv.setImageResource(R.drawable.ic_image)
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            iv.setPadding(dp(10), dp(10), dp(10), dp(10))
        }
    }

    private fun setupChips() {
        setupChip(binding.chipId, R.drawable.ic_idcard, "ID", "ID")
        setupChip(binding.chipCert, R.drawable.ic_certificate, "Certificate", "CERT")
        setupChip(binding.chipBill, R.drawable.ic_bill, "Bill", "BILL")
        setupChip(binding.chipFinance, R.drawable.ic_finance, "Finance", "FINANCE")
        setupChip(binding.chipOther, R.drawable.ic_other, "Other", "OTHER")

        // ✅ If opened for saved-doc, select its category; else default Bill
        when ((selectedCategory ?: "").uppercase(Locale.US)) {
            "ID" -> binding.chipId.root.performClick()
            "CERT", "CERTIFICATE" -> binding.chipCert.root.performClick()
            "BILL", "BILLS" -> binding.chipBill.root.performClick()
            "FINANCE" -> binding.chipFinance.root.performClick()
            "OTHER" -> binding.chipOther.root.performClick()
            else -> binding.chipBill.root.performClick()
        }
    }

    private fun setupChip(
        chip: ItemCategoryChipBinding,
        iconRes: Int,
        label: String,
        categoryValue: String
    ) {
        chip.ivChipIcon.setImageResource(iconRes)
        chip.tvChipLabel.text = label

        chip.root.setOnClickListener {
            selectedChip?.setBackgroundResource(R.drawable.bg_chip_unselected)
            chip.root.setBackgroundResource(R.drawable.bg_chip_selected)
            selectedChip = chip.root
            selectedCategory = categoryValue
        }
    }

    private fun setupDatePicker() {
        binding.tvExpiryDate.setOnClickListener {
            val calendar = Calendar.getInstance()

            DatePickerDialog(
                this,
                { _, year, month, day ->
                    val formatted = String.format(
                        Locale.US,
                        "%04d-%02d-%02d",
                        year,
                        month + 1,
                        day
                    )
                    binding.tvExpiryDate.text = formatted
                    binding.tvExpiryHint.isVisible = false
                },
                calendar.get(Calendar.YEAR),
                calendar.get(Calendar.MONTH),
                calendar.get(Calendar.DAY_OF_MONTH)
            ).show()
        }
    }

    private fun onSave() {
        val title = binding.etDocName.text?.toString()?.trim().orEmpty()
        if (title.length < 2) {
            toast("Enter a valid document name")
            return
        }

        val expiry = binding.tvExpiryDate.text?.toString()?.trim().orEmpty()
        if (!expiry.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) {
            binding.tvExpiryHint.isVisible = true
            toast("Select expiry date")
            return
        }

        val notes = binding.etNotes.text?.toString()?.trim().orEmpty()
        val cat = selectedCategory ?: "OTHER"

        // 1) Pending commit flow
        val pid = pendingId
        if (!pid.isNullOrBlank()) {
            try {
                DocumentStore.commitPending(
                    context = this,
                    pendingId = pid,
                    title = title,
                    category = cat,
                    expiryDateIso = expiry,
                    notes = notes
                )
                setResult(RESULT_OK)
                toast("Saved")
                finish()
            } catch (e: Exception) {
                toast(e.message ?: "Failed to save")
            }
            return
        }

        // 2) Saved-doc meta update flow
        val id = docId
        if (id.isNullOrBlank()) {
            toast("Missing document")
            return
        }

        val ok = updateSavedDocMeta(id, title, cat, expiry, notes)
        if (!ok) {
            toast("Failed to update")
            return
        }

        runCatching { RemindersScheduler.onDocsChanged(applicationContext) }
        toast("Updated")
        finish()
    }

    private fun updateSavedDocMeta(docId: String, title: String, category: String, expiryIso: String, notes: String): Boolean {
        return try {
            val dir = File(filesDir, "secure_docs")
            if (!dir.exists()) return false
            val metaFile = File(dir, "doc_$docId.json")
            if (!metaFile.exists()) return false

            val json = runCatching { JSONObject(metaFile.readText()) }.getOrNull() ?: JSONObject()

            // update primary meta fields
            json.put("title", title)
            json.put("category", category)
            json.put("expiryDate", expiryIso)
            json.put("warrantyExpiry", expiryIso) // keep compatibility with other readers
            json.put("notes", notes)

            // keep subtitle aligned with current expiry date (used in lists)
            json.put("subtitle", "Expires on $expiryIso")

            // sync detailsJson (filters & viewer rely on it)
            val details = runCatching { JSONObject(json.optString("detailsJson", "{}")) }.getOrElse { JSONObject() }
            details.put("productName", title)
            details.put("expiryDate", expiryIso)
            details.put("warrantyExpiry", expiryIso)
            if (notes.isNotBlank()) details.put("rawText", notes) else details.remove("rawText")
            json.put("detailsJson", details.toString())

            // keep purchaseDate/addedOn if present (don’t wipe)
            metaFile.writeText(json.toString())
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun readMetaFile(docId: String): JSONObject? {
        return try {
            val dir = File(filesDir, "secure_docs")
            val metaFile = File(dir, "doc_$docId.json")
            if (!metaFile.exists()) return null
            JSONObject(metaFile.readText())
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveFileUriForDocId(docId: String): Uri? {
        return try {
            val dir = File(filesDir, "secure_docs")
            if (!dir.exists()) return null

            val candidates = listOf(
                File(dir, "doc_$docId.jpg"),
                File(dir, "doc_$docId.jpeg"),
                File(dir, "doc_$docId.png"),
                File(dir, "doc_$docId.webp"),
                File(dir, "doc_$docId.pdf")
            )
            val file = candidates.firstOrNull { it.exists() } ?: return null
            androidx.core.content.FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        } catch (_: Exception) {
            null
        }
    }

    private fun guessMimeFromUri(uri: Uri): String {
        val s = uri.toString().lowercase(Locale.US)
        return when {
            s.endsWith(".pdf") -> "application/pdf"
            s.endsWith(".png") -> "image/png"
            s.endsWith(".webp") -> "image/webp"
            s.endsWith(".jpg") || s.endsWith(".jpeg") -> "image/jpeg"
            else -> "application/octet-stream"
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
