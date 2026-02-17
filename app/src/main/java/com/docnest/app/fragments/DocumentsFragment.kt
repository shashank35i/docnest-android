package com.docnest.app.fragments

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.children
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.DocumentStore
import com.docnest.app.DocumentsSecureViewActivity
import com.docnest.app.QuickActionsBottomSheet
import com.docnest.app.R
import com.docnest.app.RemindersScheduler
import com.docnest.app.SearchActivity
import com.docnest.app.databinding.FragmentDocumentsBinding
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class DocumentsFragment : Fragment(R.layout.fragment_documents) {

    private var _binding: FragmentDocumentsBinding? = null
    private val binding get() = _binding!!
    private var emptyView: TextView? = null

    private var allDocs: List<DocumentStore.DocMeta> = emptyList()
    private var currentFilter = "All"
    private var isGrid = false

    private lateinit var adapter: ListAdapter<DocumentStore.DocMeta, RecyclerView.ViewHolder>

    private var expiryCache: Map<String, Long?> = emptyMap()

    private val DOC_DIFF = object : DiffUtil.ItemCallback<DocumentStore.DocMeta>() {
        override fun areItemsTheSame(a: DocumentStore.DocMeta, b: DocumentStore.DocMeta): Boolean {
            return a.docId == b.docId
        }

        override fun areContentsTheSame(a: DocumentStore.DocMeta, b: DocumentStore.DocMeta): Boolean {
            return a.docId == b.docId &&
                    a.title == b.title &&
                    a.subtitle == b.subtitle &&
                    a.createdAt == b.createdAt &&
                    a.imageUri.toString() == b.imageUri.toString() &&
                    (a.mimeType ?: "") == (b.mimeType ?: "") &&
                    (a.originalName ?: "") == (b.originalName ?: "") &&
                    a.detailsJson == b.detailsJson
        }
    }

    private interface BinderVH {
        fun bind(row: DocumentStore.DocMeta)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentDocumentsBinding.bind(view)

        binding.fabAddDoc.setOnClickListener { openQuickActionsBottomSheet() }

        setupToolbar()
        setupChipsPerfect()
        setupRecycler()
    }

    override fun onResume() {
        super.onResume()
        loadDocs()
    }

    private fun openQuickActionsBottomSheet() {
        QuickActionsBottomSheet().show(parentFragmentManager, "QuickActions")
    }

    private fun ensureEmptyView() {
        if (emptyView != null) return

        val tv = TextView(requireContext()).apply {
            text = "No documents yet.\nTap + to add your first document."
            setTextColor(Color.parseColor("#6B7280"))
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            visibility = View.GONE
            setPadding(dp(24), dp(24), dp(24), dp(24))

            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        (binding.root as ViewGroup).addView(tv)
        emptyView = tv
    }

    private fun setupToolbar() {
        binding.toolbarDocuments.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_search -> {
                    startActivity(Intent(requireContext(), SearchActivity::class.java))
                    true
                }
                R.id.action_grid -> {
                    toggleGrid()
                    true
                }
                else -> false
            }
        }
    }

    private fun toggleGrid() {
        isGrid = !isGrid

        binding.rvDocs.layoutManager =
            if (isGrid) GridLayoutManager(requireContext(), 2)
            else LinearLayoutManager(requireContext())

        adapter.notifyDataSetChanged()
        render()
    }

    private fun setupChipsPerfect() {
        binding.chipGroup.isSingleSelection = true

        val checkedBg = Color.parseColor("#E8F1FF")
        val checkedText = Color.parseColor("#1E7DF2")
        val checkedStroke = Color.parseColor("#B7D3FF")

        val normalBg = Color.WHITE
        val normalText = Color.parseColor("#111827")
        val normalStroke = Color.parseColor("#E6EAF2")

        val bgStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(checkedBg, normalBg)
        )
        val textStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(checkedText, normalText)
        )
        val strokeStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(checkedStroke, normalStroke)
        )

        binding.chipGroup.children.filterIsInstance<Chip>().forEach { chip ->
            chip.isCheckable = true
            chip.isClickable = true
            chip.isCheckedIconVisible = false

            chip.chipBackgroundColor = bgStates
            chip.setTextColor(textStates)
            chip.chipStrokeColor = strokeStates
            chip.chipStrokeWidth = dp(1).toFloat()

            chip.chipCornerRadius = dp(18).toFloat()
            chip.minHeight = dp(36)

            chip.textSize = 13f
            chip.setTypeface(chip.typeface, Typeface.BOLD)
            chip.setEnsureMinTouchTargetSize(false)

            val px = dp(14)
            chip.setPadding(px, 0, px, 0)
        }

        if (binding.chipGroup.checkedChipId == View.NO_ID) {
            (binding.chipGroup.children.firstOrNull() as? Chip)?.isChecked = true
        }

        currentFilter = selectedChipText().ifBlank { "All" }

        binding.chipGroup.setOnCheckedStateChangeListener { _, _ ->
            currentFilter = selectedChipText().ifBlank { "All" }
            render()
        }
    }

    private fun selectedChipText(): String {
        return binding.chipGroup.children
            .filterIsInstance<Chip>()
            .firstOrNull { it.isChecked }
            ?.text?.toString()
            ?.trim()
            .orEmpty()
    }

    private fun setupRecycler() {
        adapter = object : ListAdapter<DocumentStore.DocMeta, RecyclerView.ViewHolder>(DOC_DIFF) {

            override fun getItemViewType(position: Int): Int = if (isGrid) 2 else 1

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                return if (viewType == 2) buildGridVH(parent) else buildListVH(parent)
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val row = getItem(position)
                (holder as? BinderVH)?.bind(row)
            }
        }

        binding.rvDocs.layoutManager = LinearLayoutManager(requireContext())
        binding.rvDocs.adapter = adapter
    }

    private fun loadDocs() {
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val docs = runCatching { DocumentStore.listDocs(requireContext()) }.getOrElse { emptyList() }

                val cache = HashMap<String, Long?>()
                docs.forEach { m ->
                    val metaJson = readMetaFileJson(m.docId)
                    val expiryMillis = extractExpiryMillis(metaJson, m.detailsJson)
                    cache[m.docId] = expiryMillis
                }

                Pair(docs, cache)
            }

            allDocs = result.first
            expiryCache = result.second
            render()
        }
    }

    private fun render() {
        ensureEmptyView()

        val filtered = applyFilter(allDocs, currentFilter)

        if (filtered.isEmpty()) {
            binding.rvDocs.visibility = View.GONE
            emptyView?.visibility = View.VISIBLE
            return
        }

        emptyView?.visibility = View.GONE
        binding.rvDocs.visibility = View.VISIBLE
        adapter.submitList(filtered)
    }

    private fun extractDocType(detailsJson: String): String {
        return try {
            val o = JSONObject(detailsJson)
            o.optString("docType", "").trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun applyFilter(list: List<DocumentStore.DocMeta>, filter: String): List<DocumentStore.DocMeta> {
        val f = filter.lowercase(Locale.US)

        return when (f) {
            "all" -> list

            "id cards", "id" -> list.filter {
                val dt = extractDocType(it.detailsJson).lowercase(Locale.US)
                val title = it.title.lowercase(Locale.US)
                dt.contains("id") || dt.contains("aadhaar") || dt.contains("pan") || dt.contains("passport") ||
                        title.contains("aadhaar") || title.contains("pan") || title.contains("passport") || title.contains("id")
            }

            "certificates" -> list.filter {
                val dt = extractDocType(it.detailsJson).lowercase(Locale.US)
                val title = it.title.lowercase(Locale.US)
                dt.contains("certificate") || title.contains("certificate")
            }

            "bills" -> list.filter {
                val dt = extractDocType(it.detailsJson).lowercase(Locale.US)
                val title = it.title.lowercase(Locale.US)
                dt.contains("bill") || dt.contains("invoice") || dt.contains("receipt") ||
                        dt.contains("college") || dt.contains("emi") ||
                        title.contains("bill") || title.contains("invoice") || title.contains("receipt") || title.contains("emi")
            }

            "files" -> list.filter {
                val dt = extractDocType(it.detailsJson).lowercase(Locale.US)
                val title = it.title.lowercase(Locale.US)
                dt.isBlank() || dt.contains("generic") || dt.contains("file") || dt.contains("document") ||
                        (!title.contains("bill") && !title.contains("certificate") && !title.contains("passport"))
            }

            else -> list
        }
    }

    private fun openDoc(row: DocumentStore.DocMeta) {
        val i = Intent(requireContext(), DocumentsSecureViewActivity::class.java).apply {
            putExtra("DOC_ID", row.docId)
            putExtra("SAVED_URI", row.imageUri.toString())
        }
        startActivity(i)
    }

    private fun launchShare(row: DocumentStore.DocMeta) {
        val intent = Intent(requireContext(), com.docnest.app.ShareDocumentActivity::class.java).apply {
            putExtra(com.docnest.app.ShareDocumentActivity.EXTRA_DOC_ID, row.docId)
            putExtra(com.docnest.app.ShareDocumentActivity.EXTRA_TITLE, row.title)
            putExtra(com.docnest.app.ShareDocumentActivity.EXTRA_FILE_URI, row.imageUri.toString())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
    }

    private fun showRowMenu(anchor: View, row: DocumentStore.DocMeta) {
        val pm = PopupMenu(requireContext(), anchor)
        pm.menu.add("Open")
        pm.menu.add("Share")
        pm.menu.add("Delete")

        pm.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "Open" -> openDoc(row)

                "Share" -> launchShare(row)

                "Delete" -> {
                    confirmAndDelete(row)
                }
            }
            true
        }
        pm.show()
    }

    private fun confirmAndDelete(row: DocumentStore.DocMeta) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete document?")
            .setMessage("This will permanently remove this document from your vault.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) { deleteDocInternal(row.docId) }
                    if (ok) {
                        Toast.makeText(requireContext(), "Deleted", Toast.LENGTH_SHORT).show()
                        loadDocs()
                    } else {
                        Toast.makeText(requireContext(), "Delete failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun deleteDocInternal(docId: String): Boolean {
        return try {
            val dir = File(requireContext().filesDir, "secure_docs")
            if (!dir.exists()) return false

            var deletedAny = false

            val meta = File(dir, "doc_$docId.json")
            if (meta.exists()) deletedAny = meta.delete() || deletedAny

            dir.listFiles { f ->
                f.isFile && f.name.startsWith("doc_$docId.") && !f.name.endsWith(".json")
            }?.forEach { f ->
                deletedAny = f.delete() || deletedAny
            }

            RemindersScheduler.onDocsChanged(requireContext().applicationContext)
            deletedAny
        } catch (_: Exception) {
            false
        }
    }

    private fun buildListVH(parent: ViewGroup): RecyclerView.ViewHolder {
        val itemView = buildListCard(parent)

        return object : RecyclerView.ViewHolder(itemView), BinderVH {

            private val iconWrap: FrameLayout = itemView.findViewById(Ids.iconWrap)
            private val icon: ImageView = itemView.findViewById(Ids.icon)
            private val tvTitle: TextView = itemView.findViewById(Ids.title)
            private val tvSub: TextView = itemView.findViewById(Ids.sub)
            private val tvStatus: TextView = itemView.findViewById(Ids.statusText)
            private val ivStatus: ImageView = itemView.findViewById(Ids.statusIcon)
            private val ivLock: ImageView = itemView.findViewById(Ids.lock)
            private val ivMenu: ImageView = itemView.findViewById(Ids.menu)

            override fun bind(row: DocumentStore.DocMeta) {
                tvTitle.text = row.title.ifBlank { "Document" }
                tvSub.text = "Added ${fmtDate(row.createdAt)}"

                val mime = (row.mimeType ?: "").lowercase(Locale.US)
                val isPdf = mime.contains("pdf")
                val isImage = mime.startsWith("image/") || looksLikeImage(row.imageUri)

                val style = iconStyle(row.detailsJson, row.title)
                iconWrap.background = roundBg(style.bg, dpF(12))

                icon.setImageURI(null)
                icon.clearColorFilter()

                if (isImage) {
                    icon.scaleType = ImageView.ScaleType.FIT_CENTER
                    icon.setPadding(0, 0, 0, 0)
                    runCatching { icon.setImageURI(row.imageUri) }.onFailure {
                        icon.scaleType = ImageView.ScaleType.FIT_CENTER
                        icon.setPadding(dp(6), dp(6), dp(6), dp(6))
                        icon.setImageResource(R.drawable.ic_image)
                    }
                } else {
                    icon.scaleType = ImageView.ScaleType.CENTER_INSIDE
                    icon.setPadding(dp(6), dp(6), dp(6), dp(6))
                    icon.setImageResource(if (isPdf) R.drawable.ic_pdf else style.iconRes)
                    style.tint?.let { icon.setColorFilter(it) }
                }

                ivLock.visibility = View.VISIBLE

                val expiryMillis = expiryCache[row.docId]
                val st = statusFromExpiry(expiryMillis)

                if (st == null) {
                    ivStatus.visibility = View.GONE
                    tvStatus.visibility = View.GONE
                } else {
                    ivStatus.visibility = View.VISIBLE
                    tvStatus.visibility = View.VISIBLE
                    ivStatus.setImageResource(st.icon)
                    ivStatus.setColorFilter(st.color)
                    tvStatus.text = st.text
                    tvStatus.setTextColor(st.color)
                }

                itemView.setOnClickListener { openDoc(row) }
                ivMenu.setOnClickListener { showRowMenu(ivMenu, row) }
            }
        }
    }

    private fun buildGridVH(parent: ViewGroup): RecyclerView.ViewHolder {
        val itemView = buildGridCard(parent)

        return object : RecyclerView.ViewHolder(itemView), BinderVH {

            private val iconWrap: FrameLayout = itemView.findViewById(Ids.gIconWrap)
            private val icon: ImageView = itemView.findViewById(Ids.gIcon)
            private val tvTitle: TextView = itemView.findViewById(Ids.gTitle)
            private val tvDate: TextView = itemView.findViewById(Ids.gDate)

            override fun bind(row: DocumentStore.DocMeta) {
                tvTitle.text = row.title.ifBlank { "Document" }
                tvDate.text = shortDate(row.createdAt)

                val mime = (row.mimeType ?: "").lowercase(Locale.US)
                val isPdf = mime.contains("pdf")
                val isImage = mime.startsWith("image/") || looksLikeImage(row.imageUri)

                val style = iconStyle(row.detailsJson, row.title)
                iconWrap.background = roundBg(style.bg, dpF(12))

                icon.setImageURI(null)
                icon.clearColorFilter()

                if (isImage) {
                    icon.scaleType = ImageView.ScaleType.FIT_CENTER
                    icon.setPadding(0, 0, 0, 0)
                    runCatching { icon.setImageURI(row.imageUri) }.onFailure {
                        icon.scaleType = ImageView.ScaleType.FIT_CENTER
                        icon.setPadding(dp(6), dp(6), dp(6), dp(6))
                        icon.setImageResource(R.drawable.ic_image)
                    }
                } else {
                    icon.scaleType = ImageView.ScaleType.CENTER_INSIDE
                    icon.setPadding(dp(6), dp(6), dp(6), dp(6))
                    icon.setImageResource(if (isPdf) R.drawable.ic_pdf else style.iconRes)
                    style.tint?.let { icon.setColorFilter(it) }
                }

                itemView.setOnClickListener { openDoc(row) }
            }
        }
    }

    private fun buildListCard(parent: ViewGroup): View {
        val ctx = parent.context

        val card = MaterialCardView(ctx).apply {
            radius = dpF(16)
            cardElevation = dpF(3)
            setCardBackgroundColor(Color.WHITE)
            strokeWidth = dp(1)
            strokeColor = Color.parseColor("#E6EAF2")

            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(14)
            setPadding(p, p, p, p)
        }

        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val iconWrap = FrameLayout(ctx).apply {
            id = Ids.iconWrap
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            background = roundBg(Color.parseColor("#EAF2FF"), dpF(12))
            clipToOutline = true
        }

        val icon = ImageView(ctx).apply {
            id = Ids.icon
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageResource(R.drawable.ic_document)
            setColorFilter(Color.parseColor("#1E7DF2"))
        }
        iconWrap.addView(icon)

        val mid = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(12)
            }
        }

        val title = TextView(ctx).apply {
            id = Ids.title
            text = "Document"
            setTextColor(Color.parseColor("#111827"))
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
        }

        val sub = TextView(ctx).apply {
            id = Ids.sub
            text = "Added"
            setTextColor(Color.parseColor("#6B7280"))
            textSize = 12f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) }
        }

        val statusRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }

        val statusIcon = ImageView(ctx).apply {
            id = Ids.statusIcon
            layoutParams = LinearLayout.LayoutParams(dp(14), dp(14))
            setImageResource(R.drawable.ic_check)
            setColorFilter(Color.parseColor("#16A34A"))
        }

        val statusText = TextView(ctx).apply {
            id = Ids.statusText
            text = "Valid"
            setTextColor(Color.parseColor("#16A34A"))
            textSize = 12f
            setPadding(dp(6), 0, 0, 0)
        }

        statusRow.addView(statusIcon)
        statusRow.addView(statusText)

        mid.addView(title)
        mid.addView(sub)
        mid.addView(statusRow)

        val lock = ImageView(ctx).apply {
            id = Ids.lock
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(10) }
            setImageResource(R.drawable.ic_lock)
            setColorFilter(Color.parseColor("#16A34A"))
        }

        val menu = ImageView(ctx).apply {
            id = Ids.menu
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
            setImageResource(R.drawable.ic_more_vertical)
            setColorFilter(Color.parseColor("#6B7280"))
        }

        topRow.addView(iconWrap)
        topRow.addView(mid)
        topRow.addView(lock)
        topRow.addView(menu)

        root.addView(topRow)
        card.addView(root)
        return card
    }

    private fun buildGridCard(parent: ViewGroup): View {
        val ctx = parent.context

        val card = MaterialCardView(ctx).apply {
            radius = dpF(16)
            cardElevation = dpF(3)
            setCardBackgroundColor(Color.WHITE)
            strokeWidth = dp(1)
            strokeColor = Color.parseColor("#E6EAF2")

            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply {
                val m = dp(6)
                setMargins(m, m, m, m)
            }
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(14)
            setPadding(p, p, p, p)
        }

        val iconWrap = FrameLayout(ctx).apply {
            id = Ids.gIconWrap
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
            background = roundBg(Color.parseColor("#EAF2FF"), dpF(12))
            clipToOutline = true
        }

        val icon = ImageView(ctx).apply {
            id = Ids.gIcon
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageResource(R.drawable.ic_document)
            setColorFilter(Color.parseColor("#1E7DF2"))
        }
        iconWrap.addView(icon)

        val title = TextView(ctx).apply {
            id = Ids.gTitle
            text = "Document"
            setTextColor(Color.parseColor("#111827"))
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

        val date = TextView(ctx).apply {
            id = Ids.gDate
            text = "Jan 1"
            setTextColor(Color.parseColor("#6B7280"))
            textSize = 12f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }

        root.addView(iconWrap)
        root.addView(title)
        root.addView(date)
        card.addView(root)

        return card
    }

    private data class IconStyle(val bg: Int, val iconRes: Int, val tint: Int?)

    private fun iconStyle(detailsJson: String, titleRaw: String): IconStyle {
        val dt = extractDocType(detailsJson).lowercase(Locale.US)
        val title = titleRaw.lowercase(Locale.US)

        return when {
            title.contains("passport") || dt.contains("id") || dt.contains("aadhaar") || dt.contains("pan") ->
                IconStyle(Color.parseColor("#EAF2FF"), R.drawable.ic_document, Color.parseColor("#1E7DF2"))

            dt.contains("certificate") || title.contains("certificate") ->
                IconStyle(Color.parseColor("#F1E9FF"), R.drawable.ic_document, Color.parseColor("#7C3AED"))

            dt.contains("bill") || dt.contains("invoice") || title.contains("bill") || title.contains("invoice") ->
                IconStyle(Color.parseColor("#E7F7F2"), R.drawable.ic_document, Color.parseColor("#0F766E"))

            else ->
                IconStyle(Color.parseColor("#EAF2FF"), R.drawable.ic_document, Color.parseColor("#1E7DF2"))
        }
    }

    private data class StatusUi(val text: String, val icon: Int, val color: Int)

    private fun statusFromExpiry(expiryMillis: Long?): StatusUi? {
        if (expiryMillis == null) return null

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStart = cal.timeInMillis
        val dayMs = 24L * 60L * 60L * 1000L
        val deltaDays = ((expiryMillis - todayStart) / dayMs).toInt() // 0 = today, -1 = yesterday

        return when {
            deltaDays < 0 -> StatusUi(
                text = "Expired ${kotlin.math.abs(deltaDays)}d ago",
                icon = android.R.drawable.ic_dialog_alert,
                color = Color.parseColor("#EF4444")
            )
            deltaDays == 0 -> StatusUi(
                text = "Due today",
                icon = android.R.drawable.ic_dialog_alert,
                color = Color.parseColor("#F59E0B")
            )
            deltaDays == 1 -> StatusUi(
                text = "Due tomorrow",
                icon = android.R.drawable.ic_dialog_alert,
                color = Color.parseColor("#F59E0B")
            )
            deltaDays in 2..7 -> StatusUi(
                text = "Due in ${deltaDays}d",
                icon = android.R.drawable.ic_dialog_alert,
                color = Color.parseColor("#F59E0B")
            )
            else -> StatusUi(
                text = "Valid",
                icon = R.drawable.ic_check,
                color = Color.parseColor("#16A34A")
            )
        }
    }

    private fun readMetaFileJson(docId: String): JSONObject? {
        return try {
            val dir = File(requireContext().filesDir, "secure_docs")
            val f = File(dir, "doc_$docId.json")
            if (!f.exists()) return null
            JSONObject(f.readText())
        } catch (_: Exception) {
            null
        }
    }

    private fun extractExpiryMillis(metaJson: JSONObject?, detailsJson: String): Long? {
        val fromMeta = metaJson?.let { extractExpiryStringFromJson(it) }?.takeIf { it.isNotBlank() }
        parseDateToMillis(fromMeta)?.let { return it }

        val fromDetails = runCatching { JSONObject(detailsJson) }.getOrNull()
            ?.let { extractExpiryStringFromJson(it) }
            ?.takeIf { it.isNotBlank() }

        return parseDateToMillis(fromDetails)
    }

    private fun extractExpiryStringFromJson(o: JSONObject): String {
        val a = o.optString("expiryDate", "").trim()
        if (a.isNotBlank() && a.lowercase(Locale.US) != "null") return a

        val b = o.optString("warrantyExpiry", "").trim()
        if (b.isNotBlank() && b.lowercase(Locale.US) != "null") return b

        val c = o.optString("expiresOn", "").trim()
        if (c.isNotBlank() && c.lowercase(Locale.US) != "null") return c

        val d = o.optString("expiry", "").trim()
        if (d.isNotBlank() && d.lowercase(Locale.US) != "null") return d

        return ""
    }

    private fun parseDateToMillis(raw: String?): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isBlank() || s.lowercase(Locale.US) == "null") return null

        val candidate = s.replace('.', '-').replace('/', '-')

        val formats = arrayOf(
            "yyyy-MM-dd",
            "dd-MM-yyyy",
            "MM-dd-yyyy",
            "dd-MMM-yyyy",
            "MMM-dd-yyyy",
            "MMM d, yyyy",
            "d MMM yyyy"
        )

        for (f in formats) {
            try {
                val sdf = SimpleDateFormat(f, Locale.US).apply { isLenient = false }
                val date = sdf.parse(candidate) ?: continue
                val cal = Calendar.getInstance()
                cal.time = date
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                return cal.timeInMillis
            } catch (_: Exception) { }
        }

        return null
    }

    private fun looksLikeImage(uri: Uri): Boolean {
        val s = uri.toString().lowercase(Locale.US)
        return s.contains(".jpg") || s.contains(".jpeg") || s.contains(".png") || s.contains(".webp")
    }

    private fun fmtDate(ts: Long): String {
        return if (ts > 0) DateFormat.format("MMM d, yyyy", ts).toString() else "—"
    }

    private fun shortDate(ts: Long): String {
        return if (ts > 0) DateFormat.format("MMM d", ts).toString() else "—"
    }

    private fun roundBg(color: Int, radius: Float): android.graphics.drawable.GradientDrawable {
        return android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(color)
        }
    }

    private object Ids {
        val iconWrap = View.generateViewId()
        val icon = View.generateViewId()
        val title = View.generateViewId()
        val sub = View.generateViewId()
        val statusIcon = View.generateViewId()
        val statusText = View.generateViewId()
        val lock = View.generateViewId()
        val menu = View.generateViewId()

        val gIconWrap = View.generateViewId()
        val gIcon = View.generateViewId()
        val gTitle = View.generateViewId()
        val gDate = View.generateViewId()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dpF(v: Int): Float = (v * resources.displayMetrics.density)

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
