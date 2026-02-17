package com.docnest.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.databinding.ActivityReceiveSharePreviewBinding
import org.json.JSONObject
import java.io.File
import java.util.Locale

class ReceiveSharePreviewActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PAYLOAD_JSON = "EXTRA_PAYLOAD_JSON"
    }

    private lateinit var binding: ActivityReceiveSharePreviewBinding

    private var payload: JSONObject? = null
    private var docId: String = ""
    private var title: String = "Document"
    private var fileUriFromPayload: Uri? = null

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            toast("File not selected")
            return@registerForActivityResult
        }
        importPickedFile(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReceiveSharePreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.toolbar.title = "Received Files"

        val payloadJson = intent.getStringExtra(EXTRA_PAYLOAD_JSON).orEmpty()
        if (payloadJson.isBlank()) {
            toast("Missing payload")
            finish()
            return
        }

        payload = runCatching { JSONObject(payloadJson) }.getOrNull()
        if (payload == null) {
            toast("Invalid payload")
            finish()
            return
        }

        val p = payload!!
        docId = p.optString("docId", "").trim()
        title = p.optString("title", "Document").ifBlank { "Document" }

        val fileUriStr = p.optString("fileUri", "").trim()
        fileUriFromPayload = if (fileUriStr.isNotBlank()) runCatching { Uri.parse(fileUriStr) }.getOrNull() else null

        val expiresAt = p.opt("expiresAt")
        val hasExpiry = expiresAt != null && expiresAt != JSONObject.NULL && expiresAt.toString().trim().isNotBlank()
        val typeText = if (hasExpiry) "Timed Share" else "Normal Share"
        val expiryText = if (hasExpiry) "Expires: ${expiresAt.toString()}" else "No expiry"

        binding.tvTitle.text = "Received"
        binding.tvMeta.text = "ID: ${if (docId.isBlank()) "—" else docId}"
        binding.tvType.text = typeText
        binding.tvExpiry.text = expiryText

        binding.rvItems.layoutManager = LinearLayoutManager(this)
        binding.rvItems.adapter = ItemsAdapter(
            items = listOf(
                ReceivedItem(
                    docId = docId,
                    title = title,
                    subtitle = typeText,
                    right = if (hasExpiry) "Timed" else "Normal"
                )
            ),
            onClick = { item ->
                if (item.docId.isBlank()) {
                    toast("Missing document id")
                    return@ItemsAdapter
                }
                openOrImport(item.docId)
            }
        )
    }

    private fun openOrImport(docId: String) {
        // 1) If doc already exists in this device vault → open
        val local = resolveLocalUriForDocId(docId)
        if (local != null) {
            openViewer(docId, local)
            return
        }

        // 2) If QR payload has fileUri and it is readable → open directly (same device flow)
        val u = fileUriFromPayload
        if (u != null && canOpen(u)) {
            openViewer(docId, u)
            return
        }

        // 3) Otherwise: user must pick the exported file (QR does not carry file bytes)
        // Auto-open picker (no Receive button)
        pickFile.launch(arrayOf("*/*"))
    }

    private fun openViewer(docId: String, uri: Uri) {
        startActivity(
            Intent(this, DocumentsSecureViewActivity::class.java).apply {
                putExtra("DOC_ID", docId)
                putExtra("OPEN_DOC_ID", docId)
                putExtra("docId", docId)
                putExtra("SAVED_URI", uri.toString())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        )
    }

    private fun importPickedFile(uri: Uri) {
        val targetId = docId.ifBlank { "import_${System.currentTimeMillis()}" }

        val mime = (contentResolver.getType(uri) ?: guessMimeFromName(queryName(uri))).lowercase(Locale.US)
        val ext = when {
            mime.contains("pdf") -> "pdf"
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            else -> guessExtFromName(queryName(uri)) ?: "bin"
        }

        val dir = File(filesDir, "secure_docs")
        if (!dir.exists()) dir.mkdirs()

        val outFile = File(dir, "doc_$targetId.$ext")

        runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Unable to read file")
        }.onFailure {
            toast("Import failed")
            return
        }

        // After import → open viewer
        val fpUri = androidx.core.content.FileProvider.getUriForFile(this, "${packageName}.fileprovider", outFile)
        openViewer(targetId, fpUri)
        finish()
    }

    private fun resolveLocalUriForDocId(docId: String): Uri? {
        return try {
            val dir = File(filesDir, "secure_docs")
            if (!dir.exists()) return null
            val file = dir.listFiles { f ->
                f.isFile && f.name.startsWith("doc_$docId.") && !f.name.endsWith(".json")
            }?.firstOrNull() ?: return null
            androidx.core.content.FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        } catch (_: Exception) {
            null
        }
    }

    private fun canOpen(uri: Uri): Boolean {
        return runCatching {
            contentResolver.openInputStream(uri)?.close()
            true
        }.getOrDefault(false)
    }

    private fun queryName(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else ""
            } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun guessExtFromName(name: String): String? {
        val n = name.lowercase(Locale.US)
        return when {
            n.endsWith(".pdf") -> "pdf"
            n.endsWith(".png") -> "png"
            n.endsWith(".webp") -> "webp"
            n.endsWith(".jpg") || n.endsWith(".jpeg") -> "jpg"
            else -> null
        }
    }

    private fun guessMimeFromName(name: String): String {
        val n = name.lowercase(Locale.US)
        return when {
            n.endsWith(".pdf") -> "application/pdf"
            n.endsWith(".png") -> "image/png"
            n.endsWith(".webp") -> "image/webp"
            n.endsWith(".jpg") || n.endsWith(".jpeg") -> "image/jpeg"
            else -> "application/octet-stream"
        }
    }

    private data class ReceivedItem(
        val docId: String,
        val title: String,
        val subtitle: String,
        val right: String
    )

    private class ItemsAdapter(
        private val items: List<ReceivedItem>,
        private val onClick: (ReceivedItem) -> Unit
    ) : RecyclerView.Adapter<ItemsAdapter.VH>() {

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val tvTitle: TextView = itemView.findViewById(R.id.tvRowTitle)
            val tvSub: TextView = itemView.findViewById(R.id.tvRowSub)
            val tvRight: TextView = itemView.findViewById(R.id.tvRowRight)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = View.inflate(parent.context, R.layout.item_received_file_row, null)
            v.layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            )
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val row = items[position]
            holder.tvTitle.text = row.title
            holder.tvSub.text = row.subtitle
            holder.tvRight.text = row.right
            holder.itemView.setOnClickListener { onClick(row) }
        }

        override fun getItemCount(): Int = items.size
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
