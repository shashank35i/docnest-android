package com.docnest.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.docnest.app.databinding.ActivityRemindersBillsBinding
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

class RemindersBillsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemindersBillsBinding

    private enum class Filter { ALL, EMI, WARRANTY }
    private enum class BillKind { EMI, WARRANTY, BILL }

    private var currentFilter: Filter = Filter.ALL
    private var allRows: List<BillRow> = emptyList()

    private data class BillRow(
        val docId: String,
        val kind: BillKind,
        val title: String,
        val amountText: String?,
        val dueInfo: String?,
        val daysText: String?,
        val daysColor: Int,
        val sortMillis: Long
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityRemindersBillsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.toolbar.navigationIcon?.setTint(safeColor(R.color.text_primary, Color.parseColor("#111827")))

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_filter) {
                toast("Filter")
                true
            } else false
        }

        setupChips()
        refreshDataAndRender()
    }

    override fun onResume() {
        super.onResume()
        refreshDataAndRender()
    }

    private fun setupChips() {
        binding.chipAll.isCheckable = true
        binding.chipEmi.isCheckable = true
        binding.chipWarranty.isCheckable = true

        binding.chipAll.isChecked = true
        currentFilter = Filter.ALL

        binding.chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            val id = checkedIds.firstOrNull()
            currentFilter = when (id) {
                binding.chipEmi.id -> Filter.EMI
                binding.chipWarranty.id -> Filter.WARRANTY
                else -> Filter.ALL
            }
            if (checkedIds.isEmpty()) {
                binding.chipAll.isChecked = true
                currentFilter = Filter.ALL
            }
            render()
        }
    }

    private fun refreshDataAndRender() {
        allRows = buildRowsFromDocumentStore()
        updateTopStats()
        render()
    }

    private fun updateTopStats() {
        val emiCount = allRows.count { it.kind == BillKind.EMI }
        val warrantyCount = allRows.count { it.kind == BillKind.WARRANTY }
        binding.tvEmiCount.text = emiCount.toString()
        binding.tvWarrantyCount.text = warrantyCount.toString()
    }

    private fun render() {
        val container = binding.billsListContainer
        container.removeAllViews()

        val rows = when (currentFilter) {
            Filter.ALL -> allRows.filter { it.kind != BillKind.BILL }
            Filter.EMI -> allRows.filter { it.kind == BillKind.EMI }
            Filter.WARRANTY -> allRows.filter { it.kind == BillKind.WARRANTY }
        }

        if (rows.isEmpty()) {
            container.addView(buildEmptyStateView(container))
            return
        }

        val inflater = LayoutInflater.from(this)

        rows.forEach { row ->
            val layoutRes = when (row.kind) {
                BillKind.WARRANTY -> R.layout.item_bill_summary_warranty
                else -> R.layout.item_bill_summary_emi
            }

            val v = inflater.inflate(layoutRes, container, false)
            bindRowView(v, row)

            v.setOnClickListener {
                startActivity(Intent(this, DocumentsSecureViewActivity::class.java).apply {
                    putExtra("DOC_ID", row.docId)
                })
            }

            container.addView(v)
        }
    }

    private fun buildRowsFromDocumentStore(): List<BillRow> {
        val docs = DocumentStore.listDocs(this)
        val now = System.currentTimeMillis()
        val out = ArrayList<BillRow>()

        for (m in docs) {
            val details = runCatching { OcrDetails.fromJson(m.detailsJson) }.getOrNull()
            val meta = readMetaJson(m.docId)

            val title = m.title.takeIf { it.isNotBlank() }
                ?: details?.productName?.takeIf { !it.isNullOrBlank() }
                ?: "Document"

            val raw = (details?.rawText ?: "").lowercase(Locale.US)
            val docType = (details?.docType ?: "").lowercase(Locale.US)
            val category = meta.optString("category", "").lowercase(Locale.US)

            val amount = details?.totalAmount?.trim().takeIf { !it.isNullOrBlank() }
            val nextDue = details?.nextDueDate?.trim().takeIf { !it.isNullOrBlank() }
            val warranty = details?.warrantyExpiry?.trim().takeIf { !it.isNullOrBlank() }
            val expiry = details?.expiryDate?.trim().takeIf { !it.isNullOrBlank() }

            val looksEmi =
                docType.contains("emi") || raw.contains("emi") ||
                        title.lowercase(Locale.US).contains("emi") ||
                        category.contains("finance") || !nextDue.isNullOrBlank()

            val looksWarranty =
                docType.contains("warranty") || raw.contains("warranty") ||
                        title.lowercase(Locale.US).contains("warranty") ||
                        category.contains("warranty") ||
                        !warranty.isNullOrBlank() || !expiry.isNullOrBlank()

            val kind = when {
                looksEmi -> BillKind.EMI
                looksWarranty -> BillKind.WARRANTY
                else -> null
            } ?: continue

            val primaryDateStr = when (kind) {
                BillKind.EMI -> nextDue ?: expiry ?: warranty
                BillKind.WARRANTY -> expiry ?: warranty
                else -> null
            }

            val dateMillis = parseDateMillis(primaryDateStr)
            val days = dateMillis?.let { daysUntil(it) }

            val amountText = amount?.let { normalizeRupee(it) }

            val shortDate = dateMillis?.let { formatShortDate(it) }
            val dueInfo = when (kind) {
                BillKind.EMI -> {
                    if (shortDate != null) "Due $shortDate" else "EMI Due"
                }
                BillKind.WARRANTY -> {
                    if (shortDate != null) "Due $shortDate" else "Warranty"
                }
                else -> ""
            }.let { base ->
                val seller = details?.seller?.takeIf { !it.isNullOrBlank() }?.trim()
                if (!seller.isNullOrBlank()) "$base • $seller" else base
            }


            val (daysText, daysColor) = buildDaysUi(days)

            val sortMillis = dateMillis ?: (m.createdAt.takeIf { it > 0 } ?: now)

            out.add(
                BillRow(
                    docId = m.docId,
                    kind = kind,
                    title = title,
                    amountText = amountText,
                    dueInfo = dueInfo,
                    daysText = daysText,
                    daysColor = daysColor,
                    sortMillis = sortMillis
                )
            )
        }

        out.sortBy { it.sortMillis }
        return out
    }

    private fun bindRowView(v: View, row: BillRow) {
        val tvTitle = v.findViewById<TextView>(R.id.tvTitle)
        val tvAmount = v.findViewById<TextView>(R.id.tvAmount)
        val tvDueInfo = v.findViewById<TextView>(R.id.tvDueInfo)
        val tvDays = v.findViewById<TextView>(R.id.tvDays)
        val ivType = v.findViewById<ImageView>(R.id.ivType)

        tvTitle.text = row.title

        if (row.amountText.isNullOrBlank()) {
            tvAmount.visibility = View.GONE
        } else {
            tvAmount.visibility = View.VISIBLE
            tvAmount.text = row.amountText
        }

        tvDueInfo.text = row.dueInfo ?: ""

        if (row.daysText.isNullOrBlank()) {
            tvDays.visibility = View.GONE
        } else {
            tvDays.visibility = View.VISIBLE
            tvDays.text = row.daysText
            tvDays.setTextColor(row.daysColor)
        }

        if (row.kind == BillKind.WARRANTY) {
            ivType.setImageResource(R.drawable.ic_calendar_orange_20)
        } else {
            ivType.setImageResource(R.drawable.ic_card_red_20)
        }
    }

    private fun buildEmptyStateView(parent: ViewGroup): View {
        val msg = when (currentFilter) {
            Filter.EMI -> "No EMI reminders yet"
            Filter.WARRANTY -> "No warranty reminders yet"
            else -> "No upcoming bills yet"
        }
        return TextView(this).apply {
            text = msg
            setTextColor(Color.parseColor("#6B7280"))
            textSize = 14f
            setPadding(dp(8), dp(18), dp(8), dp(18))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun parseDateMillis(s: String?): Long? {
        val t = s?.trim().orEmpty()
        if (t.isBlank() || t.lowercase(Locale.US) == "null") return null

        val patterns = listOf(
            "yyyy-MM-dd",
            "dd/MM/yyyy",
            "dd-MM-yyyy",
            "MMM d, yyyy",
            "MMM dd, yyyy"
        )

        for (p in patterns) {
            try {
                val df = SimpleDateFormat(p, Locale.US).apply { isLenient = false }
                val d = df.parse(t) ?: continue
                return d.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun daysUntil(targetMillis: Long): Int {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { timeInMillis = targetMillis }

        fun Calendar.atMidnight() {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        now.atMidnight()
        target.atMidnight()

        val diff = target.timeInMillis - now.timeInMillis
        return (diff / (1000L * 60L * 60L * 24L)).toInt()
    }

    private fun formatShortDate(millis: Long): String {
        return SimpleDateFormat("MMM d", Locale.US).format(millis)
    }

    private fun buildDaysUi(days: Int?): Pair<String?, Int> {
        if (days == null) return null to Color.parseColor("#6B7280")

        val red = Color.parseColor("#EF4444")
        val orange = Color.parseColor("#FB8C00")
        val secondary = Color.parseColor("#6B7280")

        val text = if (days < 0) "-${abs(days)} days" else "in $days days"
        val color = when {
            days < 0 -> red
            days <= 7 -> orange
            else -> secondary
        }
        return text to color
    }

    private fun normalizeRupee(s: String): String {
        val t = s.trim()
        return if (t.contains("₹")) t else "₹$t"
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun safeColor(resId: Int, fallback: Int): Int {
        return try {
            ContextCompat.getColor(this, resId)
        } catch (_: Exception) {
            fallback
        }
    }

    private fun readMetaJson(docId: String): JSONObject {
        return try {
            val f = File(filesDir, "secure_docs/doc_$docId.json")
            if (!f.exists()) JSONObject() else JSONObject(f.readText())
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun toast(s: String) =
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()
}
