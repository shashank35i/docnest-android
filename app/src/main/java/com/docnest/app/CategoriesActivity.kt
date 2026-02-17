package com.docnest.app

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.databinding.ActivityCategoriesBinding
import com.docnest.app.databinding.ItemCategoryRowBinding
import org.json.JSONObject
import java.io.File
import java.util.Locale

class CategoriesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCategoriesBinding
    private lateinit var adapter: CategoriesAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCategoriesBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbarCategories)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbarCategories.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        setupRecyclerView()
        loadAndRender()
    }

    override fun onResume() {
        super.onResume()
        // ✅ Refresh counts whenever user returns (after OCR/Edit/Delete)
        loadAndRender()
    }

    private fun setupRecyclerView() {
        adapter = CategoriesAdapter(emptyList()) { clicked ->
            // Optional: open Documents screen filtered by category if you already have such screen.
            // If you don't have it, keep this no-op (still end-to-end for counts).
            // Example (only if CategoriesDocumentsActivity exists in your project):
            // startActivity(Intent(this, CategoriesDocumentsActivity::class.java).apply {
            //     putExtra("CATEGORY_KEY", clicked.key)
            //     putExtra("CATEGORY_TITLE", clicked.title)
            // })
        }

        binding.rvCategories.apply {
            layoutManager = LinearLayoutManager(this@CategoriesActivity)
            setHasFixedSize(true)
            adapter = this@CategoriesActivity.adapter
        }
    }

    private fun loadAndRender() {
        val categories = buildCategoriesFromSavedDocs()
        adapter.submit(categories)
    }

    // ----------------------------
    // Dynamic Categories from saved docs
    // ----------------------------

    data class Category(
        val key: String,
        val title: String,
        val desc: String,
        val count: Int,
        val icon: Int
    )

    private fun buildCategoriesFromSavedDocs(): List<Category> {
        val docs = DocumentStore.listDocs(this)

        var idCount = 0
        var certCount = 0
        var billCount = 0
        var financeCount = 0
        var otherCount = 0

        for (d in docs) {
            val meta = readDocMetaJson(d.docId)
            val details = runCatching { OcrDetails.fromJson(d.detailsJson) }.getOrNull()

            val bucket = categorizeDoc(meta, details)

            when (bucket) {
                "ID" -> idCount++
                "CERT" -> certCount++
                "BILL" -> billCount++
                "FIN" -> financeCount++
                else -> otherCount++
            }
        }

        // Keep your same list/order/icons/titles/descriptions
        return listOf(
            Category("ID", "ID Cards", "Passports, licenses, ID cards", idCount, R.drawable.ic_id_card),
            Category("CERT", "Certificates", "Degrees, diplomas", certCount, R.drawable.ic_certificate),
            Category("BILL", "Bills & Receipts", "Purchase bills", billCount, R.drawable.ic_bill),
            Category("FIN", "Financial Docs", "Bank statements", financeCount, R.drawable.ic_wallet),
            Category("OTHER", "Other Docs", "Miscellaneous", otherCount, R.drawable.ic_document)
        )
    }

    /**
     * Uses:
     * 1) meta["category"] if present
     * 2) OCR details fields/docType/rawText fallback
     */
    private fun categorizeDoc(meta: JSONObject, details: OcrDetails?): String {
        val cat = meta.optString("category", "")
            .trim()
            .lowercase(Locale.US)

        val docType = (details?.docType ?: "")
            .trim()
            .lowercase(Locale.US)

        val title = meta.optString("title", "")
            .trim()
            .lowercase(Locale.US)

        val raw = (details?.rawText ?: "")
            .lowercase(Locale.US)

        // --------------- Primary: category text saved ---------------
        if (cat.isNotBlank() && cat != "null") {
            if (cat.contains("id") || cat.contains("passport") || cat.contains("license") || cat.contains("aadhar") || cat.contains("pan")) return "ID"
            if (cat.contains("certificate") || cat.contains("degree") || cat.contains("diploma") || cat.contains("mark")) return "CERT"
            if (cat.contains("bill") || cat.contains("receipt") || cat.contains("invoice") || cat.contains("purchase")) return "BILL"
            if (cat.contains("finance") || cat.contains("bank") || cat.contains("emi") || cat.contains("loan") || cat.contains("statement") || cat.contains("card")) return "FIN"
        }

        // --------------- Fallback: OCR details / docType / rawText ---------------
        val hasAmount = !details?.totalAmount.isNullOrBlank()
        val hasDue = !details?.nextDueDate.isNullOrBlank()

        val looksId =
            docType.contains("id") ||
                    title.contains("id") ||
                    raw.contains("passport") ||
                    raw.contains("aadhar") ||
                    raw.contains("pan") ||
                    raw.contains("driving licence") ||
                    raw.contains("driving license")

        val looksCert =
            docType.contains("certificate") ||
                    title.contains("certificate") ||
                    raw.contains("certificate") ||
                    raw.contains("university") ||
                    raw.contains("marksheet") ||
                    raw.contains("degree") ||
                    !details?.expiryDate.isNullOrBlank()

        val looksFinance =
            docType.contains("emi") ||
                    raw.contains("emi") ||
                    raw.contains("loan") ||
                    raw.contains("bank") ||
                    raw.contains("statement") ||
                    hasDue

        val looksBill =
            hasAmount ||
                    raw.contains("invoice") ||
                    raw.contains("receipt") ||
                    raw.contains("total") ||
                    raw.contains("amount")

        return when {
            looksId -> "ID"
            looksFinance -> "FIN"
            looksBill -> "BILL"
            looksCert -> "CERT"
            else -> "OTHER"
        }
    }

    private fun readDocMetaJson(docId: String): JSONObject {
        return try {
            val f = File(filesDir, "secure_docs/doc_${docId}.json")
            if (!f.exists()) JSONObject() else JSONObject(f.readText())
        } catch (_: Exception) {
            JSONObject()
        }
    }

    // ----------------------------
    // Adapter
    // ----------------------------

    inner class CategoriesAdapter(
        private var items: List<Category>,
        private val onClick: (Category) -> Unit
    ) : RecyclerView.Adapter<CategoriesAdapter.VH>() {

        inner class VH(val binding: ItemCategoryRowBinding) :
            RecyclerView.ViewHolder(binding.root)

        fun submit(newItems: List<Category>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemCategoryRowBinding.inflate(layoutInflater, parent, false))
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            with(holder.binding) {
                tvCategoryName.text = item.title
                tvCategoryDesc.text = item.desc
                badgeCount.text = item.count.toString()
                ivCategoryIcon.setImageResource(item.icon)

                root.setOnClickListener { onClick(item) }
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
