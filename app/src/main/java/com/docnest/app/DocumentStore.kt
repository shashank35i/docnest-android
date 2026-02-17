package com.docnest.app

import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

object DocumentStore {

    // -------------------- Models --------------------

    data class PendingMeta(
        val pendingId: String,
        val fileUri: Uri,
        val mimeType: String?,
        val originalName: String?
    )

    data class DocMeta(
        val docId: String,
        val title: String,
        val subtitle: String,
        val createdAt: Long,
        val imageUri: Uri,          // keep name for compatibility (pdf too)
        val detailsJson: String,    // OcrDetails json or minimal json
        val mimeType: String? = null,
        val originalName: String? = null
    )

    data class SaveResult(
        val docId: String,
        val title: String,
        val subtitle: String,
        val fileUri: Uri,
        val warrantyExpiry: String?, // yyyy-MM-dd OR null
        val mimeType: String? = null,
        val originalName: String? = null
    )

    // -------------------- PENDING FLOW --------------------

    fun createPendingFromUri(context: Context, sourceUri: Uri): String {
        val pendingId = UUID.randomUUID().toString()
        val pendingDir = File(context.filesDir, "pending_docs").apply { mkdirs() }

        val originalName = getDisplayName(context, sourceUri)
        val mime = context.contentResolver.getType(sourceUri)
            ?: guessMimeFromName(originalName)

        val ext = guessExt(mime, originalName)

        val pendingFile = File(pendingDir, "pending_$pendingId.$ext")
        val metaFile = File(pendingDir, "pending_$pendingId.json")

        context.contentResolver.openInputStream(sourceUri).use { input ->
            requireNotNull(input) { "Unable to open file." }
            FileOutputStream(pendingFile).use { out -> input.copyTo(out) }
        }

        val meta = JSONObject().apply {
            put("pendingId", pendingId)
            putOpt("mimeType", mime)
            putOpt("originalName", originalName)
            putOpt("fileExt", ext)
            put("createdAt", System.currentTimeMillis())
        }
        metaFile.writeText(meta.toString())

        return pendingId
    }

    fun getPending(context: Context, pendingId: String): PendingMeta? {
        val pendingDir = File(context.filesDir, "pending_docs")
        if (!pendingDir.exists()) return null

        val metaFile = File(pendingDir, "pending_$pendingId.json")
        if (!metaFile.exists()) return null

        return try {
            val json = JSONObject(metaFile.readText())
            val ext = json.optString("fileExt", "jpg").lowercase(Locale.US)
            val mime = json.optString("mimeType", null).takeIf { !it.isNullOrBlank() && it.lowercase() != "null" }
            val original = json.optString("originalName", null).takeIf { !it.isNullOrBlank() && it.lowercase() != "null" }

            val file = File(pendingDir, "pending_$pendingId.$ext")
            if (!file.exists()) return null

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            PendingMeta(pendingId, uri, mime, original)
        } catch (_: Exception) {
            null
        }
    }

    fun deletePending(context: Context, pendingId: String) {
        val pendingDir = File(context.filesDir, "pending_docs")
        if (!pendingDir.exists()) return
        File(pendingDir, "pending_$pendingId.json").delete()
        pendingDir.listFiles { f ->
            f.isFile && f.name.startsWith("pending_$pendingId.")
        }?.forEach { it.delete() }
    }

    /**
     * Commits pending import into secure_docs ONLY after EditDocumentActivity Save.
     * Saves: upload date (addedOn), category, notes, expiryDate + warrantyExpiry (compat),
     * and full detailsJson. Triggers reminders scheduler.
     */
    fun commitPending(
        context: Context,
        pendingId: String,
        title: String,
        category: String?,
        expiryDateIso: String,
        notes: String
    ): SaveResult {
        val pendingDir = File(context.filesDir, "pending_docs")
        val metaFile = File(pendingDir, "pending_$pendingId.json")
        require(metaFile.exists()) { "Pending file missing" }

        val metaJson = JSONObject(metaFile.readText())
        val ext = metaJson.optString("fileExt", "jpg").lowercase(Locale.US)
        val mime = metaJson.optString("mimeType", null).takeIf { !it.isNullOrBlank() && it.lowercase() != "null" }
        val originalName = metaJson.optString("originalName", null).takeIf { !it.isNullOrBlank() && it.lowercase() != "null" }

        val pendingFile = File(pendingDir, "pending_$pendingId.$ext")
        require(pendingFile.exists()) { "Pending file missing" }

        val docId = UUID.randomUUID().toString()
        val docsDir = File(context.filesDir, "secure_docs").apply { mkdirs() }

        val finalFile = File(docsDir, "doc_$docId.$ext")
        pendingFile.copyTo(finalFile, overwrite = true)

        val addedOnIso = todayIso()
        val subtitle = "Expires on $expiryDateIso"

        val detailsJson = OcrDetails(
            docType = "IMPORTED",
            productName = title,
            purchaseDate = addedOnIso,          // upload date for imported
            expiryDate = expiryDateIso,         // primary expiry
            warrantyExpiry = expiryDateIso,     // compat fallback
            rawText = notes.takeIf { it.isNotBlank() }
        ).toJson()

        val outMeta = JSONObject().apply {
            put("docId", docId)
            put("title", title)
            put("subtitle", subtitle)
            put("createdAt", System.currentTimeMillis())

            putOpt("mimeType", mime)
            putOpt("fileExt", ext)
            putOpt("originalName", originalName)

            // ✅ Required saved fields
            putOpt("addedOn", addedOnIso)
            putOpt("purchaseDate", addedOnIso)      // compat
            putOpt("expiryDate", expiryDateIso)
            putOpt("warrantyExpiry", expiryDateIso) // compat

            putOpt("docType", "IMPORTED")
            putOpt("category", category)
            putOpt("notes", notes.takeIf { it.isNotBlank() })

            put("detailsJson", detailsJson)
        }

        File(docsDir, "doc_$docId.json").writeText(outMeta.toString())

        deletePending(context, pendingId)

        // ✅ refresh reminders
        RemindersScheduler.onDocsChanged(context.applicationContext)

        val fileUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            finalFile
        )

        return SaveResult(
            docId = docId,
            title = title,
            subtitle = subtitle,
            fileUri = fileUri,
            warrantyExpiry = expiryDateIso,
            mimeType = mime,
            originalName = originalName
        )
    }

    // -------------------- DIRECT IMPORT SAVE (OPTIONAL) --------------------

    fun saveImportedDocument(
        context: Context,
        sourceUri: Uri
    ): SaveResult {
        val docId = UUID.randomUUID().toString()
        val docsDir = File(context.filesDir, "secure_docs").apply { mkdirs() }

        val originalName = getDisplayName(context, sourceUri)
        val mime = context.contentResolver.getType(sourceUri)
            ?: guessMimeFromName(originalName)

        val ext = guessExt(mime, originalName)

        val file = File(docsDir, "doc_$docId.$ext")
        val metaFile = File(docsDir, "doc_$docId.json")

        context.contentResolver.openInputStream(sourceUri).use { input ->
            requireNotNull(input) { "Unable to open file." }
            FileOutputStream(file).use { out -> input.copyTo(out) }
        }

        val title = originalName?.trim()?.takeIf { it.isNotBlank() }?.let { safeBaseName(it) }
            ?: if (mime == "application/pdf") "Imported PDF" else "Imported Image"

        val subtitle = if (mime == "application/pdf") "PDF Document" else "Image Document"
        val addedOnIso = todayIso()

        val meta = JSONObject().apply {
            put("docId", docId)
            put("title", title)
            put("subtitle", subtitle)
            put("createdAt", System.currentTimeMillis())

            putOpt("mimeType", mime)
            putOpt("fileExt", ext)
            putOpt("originalName", originalName)

            // ✅ upload date
            putOpt("addedOn", addedOnIso)

            put("detailsJson", OcrDetails(docType = "IMPORTED", productName = title, purchaseDate = addedOnIso).toJson())
        }

        metaFile.writeText(meta.toString())

        RemindersScheduler.onDocsChanged(context.applicationContext)

        val fileUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )

        return SaveResult(
            docId = docId,
            title = title,
            subtitle = subtitle,
            fileUri = fileUri,
            warrantyExpiry = null,
            mimeType = mime,
            originalName = originalName
        )
    }

    // -------------------- OCR SAVE --------------------

    fun saveOcrDocument(
        context: Context,
        sourceUri: Uri,
        details: OcrDetails
    ): SaveResult {
        val docId = UUID.randomUUID().toString()

        val docsDir = File(context.filesDir, "secure_docs").apply { mkdirs() }
        val imgFile = File(docsDir, "doc_$docId.jpg")
        val metaFile = File(docsDir, "doc_$docId.json")

        context.contentResolver.openInputStream(sourceUri).use { input ->
            requireNotNull(input) { "Unable to open image." }
            FileOutputStream(imgFile).use { out -> input.copyTo(out) }
        }

        val title = details.productName?.takeIf { it.isNotBlank() } ?: "Scanned Document"
        val subtitle = buildSubtitle(details)
        val addedOnIso = todayIso()

        val meta = JSONObject().apply {
            put("docId", docId)
            put("title", title)
            put("subtitle", subtitle)
            put("createdAt", System.currentTimeMillis())

            putOpt("mimeType", "image/jpeg")
            putOpt("fileExt", "jpg")
            putOpt("originalName", "scan_$docId.jpg")

            // ✅ upload date always
            putOpt("addedOn", addedOnIso)

            put("detailsJson", details.toJson())

            putOpt("productName", details.productName)
            putOpt("purchaseDate", details.purchaseDate)       // real receipt date
            putOpt("warrantyMonths", details.warrantyMonths)
            putOpt("warrantyExpiry", details.warrantyExpiry)
            putOpt("expiryDate", details.expiryDate)
            putOpt("nextDueDate", details.nextDueDate)
            putOpt("totalAmount", details.totalAmount)
            putOpt("seller", details.seller)
            putOpt("invoiceOrSerial", details.invoiceOrSerial)
            putOpt("rawText", details.rawText)

            val c = JSONObject()
            details.confidence.forEach { (k, v) -> c.put(k, v) }
            put("confidence", c)
        }

        metaFile.writeText(meta.toString())

        RemindersScheduler.onDocsChanged(context.applicationContext)

        val fileUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            imgFile
        )

        return SaveResult(
            docId = docId,
            title = title,
            subtitle = subtitle,
            fileUri = fileUri,
            warrantyExpiry = details.warrantyExpiry,
            mimeType = "image/jpeg",
            originalName = "scan_$docId.jpg"
        )
    }

    // -------------------- LIST / GET --------------------

    fun listDocs(context: Context): List<DocMeta> {
        val dir = File(context.filesDir, "secure_docs")
        if (!dir.exists()) return emptyList()

        val metaFiles = dir.listFiles { f ->
            f.isFile && f.name.startsWith("doc_") && f.name.endsWith(".json")
        }?.toList().orEmpty()

        val out = ArrayList<DocMeta>(metaFiles.size)

        for (mf in metaFiles) {
            try {
                val json = JSONObject(mf.readText())
                val docId = json.optString("docId", "")
                if (docId.isBlank()) continue

                val extFromMeta = json.optString("fileExt", "")
                    .lowercase(Locale.US)
                    .takeIf { it.isNotBlank() }

                val mimeType = json.optString("mimeType", null)
                    .takeIf { !it.isNullOrBlank() && it.lowercase() != "null" }

                val originalName = json.optString("originalName", null)
                    .takeIf { !it.isNullOrBlank() && it.lowercase() != "null" }

                val file = findDocFile(dir, docId, extFromMeta)
                if (file == null || !file.exists()) continue

                val title = json.optString("title", "Document")
                val subtitle = json.optString("subtitle", "Saved")
                val createdAt = json.optLong("createdAt", mf.lastModified())

                val detailsJson = json.optString("detailsJson", null)
                    ?.takeIf { it.isNotBlank() && it.lowercase() != "null" }
                    ?: rebuildLegacyDetailsJson(json)

                val fileUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )

                out.add(
                    DocMeta(
                        docId = docId,
                        title = title,
                        subtitle = subtitle,
                        createdAt = createdAt,
                        imageUri = fileUri,
                        detailsJson = detailsJson,
                        mimeType = mimeType,
                        originalName = originalName
                    )
                )
            } catch (_: Exception) {
                // skip
            }
        }

        out.sortByDescending { it.createdAt }
        return out
    }

    fun getDoc(context: Context, docId: String): DocMeta? =
        listDocs(context).firstOrNull { it.docId == docId }

    // -------------------- Helpers --------------------

    private fun todayIso(): String {
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return df.format(Calendar.getInstance().time)
    }

    private fun buildSubtitle(d: OcrDetails): String {
        val due = d.nextDueDate?.takeIf { it.isNotBlank() }
        val exp = d.warrantyExpiry?.takeIf { it.isNotBlank() }
        val certExp = d.expiryDate?.takeIf { it.isNotBlank() }

        return when {
            !due.isNullOrBlank() -> "Next due on $due"
            !certExp.isNullOrBlank() -> "Expires on $certExp"
            !exp.isNullOrBlank() -> "Warranty expires on $exp"
            !d.purchaseDate.isNullOrBlank() -> "Purchased on ${d.purchaseDate}"
            else -> "Saved"
        }
    }

    private fun findDocFile(dir: File, docId: String, extFromMeta: String?): File? {
        if (!extFromMeta.isNullOrBlank()) {
            val f = File(dir, "doc_$docId.$extFromMeta")
            if (f.exists()) return f
        }
        val exts = listOf("jpg", "jpeg", "png", "webp", "pdf")
        for (e in exts) {
            val f = File(dir, "doc_$docId.$e")
            if (f.exists()) return f
        }
        return null
    }

    private fun rebuildLegacyDetailsJson(json: JSONObject): String {
        val details = OcrDetails(
            productName = json.optString("productName", null).takeIf { it.isNotBlank() && it.lowercase() != "null" },
            purchaseDate = json.optString("purchaseDate", null).takeIf { it.isNotBlank() && it.lowercase() != "null" },
            warrantyMonths = if (json.has("warrantyMonths") && !json.isNull("warrantyMonths")) json.optInt("warrantyMonths") else null,
            warrantyExpiry = json.optString("warrantyExpiry", null).takeIf { it.isNotBlank() && it.lowercase() != "null" },
            expiryDate = json.optString("expiryDate", null).takeIf { it.isNotBlank() && it.lowercase() != "null" },
            nextDueDate = json.optString("nextDueDate", null).takeIf { it.isNotBlank() && it.lowercase() != "null" },
            totalAmount = json.optString("totalAmount", null).takeIf { it.isNotBlank() && it.lowercase() != "null" },
            seller = json.optString("seller", null).takeIf { it.isNotBlank() && it.lowercase() != "null" },
            invoiceOrSerial = json.optString("invoiceOrSerial", null).takeIf { it.isNotBlank() && it.lowercase() != "null" },
            rawText = json.optString("rawText", null).takeIf { it.isNotBlank() && it.lowercase() != "null" },
            confidence = run {
                val map = mutableMapOf<String, Int>()
                val cObj = json.optJSONObject("confidence")
                if (cObj != null) {
                    val keys = cObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        map[k] = cObj.optInt(k, 0)
                    }
                }
                map
            }
        )
        return details.toJson()
    }

    private fun getDisplayName(context: Context, uri: Uri): String? {
        return try {
            val c: Cursor? = context.contentResolver.query(uri, null, null, null, null)
            c.use { cur ->
                if (cur == null) return null
                val idx = cur.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx == -1) return null
                if (!cur.moveToFirst()) return null
                cur.getString(idx)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun safeBaseName(name: String): String {
        val n = name.trim()
        val dot = n.lastIndexOf('.')
        return if (dot > 0) n.substring(0, dot).trim().ifBlank { n } else n
    }

    private fun guessMimeFromName(name: String?): String? {
        val n = name?.lowercase(Locale.US) ?: return null
        return when {
            n.endsWith(".pdf") -> "application/pdf"
            n.endsWith(".png") -> "image/png"
            n.endsWith(".webp") -> "image/webp"
            n.endsWith(".jpg") || n.endsWith(".jpeg") -> "image/jpeg"
            else -> null
        }
    }

    private fun guessExt(mime: String?, name: String?): String {
        val fromName = name?.substringAfterLast('.', "")?.lowercase(Locale.US)?.trim()
        if (!fromName.isNullOrBlank() && fromName.length in 2..5) {
            if (fromName in setOf("pdf", "png", "jpg", "jpeg", "webp")) return fromName
        }
        return when (mime?.lowercase(Locale.US)) {
            "application/pdf" -> "pdf"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/jpeg" -> "jpg"
            else -> "jpg"
        }
    }
}
