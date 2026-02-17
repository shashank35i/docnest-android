package com.docnest.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.databinding.ActivitySearchBinding
import com.google.android.material.chip.Chip
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class SearchActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySearchBinding

    // injected results UI (NO XML change)
    private lateinit var tvResultsHeader: TextView
    private lateinit var tvEmptyResults: TextView
    private lateinit var rvResults: RecyclerView
    private lateinit var adapter: ResultsAdapter

    private var index: List<IndexedDoc> = emptyList()
    private var currentFilterLabel: String = "All"

    private val ui = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    private val prefs by lazy { getSharedPreferences("dn_search", MODE_PRIVATE) }

    companion object {
        private const val KEY_RECENTS = "recents_csv"
        private const val MAX_RECENTS = 3
        private const val MAX_RESULTS = 80
        private const val DEBOUNCE_MS = 160L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySearchBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupInjectedResultsUi()   // ✅ results section without touching XML
        setupSearchBar()
        setupChips()
        setupRecents()

        rebuildIndex()
        runSearchNow()
    }

    override fun onResume() {
        super.onResume()
        // refresh index (OCR/edit/import might have changed docs)
        rebuildIndex()
        runSearchNow()
    }

    // --------------------------------------------
    // Toolbar + Menu
    // --------------------------------------------

    private fun setupToolbar() {
        setSupportActionBar(binding.toolbarSearch)
        binding.toolbarSearch.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        binding.toolbarSearch.setOnMenuItemClickListener {
            showToolbarFilterPopup()
            true
        }
    }

    private fun showToolbarFilterPopup() {
        val popup = PopupMenu(this, binding.toolbarSearch)
        val options = listOf("All", "ID Cards", "Certificates", "Bills", "Finance")
        options.forEachIndexed { idx, t -> popup.menu.add(0, idx + 1, idx, t) }
        popup.setOnMenuItemClickListener { m ->
            selectChipByText(m.title?.toString().orEmpty())
            true
        }
        popup.show()
    }

    private fun selectChipByText(label: String) {
        val target = norm(label)
        for (i in 0 until binding.chipGroupFilter.childCount) {
            val ch = binding.chipGroupFilter.getChildAt(i) as? Chip ?: continue
            if (norm(ch.text?.toString().orEmpty()) == target) {
                ch.isChecked = true
                return
            }
        }
    }

    // --------------------------------------------
    // Search bar
    // --------------------------------------------

    private fun setupSearchBar() {
        binding.btnClear.setOnClickListener { binding.etSearchInput.setText("") }

        binding.etSearchInput.addTextChangedListener { text ->
            binding.btnClear.visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
            scheduleSearch()
        }

        binding.etSearchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearchNow(commitRecent = true)
                true
            } else false
        }
    }

    // --------------------------------------------
    // Chips
    // --------------------------------------------

    private fun setupChips() {
        for (i in 0 until binding.chipGroupFilter.childCount) {
            (binding.chipGroupFilter.getChildAt(i) as? Chip)?.isCheckable = true
        }

        val checkedId = binding.chipGroupFilter.checkedChipId
        if (checkedId != View.NO_ID) {
            currentFilterLabel =
                binding.chipGroupFilter.findViewById<Chip>(checkedId)?.text?.toString()?.trim().orEmpty()
                    .ifBlank { "All" }
        }

        binding.chipGroupFilter.setOnCheckedStateChangeListener { group, checkedIds ->
            val id = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            currentFilterLabel = group.findViewById<Chip>(id)?.text?.toString()?.trim().orEmpty().ifBlank { "All" }
            scheduleSearch()
        }
    }

    // --------------------------------------------
    // Recents
    // --------------------------------------------

    private fun setupRecents() {
        binding.recent1.setOnClickListener { setQueryAndSearch(binding.tvRecent1.text?.toString().orEmpty()) }
        binding.recent2.setOnClickListener { setQueryAndSearch(binding.tvRecent2.text?.toString().orEmpty()) }
        binding.recent3.setOnClickListener { setQueryAndSearch(binding.tvRecent3.text?.toString().orEmpty()) }

        binding.tvClearRecent.setOnClickListener {
            prefs.edit().remove(KEY_RECENTS).apply()
            renderRecents()
            runSearchNow()
        }

        renderRecents()
    }

    private fun setQueryAndSearch(q: String) {
        val text = q.trim()
        if (text.isBlank()) return
        binding.etSearchInput.setText(text)
        binding.etSearchInput.setSelection(text.length)
        runSearchNow(commitRecent = true)
    }

    private fun readRecents(): MutableList<String> {
        val csv = prefs.getString(KEY_RECENTS, "") ?: ""
        if (csv.isBlank()) return mutableListOf()
        return csv.split("||")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { norm(it) }
            .take(MAX_RECENTS)
            .toMutableList()
    }

    private fun saveRecents(list: List<String>) {
        prefs.edit().putString(KEY_RECENTS, list.take(MAX_RECENTS).joinToString("||")).apply()
    }

    private fun addRecent(q: String) {
        val list = readRecents()
        list.removeAll { norm(it) == norm(q) }
        list.add(0, q)
        saveRecents(list)
        renderRecents()
    }

    private fun renderRecents() {
        val list = readRecents()
        val hasAny = list.isNotEmpty()

        binding.tvRecentTitle.visibility = if (hasAny) View.VISIBLE else View.GONE
        binding.tvClearRecent.visibility = if (hasAny) View.VISIBLE else View.GONE

        binding.recent1.visibility = if (list.size >= 1) View.VISIBLE else View.GONE
        binding.recent2.visibility = if (list.size >= 2) View.VISIBLE else View.GONE
        binding.recent3.visibility = if (list.size >= 3) View.VISIBLE else View.GONE

        if (list.size >= 1) binding.tvRecent1.text = list[0]
        if (list.size >= 2) binding.tvRecent2.text = list[1]
        if (list.size >= 3) binding.tvRecent3.text = list[2]
    }

    private fun setRecentsVisible(show: Boolean) {
        val list = readRecents()
        val hasAny = list.isNotEmpty()

        binding.tvRecentTitle.visibility = if (show && hasAny) View.VISIBLE else View.GONE
        binding.tvClearRecent.visibility = if (show && hasAny) View.VISIBLE else View.GONE

        binding.recent1.visibility = if (show && list.size >= 1) View.VISIBLE else View.GONE
        binding.recent2.visibility = if (show && list.size >= 2) View.VISIBLE else View.GONE
        binding.recent3.visibility = if (show && list.size >= 3) View.VISIBLE else View.GONE
    }

    // --------------------------------------------
    // Inject Results UI (no XML change)
    // --------------------------------------------

    private fun setupInjectedResultsUi() {
        adapter = ResultsAdapter { row ->
            val i = Intent(this, DocumentsSecureViewActivity::class.java).apply {
                putExtra("DOC_ID", row.docId)
            }
            startActivity(i)
        }

        tvResultsHeader = TextView(this).apply {
            text = ""
            setTextColor(colorRes(R.color.text_primary, "#111827"))
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            visibility = View.GONE
            layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dpInt(18f)
            }
        }

        tvEmptyResults = TextView(this).apply {
            text = "No results found"
            setTextColor(colorRes(R.color.text_secondary, "#6B7280"))
            textSize = 13f
            visibility = View.GONE
            setPadding(0, dpInt(12f), 0, dpInt(14f))
        }

        rvResults = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@SearchActivity)
            adapter = this@SearchActivity.adapter
            isNestedScrollingEnabled = false
            itemAnimator = null
            visibility = View.GONE
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // Insert results BEFORE the last spacer view (keeps your exact styling)
        val content = binding.content
        val insertAt = max(0, content.childCount - 1)

        content.addView(tvResultsHeader, insertAt)
        content.addView(tvEmptyResults, insertAt + 1)
        content.addView(rvResults, insertAt + 2)
    }

    // --------------------------------------------
    // Index + Search (DocumentStore)
    // --------------------------------------------

    private data class MetaExtras(
        val category: String?,
        val notes: String?,
        val expiryDate: String?,
        val warrantyExpiry: String?,
        val addedOn: String?
    )

    private fun readMetaExtras(docId: String): MetaExtras {
        return try {
            val f = File(filesDir, "secure_docs/doc_$docId.json")
            if (!f.exists()) return MetaExtras(null, null, null, null, null)
            val j = JSONObject(f.readText())

            fun optClean(key: String): String? =
                j.optString(key, null)?.takeIf { !it.isNullOrBlank() && it.lowercase(Locale.US) != "null" }?.trim()

            MetaExtras(
                category = optClean("category"),
                notes = optClean("notes"),
                expiryDate = optClean("expiryDate"),
                warrantyExpiry = optClean("warrantyExpiry"),
                addedOn = optClean("addedOn")
            )
        } catch (_: Exception) {
            MetaExtras(null, null, null, null, null)
        }
    }

    private data class IndexedDoc(
        val docId: String,
        val title: String,
        val subtitle: String,
        val createdAt: Long,
        val mimeType: String?,
        val originalName: String?,
        val details: OcrDetails?,
        val category: String?,
        val notes: String?,
        val metaExpiry: String?,
        val metaWarranty: String?,
        val searchable: String
    )

    private fun rebuildIndex() {
        val docs = DocumentStore.listDocs(this)
        val out = ArrayList<IndexedDoc>(docs.size)

        for (m in docs) {
            val details = runCatching { OcrDetails.fromJson(m.detailsJson) }.getOrNull()
            val extras = readMetaExtras(m.docId)

            val searchable = buildString {
                append(m.title).append(' ')
                append(m.subtitle).append(' ')
                append(m.originalName ?: "").append(' ')
                append(m.mimeType ?: "").append(' ')
                append(extras.category ?: "").append(' ')
                append(extras.notes ?: "").append(' ')
                append(extras.expiryDate ?: "").append(' ')
                append(extras.warrantyExpiry ?: "").append(' ')
                append(extras.addedOn ?: "").append(' ')

                if (details != null) {
                    append(details.docType ?: "").append(' ')
                    append(details.productName ?: "").append(' ')
                    append(details.seller ?: "").append(' ')
                    append(details.invoiceOrSerial ?: "").append(' ')
                    append(details.totalAmount ?: "").append(' ')
                    append(details.purchaseDate ?: "").append(' ')
                    append(details.expiryDate ?: "").append(' ')
                    append(details.warrantyExpiry ?: "").append(' ')
                    append(details.nextDueDate ?: "").append(' ')
                    append(details.rawText ?: "").append(' ')
                }
            }.lowercase(Locale.US)

            out.add(
                IndexedDoc(
                    docId = m.docId,
                    title = m.title,
                    subtitle = m.subtitle,
                    createdAt = m.createdAt,
                    mimeType = m.mimeType,
                    originalName = m.originalName,
                    details = details,
                    category = extras.category,
                    notes = extras.notes,
                    metaExpiry = extras.expiryDate,
                    metaWarranty = extras.warrantyExpiry,
                    searchable = searchable
                )
            )
        }

        out.sortByDescending { it.createdAt }
        index = out
    }

    private fun scheduleSearch() {
        pending?.let { ui.removeCallbacks(it) }
        val r = Runnable { runSearchNow() }
        pending = r
        ui.postDelayed(r, DEBOUNCE_MS)
    }

    private fun runSearchNow(commitRecent: Boolean = false) {
        val query = binding.etSearchInput.text?.toString()?.trim().orEmpty()
        val filter = currentFilterLabel.trim().ifBlank { "All" }

        if (commitRecent && query.isNotBlank()) addRecent(query)

        val showRecents = query.isBlank()
        setRecentsVisible(showRecents)

        if (showRecents) {
            tvResultsHeader.visibility = View.GONE
            tvEmptyResults.visibility = View.GONE
            rvResults.visibility = View.GONE
            adapter.setHighlightQuery("")
            adapter.submitList(emptyList())
            return
        }

        val results = computeResults(query, filter).take(MAX_RESULTS)

        tvResultsHeader.text = "Results • ${results.size}"
        tvResultsHeader.visibility = View.VISIBLE

        adapter.setHighlightQuery(query)
        adapter.submitList(results)

        val empty = results.isEmpty()
        tvEmptyResults.visibility = if (empty) View.VISIBLE else View.GONE
        rvResults.visibility = if (empty) View.GONE else View.VISIBLE
    }

    // --------------------------------------------
    // Professional scoring + filtering
    // --------------------------------------------

    private data class ScoredDoc(val score: Int, val doc: IndexedDoc)

    private fun computeResults(query: String, filterLabel: String): List<SearchRow> {
        val q = norm(query)
        val tokens = q.split(" ")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val f = norm(filterLabel)

        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L

        val scored = ArrayList<ScoredDoc>()

        // iterate index (already built from DocumentStore)
        for (d in index) {
            if (!matchesChipFilter(d, f)) continue

            val s = d.searchable // already lowercased

            // ✅ token match rule:
            // - 0 tokens => allow
            // - 1-2 tokens => require ALL
            // - >=3 tokens => require at least 2 hits
            var tokenHits = 0
            for (t in tokens) {
                if (s.contains(t)) tokenHits++
            }

            val requiredHits = when {
                tokens.isEmpty() -> 0
                tokens.size <= 2 -> tokens.size
                else -> 2
            }

            if (tokens.isNotEmpty() && tokenHits < requiredHits) continue

            var score = 0

            val titleN = norm(d.title)
            val catN = norm(d.category ?: "")
            val dtN = norm(d.details?.docType ?: "")
            val rawN = norm(d.details?.rawText ?: "")

            // strong title exact-ish
            if (q.isNotBlank() && titleN.contains(q)) score += 70

            // per-token boosts (manual loop avoids sumOf overload ambiguity)
            for (t in tokens) {
                if (titleN.contains(t)) score += 12
                if (catN.contains(t) || dtN.contains(t)) score += 6
                if (rawN.contains(t)) score += 2
            }

            // strong hints
            if (hasBill(d)) score += 6
            if (hasAnyExpiry(d)) score += 6
            if (isPdf(d)) score += 4

            // ✅ recency bias (real "newer is better")
            val ageDays = ((now - d.createdAt).coerceAtLeast(0L) / dayMs).toInt()
            val recencyBoost = if (ageDays < 30) (30 - ageDays) / 3 else 0
            score += recencyBoost

            scored.add(ScoredDoc(score, d))
        }

        scored.sortWith(
            compareByDescending<ScoredDoc> { it.score }
                .thenByDescending { it.doc.createdAt }
        )

        val out = ArrayList<SearchRow>(scored.size)
        for (sd in scored) {
            val d = sd.doc
            out.add(
                SearchRow(
                    docId = d.docId,
                    title = d.title.ifBlank { "Document" },
                    subtitle = buildSubtitleForRow(d),
                    pill = buildPill(d),
                    badge = buildBadge(d)
                )
            )
        }
        return out
    }


    private fun buildSubtitleForRow(d: IndexedDoc): String {
        val det = d.details

        // ✅ FIX: expiryDate OR warrantyExpiry (and meta fallback)
        val exp = det?.expiryDate?.takeIf { !it.isNullOrBlank() }
            ?: det?.warrantyExpiry?.takeIf { !it.isNullOrBlank() }
            ?: d.metaExpiry?.takeIf { !it.isNullOrBlank() }
            ?: d.metaWarranty?.takeIf { !it.isNullOrBlank() }

        val due = det?.nextDueDate?.takeIf { !it.isNullOrBlank() }
        val amt = det?.totalAmount?.takeIf { !it.isNullOrBlank() }
        val seller = det?.seller?.takeIf { !it.isNullOrBlank() }

        return when {
            !due.isNullOrBlank() -> "Next due on $due"
            !exp.isNullOrBlank() -> "Expires on $exp"
            !amt.isNullOrBlank() -> if (!seller.isNullOrBlank()) "Amount $amt • $seller" else "Amount $amt"
            !d.category.isNullOrBlank() -> d.category!!
            !d.subtitle.isNullOrBlank() -> d.subtitle
            else -> "Saved"
        }
    }

    private fun buildPill(d: IndexedDoc): String {
        val f = norm(currentFilterLabel)
        return when {
            f == "finance" -> "FINANCE"
            hasBill(d) -> "BILL"
            hasAnyExpiry(d) -> "EXPIRY"
            isPdf(d) -> "PDF"
            else -> "DOC"
        }
    }

    private fun buildBadge(d: IndexedDoc): String {
        val cat = norm(d.category ?: "")
        val dt = norm(d.details?.docType ?: "")
        val title = norm(d.title)
        val raw = norm(d.details?.rawText ?: "")

        return when {
            isPdf(d) -> "PDF"
            cat.contains("id") || dt.contains("id") || title.contains("id") || raw.contains("identity") -> "ID"
            cat.contains("certificate") || dt.contains("certificate") || title.contains("certificate") -> "CER"
            norm(currentFilterLabel) == "finance" || raw.contains("emi") || title.contains("emi") || dt.contains("emi") -> "₹"
            hasBill(d) -> "₹"
            else -> "IMG"
        }
    }

    private fun hasBill(d: IndexedDoc): Boolean {
        val det = d.details
        val raw = norm(det?.rawText ?: "")
        return !det?.totalAmount.isNullOrBlank() || raw.contains("invoice") || raw.contains("total") || raw.contains("amount")
    }

    private fun hasAnyExpiry(d: IndexedDoc): Boolean {
        val det = d.details
        return !det?.expiryDate.isNullOrBlank() ||
                !det?.warrantyExpiry.isNullOrBlank() ||
                !d.metaExpiry.isNullOrBlank() ||
                !d.metaWarranty.isNullOrBlank()
    }

    private fun isPdf(d: IndexedDoc): Boolean =
        (d.mimeType ?: "").lowercase(Locale.US) == "application/pdf" ||
                (d.originalName ?: "").lowercase(Locale.US).endsWith(".pdf")

    /**
     * Matches your chip texts:
     * All / ID Cards / Certificates / Bills / Finance
     */
    private fun matchesChipFilter(doc: IndexedDoc, chipLower: String): Boolean {
        if (chipLower.isBlank() || chipLower == "all") return true

        val det = doc.details
        val cat = norm(doc.category ?: "")
        val dt = norm(det?.docType ?: "")
        val title = norm(doc.title)
        val raw = norm(det?.rawText ?: "")

        return when (chipLower) {
            "bills" -> hasBill(doc) || !det?.nextDueDate.isNullOrBlank()
            "finance" -> raw.contains("emi") || title.contains("emi") || dt.contains("emi") || cat.contains("finance")
            "certificates" -> cat.contains("certificate") || dt.contains("certificate") || title.contains("certificate")
            "id cards" -> cat.contains("id") || dt.contains("id") || title.contains("id") || raw.contains("identity")
            else -> cat == chipLower || dt == chipLower
        }
    }

    private fun norm(s: String): String =
        s.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")

    // --------------------------------------------
    // Adapter (uses XML row layout for big-app look)
    // --------------------------------------------

    data class SearchRow(
        val docId: String,
        val title: String,
        val subtitle: String,
        val pill: String,
        val badge: String
    )

    class ResultsAdapter(
        private val onClick: (SearchRow) -> Unit
    ) : ListAdapter<SearchRow, ResultsAdapter.VH>(DIFF) {

        private var highlightQuery: String = ""

        fun setHighlightQuery(q: String) {
            highlightQuery = q.trim()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_search_result_premium, parent, false)
            return VH(v, onClick)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.bind(getItem(position), highlightQuery)
        }

        class VH(itemView: View, private val onClick: (SearchRow) -> Unit) : RecyclerView.ViewHolder(itemView) {
            private val tvBadge: TextView = itemView.findViewById(R.id.tvBadge)
            private val tvTitle: TextView = itemView.findViewById(R.id.tvTitle)
            private val tvSubtitle: TextView = itemView.findViewById(R.id.tvSubtitle)
            private val tvPill: TextView = itemView.findViewById(R.id.tvPill)

            fun bind(row: SearchRow, q: String) {
                tvBadge.text = row.badge

                tvTitle.text = highlight(tvTitle, row.title, q)
                tvSubtitle.text = highlight(tvSubtitle, row.subtitle, q)

                tvPill.text = row.pill
                stylePill(tvPill, row.pill)

                itemView.setOnClickListener { onClick(row) }
            }

            private fun stylePill(tv: TextView, pill: String) {
                val ctx = tv.context

                val bg = when (pill.uppercase(Locale.US)) {
                    "BILL" -> Color.parseColor("#10B981")
                    "EXPIRY" -> Color.parseColor("#FB8C00")
                    "PDF" -> Color.parseColor("#6366F1")
                    "FINANCE" -> Color.parseColor("#EF4444")
                    else -> Color.parseColor("#111827")
                }

                // ✅ Use rounded drawable background (keeps curved corners)
                tv.setBackgroundResource(R.drawable.bg_pill_rounded)

                // ✅ Tint the drawable instead of setBackgroundColor()
                tv.background?.mutate()?.setTint(bg)

                // ✅ Ensure padding looks like a pill (in case XML is inconsistent)
                val padH = (10 * ctx.resources.displayMetrics.density).toInt()
                val padV = (6 * ctx.resources.displayMetrics.density).toInt()
                tv.setPadding(padH, padV, padH, padV)
            }


            private fun highlight(target: TextView, text: String, q: String): CharSequence {
                val query = q.trim()
                if (query.isBlank()) return text
                val nText = text.lowercase(Locale.US)
                val nQ = query.lowercase(Locale.US)

                val idx = nText.indexOf(nQ)
                if (idx < 0) return text

                val primary = runCatching {
                    ContextCompat.getColor(target.context, R.color.text_primary)
                }.getOrDefault(Color.parseColor("#111827"))

                return SpannableString(text).apply {
                    setSpan(StyleSpan(Typeface.BOLD), idx, idx + nQ.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(primary), idx, idx + nQ.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<SearchRow>() {
                override fun areItemsTheSame(o: SearchRow, n: SearchRow) = o.docId == n.docId
                override fun areContentsTheSame(o: SearchRow, n: SearchRow) = o == n
            }
        }
    }

    // --------------------------------------------
    // Small helpers
    // --------------------------------------------

    private fun dpInt(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    private fun colorRes(resId: Int, fallbackHex: String): Int {
        return try {
            ContextCompat.getColor(this, resId)
        } catch (_: Exception) {
            Color.parseColor(fallbackHex)
        }
    }
}
