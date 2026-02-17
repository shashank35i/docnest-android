package com.docnest.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setPadding
import com.docnest.app.databinding.ActivityOcrPreviewBinding
import com.google.android.material.card.MaterialCardView
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.max

class OcrPreviewActivity : AppCompatActivity() {
    private var aiRunning = false
    private var aiApplied = false

    // ⚠️ Hardcoded key (NOT safe in APK). Replace with your real key.
// If you still want hidden: use NDK, remote config, or user-entered key.


    private lateinit var binding: ActivityOcrPreviewBinding
    private var details: OcrDetails = OcrDetails()

    private var reviewedByUser = false
    private var autoOpenedEditOnce = false
    private var lastClickAt = 0L

    private val editLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == RESULT_OK) {
                val json = res.data?.getStringExtra("OCR_DETAILS_JSON")
                details = OcrDetails.fromJson(json)
                reviewedByUser = true
                renderDetails()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOcrPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupButtons()

        details = OcrDetails.fromJson(intent.getStringExtra("OCR_DETAILS_JSON"))
        renderDetails()

        // ✅ ALWAYS run AI right after showing rule-based extraction (fast UI)
        startAiRefinementIfPossible()

        // ✅ Big-app behavior: auto-force review when "must fields" are weak/missing
        binding.root.post {
            if (!reviewedByUser && shouldForceReviewOnOpen(details) && !autoOpenedEditOnce) {
                autoOpenedEditOnce = true
                showNeedsReviewDialog()
            }
        }
    }
    private fun readModelKeyFromRaw(context: Context): String? {
        return try {
            val json = context.resources.openRawResource(R.raw.model)
                .bufferedReader()
                .use { it.readText() }

            org.json.JSONObject(json)
                .optString("openai_api_key")
                .trim()
                .takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun startAiRefinementIfPossible() {
        if (aiRunning || aiApplied) return

        val raw = details.rawText?.trim().orEmpty()
        if (raw.isBlank()) return

        // ✅ Read key from res/raw/model.json
        val key = readModelKeyFromRaw(this)?.trim().orEmpty()
        if (key.isBlank() || !key.startsWith("sk-")) return

        aiRunning = true
        showAiAnalyzingCard()

        Thread {
            try {
                val merged = OcrAiPipeline.extractAlwaysWithAi(rawText = raw, apiKey = key)

                runOnUiThread {
                    aiRunning = false
                    aiApplied = true
                    hideAiAnalyzingCard()

                    details = merged
                    reviewedByUser = false
                    renderDetails()

                    if (!reviewedByUser && shouldForceReviewOnOpen(details) && !autoOpenedEditOnce) {
                        autoOpenedEditOnce = true
                        showNeedsReviewDialog()
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    aiRunning = false
                    hideAiAnalyzingCard()
                    // keep rule-based output
                }
            }
        }.start()
    }


    private fun showAiAnalyzingCard() {
        // If summary already has something, keep it — add a small top card.
        val holder: FrameLayout = binding.flSummaryHolder

        // prevent duplicates
        val tag = "AI_ANALYZING_CARD"
        for (i in 0 until holder.childCount) {
            val v = holder.getChildAt(i)
            if (tag == v.tag) return
        }

        val card = MaterialCardView(this).apply {
            this.tag = tag
            radius = dp(14f)
            setCardBackgroundColor(Color.WHITE)
            cardElevation = 0f
            strokeWidth = dpInt(1f)
            strokeColor = Color.parseColor("#E6EAF2")
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dpInt(10f)
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(14f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpInt(10f), dpInt(10f)).apply {
                rightMargin = dpInt(10f)
            }
            background = Gradient.bgRoundRect(Color.parseColor("#7C3AED"), dp(10f))
        }

        val title = TextView(this).apply {
            text = "AI is refining fields..."
            setTextColor(Color.parseColor("#111827"))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val sub = TextView(this).apply {
            text = "Improving totals, dates, invoice IDs & EMI fields"
            setTextColor(Color.parseColor("#6B7280"))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dpInt(2f) }
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            addView(title)
            addView(sub)
        }

        root.addView(dot)
        root.addView(textCol)
        card.addView(root)

        // Add at TOP
        holder.addView(card, 0)
    }
    private fun hideAiAnalyzingCard() {
        val holder: FrameLayout = binding.flSummaryHolder
        val tag = "AI_ANALYZING_CARD"

        for (i in holder.childCount - 1 downTo 0) {
            val v = holder.getChildAt(i)
            if (tag == v.tag) {
                holder.removeViewAt(i)
                return
            }
        }
    }


    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_edit -> {
                    openEditScreen()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupButtons() {
        binding.btnEditDetails.setOnClickListener { safeClick { openEditScreen() } }

        binding.btnSaveDocument.setOnClickListener {
            safeClick {
                // ✅ Hard gate BEFORE saving (requested):
                // Receipts/Bills: force edit if total missing OR total confidence < 70
                if (shouldForceEditBeforeSave(details, reviewedByUser)) {
                    showMustFixBeforeSaveDialog()
                    return@safeClick
                }

                // ✅ Soft gate (big-app): if not reviewed + low confidence in must-fields → require review
                if (!reviewedByUser && isLowConfidence(details)) {
                    showNeedsReviewDialog()
                    return@safeClick
                }

                val imageUriStr = intent.getStringExtra("IMAGE_URI")
                val imageUri: Uri? = imageUriStr?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }

                if (imageUri == null) {
                    // fallback
                    startActivity(Intent(this, OcrSuccessActivity::class.java))
                    finish()
                    return@safeClick
                }

                val result = DocumentStore.saveOcrDocument(
                    context = this,
                    sourceUri = imageUri,
                    details = details
                )

                OcrDocumentsRepo.upsert(
                    this,
                    OcrDocumentsRepo.DocRow(
                        docId = result.docId,
                        title = result.title,
                        subtitle = result.subtitle,
                        savedUri = result.fileUri.toString(),
                        docType = details.docType,
                        createdAt = System.currentTimeMillis()
                    )
                )

                // ✅ Save reminders (local) + pass success summary
                val reminders = ReminderStore.createAndStoreForDocument(
                    context = this,
                    docId = result.docId ?: "",
                    title = result.title ?: "Document",
                    details = details
                )

                val successSubtitle = buildSuccessSubtitle(details, result.subtitle ?: "")
                val reminderText = buildSuccessReminderText(details, reminders)

                val i = Intent(this, OcrSuccessActivity::class.java).apply {
                    putExtra("DOC_ID", result.docId)
                    putExtra("DOC_TITLE", result.title)
                    putExtra("DOC_SUBTITLE", successSubtitle)
                    putExtra("SAVED_URI", result.fileUri.toString())
                    putExtra("OCR_DETAILS_JSON", details.toJson())
                    putExtra("REMINDER_TEXT", reminderText)
                    putExtra("REMINDER_COUNT", reminders.size)
                }
                startActivity(i)
                finish()
            }
        }
    }

    private fun openEditScreen() {
        val i = Intent(this, OcrEditActivity::class.java).apply {
            putExtra("OCR_DETAILS_JSON", details.toJson())
        }
        editLauncher.launch(i)
    }

    private fun renderDetails() {
        binding.llExtractedDetails.removeAllViews()

        // clear + rebuild summary card
        binding.flSummaryHolder.removeAllViews()

        when (details.docTypeEnum()) {

            OcrDocType.EMI_STATEMENT -> {
                // main extracted list
                addDetail(R.drawable.ic_doc_24, "Provider", details.seller ?: "Not found", conf("seller"))
                addDetail(R.drawable.ic_doc_24, "Reference / ID", details.invoiceOrSerial ?: "Not found", conf("invoiceOrSerial"))
                addDetail(R.drawable.ic_doc_24, "Plan / Loan", details.productName ?: "Not found", conf("productName"))
                addDetail(R.drawable.ic_doc_24, "Monthly EMI", details.emiAmount ?: "Not found", conf("emiAmount"))
                addDetail(R.drawable.ic_doc_24, "Next Due Date", details.nextDueDate ?: "Not found", conf("nextDueDate"))
                addDetail(R.drawable.ic_doc_24, "Tenure (months)", details.emiTenureMonths?.toString() ?: "Not found", conf("emiTenureMonths"))
                addDetail(R.drawable.ic_doc_24, "Remaining (months)", details.emiRemainingMonths?.toString() ?: "Not found", conf("emiRemainingMonths"))
                if (!details.accountLast4.isNullOrBlank()) {
                    addDetail(R.drawable.ic_doc_24, "Account last-4", details.accountLast4 ?: "Not found", conf("accountLast4"))
                }

                // summary card (like your EMI card)
                addSummaryCard(
                    title = "EMI Details Detected",
                    accent = "#F97316",
                    pairs = listOf(
                        Pair("Monthly EMI", details.emiAmount ?: "Not found"),
                        Pair("Remaining", details.emiRemainingMonths?.let { "$it months" } ?: "Not found"),
                        Pair("Next due", details.nextDueDate ?: "Not found"),
                        Pair("Tenure", details.emiTenureMonths?.let { "$it months" } ?: "Not found")
                    )
                )
            }

            OcrDocType.COLLEGE_FEE -> {
                addDetail(R.drawable.ic_doc_24, "Institution", details.seller ?: "Not found", conf("seller"))
                addDetail(R.drawable.ic_doc_24, "Receipt / Transaction No", details.invoiceOrSerial ?: "Not found", conf("invoiceOrSerial"))
                addDetail(R.drawable.ic_doc_24, "Payment Date", details.purchaseDate ?: "Not found", conf("purchaseDate"))
                addDetail(R.drawable.ic_doc_24, "Purpose", details.productName ?: "Not found", conf("productName"))
                addDetail(R.drawable.ic_doc_24, "Amount Paid", details.totalAmount ?: "Not found", conf("totalAmount"))

                addSummaryCard(
                    title = "Payment Details",
                    accent = "#1463FF",
                    pairs = listOf(
                        Pair("Amount paid", details.totalAmount ?: "Not found"),
                        Pair("Payment date", details.purchaseDate ?: "Not found"),
                        Pair("Purpose", details.productName ?: "Not found"),
                        Pair("Receipt / UTR", details.invoiceOrSerial ?: "Not found")
                    )
                )
            }

            OcrDocType.CERTIFICATE -> {
                addDetail(R.drawable.ic_doc_24, "Issuer", details.seller ?: "Not found", conf("seller"))
                addDetail(R.drawable.ic_doc_24, "Document", details.productName ?: "Not found", conf("productName"))
                addDetail(R.drawable.ic_doc_24, "Policy / Certificate No", (details.policyNumber ?: details.invoiceOrSerial) ?: "Not found", conf("policyNumber"))
                addDetail(R.drawable.ic_doc_24, "Issue Date", details.issueDate ?: "Not found", conf("issueDate"))
                addDetail(R.drawable.ic_doc_24, "Expiry Date", details.expiryDate ?: "Not found", conf("expiryDate"))

                addSummaryCard(
                    title = "Validity Detected",
                    accent = "#22C55E",
                    pairs = listOf(
                        Pair("Expires on", details.expiryDate ?: "Not found"),
                        Pair("Issued on", details.issueDate ?: "Not found"),
                        Pair("Policy / ID", (details.policyNumber ?: details.invoiceOrSerial) ?: "Not found"),
                        Pair("Issuer", details.seller ?: "Not found")
                    )
                )
            }

            else -> {
                // BILL_RECEIPT / GENERIC
                addDetail(R.drawable.ic_doc_24, "Merchant / Issuer", details.seller ?: "Not found", conf("seller"))
                addDetail(R.drawable.ic_doc_24, "Invoice / Receipt No", details.invoiceOrSerial ?: "Not found", conf("invoiceOrSerial"))
                addDetail(R.drawable.ic_doc_24, "Date", details.purchaseDate ?: "Not found", conf("purchaseDate"))
                addDetail(R.drawable.ic_doc_24, "Item / Purpose", details.productName ?: "Not found", conf("productName"))
                addDetail(R.drawable.ic_doc_24, "Total Amount", details.totalAmount ?: "Not found", conf("totalAmount"))

                // Warranty only if it exists
                if (details.warrantyMonths != null || !details.warrantyExpiry.isNullOrBlank()) {
                    addDetail(
                        R.drawable.ic_doc_24,
                        "Warranty Period",
                        details.warrantyMonths?.let { "$it months" } ?: "Not found",
                        conf("warrantyMonths")
                    )
                    addDetail(
                        R.drawable.ic_doc_24,
                        "Warranty Expiry",
                        details.warrantyExpiry ?: "Not found",
                        conf("warrantyExpiry")
                    )

                    addSummaryCard(
                        title = "Warranty Detected",
                        accent = "#F97316",
                        pairs = listOf(
                            Pair("Purchase date", details.purchaseDate ?: "Not found"),
                            Pair("Warranty", details.warrantyMonths?.let { "$it months" } ?: "Not found"),
                            Pair("Expires on", details.warrantyExpiry ?: "Not found"),
                            Pair("Amount", details.totalAmount ?: "Not found")
                        )
                    )
                } else {
                    addSummaryCard(
                        title = "Bill Summary",
                        accent = "#1463FF",
                        pairs = listOf(
                            Pair("Total", details.totalAmount ?: "Not found"),
                            Pair("Date", details.purchaseDate ?: "Not found"),
                            Pair("Merchant", details.seller ?: "Not found"),
                            Pair("Purpose", details.productName ?: "Not found")
                        )
                    )
                }
            }
        }
    }

    private fun conf(key: String): String {
        val v = details.confidence[key] ?: 0
        return if (v <= 0) "--" else "$v%"
    }

    private fun addDetail(icon: Int, label: String, value: String, confidence: String) {
        val row = LayoutInflater.from(this)
            .inflate(R.layout.item_ocr_preview_detail, binding.llExtractedDetails, false)

        row.findViewById<ImageView>(R.id.ivIcon).setImageResource(icon)
        row.findViewById<TextView>(R.id.tvLabel).text = label
        row.findViewById<TextView>(R.id.tvValue).text = value
        row.findViewById<TextView>(R.id.tvConfidence).text = confidence

        binding.llExtractedDetails.addView(row)
    }

    // -------------------- SUMMARY CARD (big-app "detected" container) --------------------

    private fun addSummaryCard(title: String, accent: String, pairs: List<Pair<String, String>>) {
        val holder: FrameLayout = binding.flSummaryHolder

        val card = MaterialCardView(this).apply {
            radius = dp(14f)
            setCardBackgroundColor(Color.WHITE)
            cardElevation = 0f
            strokeWidth = dpInt(1f)
            strokeColor = Color.parseColor("#E6EAF2")
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dpInt(14f)
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(14f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // header row: small square icon + title
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val icon = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpInt(14f), dpInt(14f)).apply {
                rightMargin = dpInt(10f)
            }
            setBackgroundColor(Color.parseColor(accent))
            // small rounded feel
            background = Gradient.bgRoundRect(Color.parseColor(accent), dp(4f))
        }

        val titleTv = TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#111827"))
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        headerRow.addView(icon)
        headerRow.addView(titleTv)
        root.addView(headerRow)

        // content rows: 2 columns per row (like your EMI card)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dpInt(12f) }
        }

        val safePairs = pairs.filter { it.first.isNotBlank() }.take(4)

        var i = 0
        while (i < safePairs.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }

            fun cell(k: String, v: String): LinearLayout {
                return LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (k == safePairs.getOrNull(i)?.first) rightMargin = dpInt(12f)
                    }

                    addView(TextView(this@OcrPreviewActivity).apply {
                        text = k
                        setTextColor(Color.parseColor("#6B7280"))
                        textSize = 12f
                    })

                    addView(TextView(this@OcrPreviewActivity).apply {
                        text = v
                        setTextColor(Color.parseColor("#111827"))
                        textSize = 14f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dpInt(3f) }
                    })
                }
            }

            val a = safePairs[i]
            row.addView(cell(a.first, a.second))

            val b = safePairs.getOrNull(i + 1)
            if (b != null) row.addView(cell(b.first, b.second))
            else {
                row.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                })
            }

            content.addView(row)
            i += 2
        }

        root.addView(content)
        card.addView(root)
        holder.addView(card)
    }

    // -------------------- CONFIDENCE / SAVE GATES --------------------

    private fun c(d: OcrDetails, k: String) = d.confidence[k] ?: 0

    private fun shouldForceEditBeforeSave(d: OcrDetails, reviewed: Boolean): Boolean {
        // if user already reviewed, allow save (they explicitly confirmed)
        if (reviewed) return false

        val type = d.docTypeEnum()

        // ✅ requested: receipts/bills must have totalAmount AND confidence >= 70
        val isReceiptLike = (type == OcrDocType.BILL_RECEIPT || type == OcrDocType.COLLEGE_FEE || type == OcrDocType.GENERIC)
        if (isReceiptLike) {
            val total = (d.totalAmount ?: "").trim()
            val conf = c(d, "totalAmount")
            return total.isBlank() || conf < 70
        }

        // EMI: must have emi amount reasonably confident
        if (type == OcrDocType.EMI_STATEMENT) {
            val emi = (d.emiAmount ?: "").trim()
            val due = (d.nextDueDate ?: "").trim()
            val minConf = minOf(c(d, "emiAmount"), max(0, c(d, "nextDueDate")))
            return emi.isBlank() || due.isBlank() || minConf < 60
        }

        // Certificate: expiry date must exist and be confident enough
        if (type == OcrDocType.CERTIFICATE) {
            val exp = (d.expiryDate ?: "").trim()
            return exp.isBlank() || c(d, "expiryDate") < 60
        }

        return false
    }

    private fun shouldForceReviewOnOpen(d: OcrDetails): Boolean {
        // stricter “auto popup” only if clearly risky (missing or very low)
        val type = d.docTypeEnum()
        return when (type) {
            OcrDocType.BILL_RECEIPT, OcrDocType.COLLEGE_FEE, OcrDocType.GENERIC ->
                (d.totalAmount.isNullOrBlank() || c(d, "totalAmount") < 55)

            OcrDocType.EMI_STATEMENT ->
                (d.emiAmount.isNullOrBlank() || c(d, "emiAmount") < 55)

            OcrDocType.CERTIFICATE ->
                (d.expiryDate.isNullOrBlank() || c(d, "expiryDate") < 55)

            else -> false
        }
    }

    // Soft confidence gate (your old logic, upgraded per doc type)
    private fun isLowConfidence(d: OcrDetails): Boolean {
        val type = d.docTypeEnum()

        return when (type) {
            OcrDocType.COLLEGE_FEE -> {
                val must = minOf(c(d, "seller"), c(d, "totalAmount"), c(d, "purchaseDate"))
                must < 60
            }

            OcrDocType.BILL_RECEIPT, OcrDocType.GENERIC -> {
                val must = minOf(c(d, "seller"), c(d, "totalAmount"), c(d, "purchaseDate"))
                must < 55
            }

            OcrDocType.EMI_STATEMENT -> {
                val must = minOf(c(d, "seller"), c(d, "emiAmount"), c(d, "nextDueDate"))
                must < 55
            }

            OcrDocType.CERTIFICATE -> {
                val must = minOf(c(d, "seller"), c(d, "expiryDate"))
                must < 55
            }

            else -> {
                val must = minOf(c(d, "seller"), c(d, "totalAmount"))
                must < 55
            }
        }
    }

    private fun showNeedsReviewDialog() {
        val msg = when (details.docTypeEnum()) {
            OcrDocType.EMI_STATEMENT ->
                "We scanned the statement but some EMI fields are not confident. Please review and confirm before saving."
            OcrDocType.CERTIFICATE ->
                "We scanned the certificate but expiry/validity looks uncertain. Please review and confirm before saving."
            OcrDocType.COLLEGE_FEE ->
                "We scanned the receipt but some payment fields are not confident. Please review and confirm before saving."
            else ->
                "We scanned the document but some fields are not confident. Please review and confirm the details before saving."
        }

        AlertDialog.Builder(this)
            .setTitle("Review required")
            .setMessage(msg)
            .setCancelable(false)
            .setPositiveButton("Review now") { _, _ -> openEditScreen() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showMustFixBeforeSaveDialog() {
        val msg = when (details.docTypeEnum()) {
            OcrDocType.COLLEGE_FEE ->
                "Amount Paid is missing or low confidence. Please edit and confirm the payment amount to save."
            OcrDocType.BILL_RECEIPT, OcrDocType.GENERIC ->
                "Total Amount is missing or low confidence. Please edit and confirm the total to save."
            OcrDocType.EMI_STATEMENT ->
                "EMI amount / next due date is missing or low confidence. Please edit and confirm to save."
            OcrDocType.CERTIFICATE ->
                "Expiry date is missing or low confidence. Please edit and confirm to save."
            else ->
                "Some key fields are missing or low confidence. Please edit and confirm to save."
        }

        AlertDialog.Builder(this)
            .setTitle("Action required")
            .setMessage(msg)
            .setCancelable(false)
            .setPositiveButton("Edit now") { _, _ -> openEditScreen() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun safeClick(action: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastClickAt < 450) return
        lastClickAt = now
        action()
    }

    // -------------------- SUCCESS TEXT BUILDERS --------------------

    private fun buildSuccessSubtitle(d: OcrDetails, baseSubtitle: String): String {
        val type = d.docTypeEnum()
        return when (type) {
            OcrDocType.EMI_STATEMENT -> {
                val due = d.nextDueDate?.takeIf { it.isNotBlank() }
                val emi = d.emiAmount?.takeIf { it.isNotBlank() }
                listOfNotNull("EMI", emi?.let { "• $it/month" }, due?.let { "• Next due $it" }).joinToString(" ")
            }
            OcrDocType.CERTIFICATE -> {
                val exp = d.expiryDate?.takeIf { it.isNotBlank() }
                listOfNotNull("Certificate", exp?.let { "• Expires $it" }).joinToString(" ")
            }
            OcrDocType.COLLEGE_FEE -> {
                val amt = d.totalAmount?.takeIf { it.isNotBlank() }
                val date = d.purchaseDate?.takeIf { it.isNotBlank() }
                listOfNotNull("Fee Receipt", amt?.let { "• $it" }, date?.let { "• $it" }).joinToString(" ")
            }
            else -> {
                // bill
                val exp = d.warrantyExpiry?.takeIf { it.isNotBlank() }
                if (exp != null) "Bill • Warranty until $exp" else baseSubtitle
            }
        }
    }

    private fun buildSuccessReminderText(d: OcrDetails, reminders: List<ReminderStore.Reminder>): String {
        if (reminders.isEmpty()) return "No reminders created"
        val type = d.docTypeEnum()
        return when (type) {
            OcrDocType.EMI_STATEMENT -> "Reminder created for your next EMI due"
            OcrDocType.CERTIFICATE -> "Reminder created for expiry/validity"
            OcrDocType.COLLEGE_FEE -> "Saved for records (no reminder needed)"
            else -> "Reminder created (warranty/important date)"
        }
    }
}

/** Small drawable helper (single-file; no new XML required) */
private object Gradient {
    fun bgRoundRect(color: Int, radiusPx: Float): android.graphics.drawable.GradientDrawable {
        return android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(color)
        }
    }
}

/** dp helpers */
private fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
private fun Context.dpInt(v: Float): Int = (v * resources.displayMetrics.density).toInt()

// =====================================================================================
// Local Reminder Store (self-contained; no dependency on your other modules)
// =====================================================================================
private object ReminderStore {

    data class Reminder(
        val id: String,
        val docId: String,
        val title: String,
        val message: String,
        val remindOnIso: String
    )

    private const val PREF = "docnest_reminders"
    private const val KEY = "reminders_json"

    fun createAndStoreForDocument(
        context: Context,
        docId: String,
        title: String,
        details: OcrDetails
    ): List<Reminder> {
        val out = mutableListOf<Reminder>()

        val type = details.docTypeEnum()
        val nowIdBase = SystemClock.elapsedRealtime().toString()

        fun add(remindOn: String, msg: String) {
            out.add(
                Reminder(
                    id = "$docId-$nowIdBase-${out.size}",
                    docId = docId,
                    title = title,
                    message = msg,
                    remindOnIso = remindOn
                )
            )
        }

        when (type) {
            OcrDocType.EMI_STATEMENT -> {
                val due = details.nextDueDate?.trim().orEmpty()
                val emi = details.emiAmount?.trim().orEmpty()
                val provider = details.seller?.trim().orEmpty()
                val plan = details.productName?.trim().orEmpty()

                if (due.isNotBlank()) {
                    val msg = buildString {
                        append("EMI due")
                        if (emi.isNotBlank()) append(" $emi")
                        if (provider.isNotBlank()) append(" • $provider")
                        if (plan.isNotBlank()) append(" • $plan")
                    }
                    add(due, msg)
                }
            }

            OcrDocType.CERTIFICATE -> {
                val exp = details.expiryDate?.trim().orEmpty()
                val issuer = details.seller?.trim().orEmpty()
                val doc = details.productName?.trim().orEmpty()
                val id = (details.policyNumber ?: details.invoiceOrSerial)?.trim().orEmpty()

                if (exp.isNotBlank()) {
                    val msg = buildString {
                        append("Expiry reminder")
                        if (doc.isNotBlank()) append(" • $doc")
                        if (issuer.isNotBlank()) append(" • $issuer")
                        if (id.isNotBlank()) append(" • ID $id")
                    }
                    // 30 days before + on expiry (best practice)
                    parseIsoAddDays(exp, -30)?.let { add(it, "Upcoming: $msg (in 30 days)") }
                    add(exp, msg)
                }
            }

            OcrDocType.BILL_RECEIPT, OcrDocType.GENERIC -> {
                val exp = details.warrantyExpiry?.trim().orEmpty()
                val item = details.productName?.trim().orEmpty()
                val seller = details.seller?.trim().orEmpty()
                if (exp.isNotBlank()) {
                    val msg = buildString {
                        append("Warranty expiring")
                        if (item.isNotBlank()) append(" • $item")
                        if (seller.isNotBlank()) append(" • $seller")
                    }
                    parseIsoAddDays(exp, -30)?.let { add(it, "Upcoming: $msg (in 30 days)") }
                    add(exp, msg)
                }
            }

            OcrDocType.COLLEGE_FEE -> {
                // Usually proof-of-payment; no reminder by default (safe, avoids spam)
                // If you later want: create reminder for next semester due using your own rule.
            }

            else -> { /* no-op */ }
        }

        if (out.isNotEmpty()) {
            store(context, out)
        }
        return out
    }

    private fun store(context: Context, newOnes: List<Reminder>) {
        val pref = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val oldArr = try {
            JSONArray(pref.getString(KEY, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }

        for (r in newOnes) {
            val o = JSONObject()
            o.put("id", r.id)
            o.put("docId", r.docId)
            o.put("title", r.title)
            o.put("message", r.message)
            o.put("remindOnIso", r.remindOnIso)
            oldArr.put(o)
        }

        pref.edit().putString(KEY, oldArr.toString()).apply()
    }

    private fun parseIsoAddDays(iso: String, days: Int): String? {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val d = sdf.parse(iso) ?: return null
            val cal = Calendar.getInstance().apply { time = d }
            cal.add(Calendar.DAY_OF_MONTH, days)
            sdf.format(cal.time)
        } catch (_: Exception) {
            null
        }
    }
}
