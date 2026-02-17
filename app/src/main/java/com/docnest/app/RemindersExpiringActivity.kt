package com.docnest.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.cardview.widget.CardView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.graphics.drawable.DrawableCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.databinding.ActivityRemindersExpiringBinding
import com.google.android.material.tabs.TabLayout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

class RemindersExpiringActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemindersExpiringBinding
    private lateinit var adapter: ExpiringReminderAdapter

    private var fullList: List<ExpiringReminderItem> = emptyList()

    private enum class TimeFilter { ALL, WEEK, MONTH }
    private var timeFilter: TimeFilter = TimeFilter.ALL

    private var tagFilter: ExpiringTag? = null

    private companion object {
        const val MENU_FILTER = 2001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRemindersExpiringBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupRecyclerView()
        setupTabs()

        loadFromStoreAndRender()
    }

    override fun onResume() {
        super.onResume()
        loadFromStoreAndRender()
    }

    private fun setupToolbar() {
        setSupportActionBar(binding.toolbarExpiring)
        supportActionBar?.title = "Expiring Soon" // no string resource needed

        // Keep your icon, tint it black
        binding.toolbarExpiring.setNavigationIcon(R.drawable.ic_back_arrow)
        binding.toolbarExpiring.setTitleTextColor(Color.parseColor("#111827"))
        binding.toolbarExpiring.navigationIcon?.setTint(Color.parseColor("#111827"))
        binding.toolbarExpiring.overflowIcon?.setTint(Color.parseColor("#111827"))

        binding.toolbarExpiring.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // Add filter icon (no menu xml needed)
        val menu = binding.toolbarExpiring.menu
        menu.clear()

        val filterItem = menu.add(Menu.NONE, MENU_FILTER, Menu.NONE, "Filter")
        val icon = getDrawable(android.R.drawable.ic_menu_sort_by_size)
        if (icon != null) {
            val wrapped = DrawableCompat.wrap(icon)
            DrawableCompat.setTint(wrapped, Color.parseColor("#111827"))
            filterItem.icon = wrapped
        }
        filterItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)

        binding.toolbarExpiring.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_FILTER -> {
                    showFilterMenu()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupRecyclerView() {
        adapter = ExpiringReminderAdapter { row ->
            val i = Intent(this, DocumentsSecureViewActivity::class.java).apply {
                putExtra("DOC_ID", row.docId)
            }
            startActivity(i)
        }
        binding.rvExpiringList.layoutManager = LinearLayoutManager(this)
        binding.rvExpiringList.adapter = adapter
    }

    private fun setupTabs() {
        // Tab 0 = All, 1 = This Week, 2 = This Month
        binding.tabLayoutFilter.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                timeFilter = when (tab.position) {
                    1 -> TimeFilter.WEEK
                    2 -> TimeFilter.MONTH
                    else -> TimeFilter.ALL
                }
                applyFilters()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {
                // re-apply (big-app feel)
                onTabSelected(tab)
            }
        })
    }

    /**
     * ✅ Real data:
     * - reads docs from DocumentStore
     * - picks expiry from OCR: expiryDate OR warrantyExpiry
     * - builds tag + "Expires in X days" + pretty date
     * - sorts by closest expiry first (critical first)
     */
    private fun loadFromStoreAndRender() {
        val docs = DocumentStore.listDocs(this)

        val items = docs.mapNotNull { meta ->
            val d = OcrDetails.fromJson(meta.detailsJson)

            val expiryIso = pickExpiryIso(d)
                ?: return@mapNotNull null

            val days = daysUntilIso(expiryIso) ?: return@mapNotNull null

            val tag = tagFromDays(days)

            ExpiringReminderItem(
                docId = meta.docId,
                title = meta.title,
                subtitle = subtitleFromDays(days),
                dateText = prettyDateFromIso(expiryIso),
                isoDate = expiryIso,
                daysRemaining = days,
                tag = tag
            )
        }
            .sortedWith(compareBy<ExpiringReminderItem> { it.daysRemaining }.thenBy { it.title.lowercase(Locale.US) })

        fullList = items

        updateSummaryCard(fullList)
        applyFilters()
    }

    private fun updateSummaryCard(list: List<ExpiringReminderItem>) {
        // Count only future/today as "expiring" (keep expired out of summary)
        val futureOrToday = list.count { it.daysRemaining >= 0 }
        val withinWeek = list.count { it.daysRemaining in 0..7 }

        binding.tvSummaryMain.text = "$futureOrToday documents expiring"
        binding.tvSummarySub.text = "$withinWeek within this week"
    }

    private fun applyFilters() {
        var out = fullList

        // Time tabs
        out = when (timeFilter) {
            TimeFilter.ALL -> out
            TimeFilter.WEEK -> out.filter { it.daysRemaining in 0..7 }
            TimeFilter.MONTH -> out.filter { it.daysRemaining in 0..30 }
        }

        // Toolbar tag filter
        val tf = tagFilter
        if (tf != null) {
            out = out.filter { it.tag == tf }
        }

        adapter.submitList(out)

        binding.tvEmptyExpiring.visibility = if (out.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showFilterMenu() {
        val popup = PopupMenu(this, binding.toolbarExpiring)
        popup.menu.add(0, 1, 0, "All")
        popup.menu.add(0, 2, 1, "Critical")
        popup.menu.add(0, 3, 2, "Expiring soon")
        popup.menu.add(0, 4, 3, "Upcoming")

        popup.setOnMenuItemClickListener { m ->
            tagFilter = when (m.itemId) {
                2 -> ExpiringTag.CRITICAL
                3 -> ExpiringTag.SOON
                4 -> ExpiringTag.UPCOMING
                else -> null
            }
            applyFilters()
            true
        }
        popup.show()
    }

    // --------------------------
    // Expiry logic
    // --------------------------

    private fun pickExpiryIso(d: OcrDetails): String? {
        // Prefer explicit expiryDate (cert/ID etc), fallback to warrantyExpiry
        val a = d.expiryDate?.trim().takeIf { !it.isNullOrBlank() }
        val b = d.warrantyExpiry?.trim().takeIf { !it.isNullOrBlank() }
        return a ?: b
    }

    /**
     * Returns days remaining (can be negative if expired).
     * expects yyyy-MM-dd
     */
    private fun daysUntilIso(iso: String): Int? {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val target = sdf.parse(iso) ?: return null

            val calNow = Calendar.getInstance()
            // normalize "today" to midnight for stable day math
            val calToday = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val diff = target.time - calToday.timeInMillis
            (diff / (1000L * 60 * 60 * 24)).toInt()
        } catch (_: Exception) {
            null
        }
    }

    private fun prettyDateFromIso(iso: String): String {
        return try {
            val inSdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val d = inSdf.parse(iso) ?: return iso
            SimpleDateFormat("MMM dd, yyyy", Locale.US).format(d)
        } catch (_: Exception) {
            iso
        }
    }

    private fun subtitleFromDays(days: Int): String {
        return when {
            days < 0 -> "Expired ${abs(days)} days ago"
            days == 0 -> "Expires today"
            days == 1 -> "Expires in 1 day"
            else -> "Expires in $days days"
        }
    }

    private fun tagFromDays(days: Int): ExpiringTag {
        return when {
            days <= 7 -> ExpiringTag.CRITICAL     // includes expired + today + 7 days
            days <= 30 -> ExpiringTag.SOON
            else -> ExpiringTag.UPCOMING
        }
    }

    // ============================
    // Adapter + Row UI in code
    // ============================

    enum class ExpiringTag { CRITICAL, SOON, UPCOMING }

    data class ExpiringReminderItem(
        val docId: String,
        val title: String,
        val subtitle: String,
        val dateText: String,
        val isoDate: String,
        val daysRemaining: Int,
        val tag: ExpiringTag
    )

    class ExpiringReminderAdapter(
        private val onClick: (ExpiringReminderItem) -> Unit
    ) : ListAdapter<ExpiringReminderItem, ExpiringReminderAdapter.VH>(DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(createRowView(parent), onClick)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.bind(getItem(position))
        }

        class VH(itemView: View, private val onClick: (ExpiringReminderItem) -> Unit) :
            RecyclerView.ViewHolder(itemView) {

            private val tvTag: TextView = itemView.findViewWithTag("tvTag")
            private val tvTitle: TextView = itemView.findViewWithTag("tvTitle")
            private val tvSubtitle: TextView = itemView.findViewWithTag("tvSubtitle")
            private val tvDate: TextView = itemView.findViewWithTag("tvDate")

            fun bind(item: ExpiringReminderItem) {
                tvTitle.text = item.title
                tvSubtitle.text = item.subtitle
                tvDate.text = item.dateText

                when (item.tag) {
                    ExpiringTag.CRITICAL -> {
                        tvTag.text = "CRITICAL"
                        tvTag.background = pill("#E53935")
                    }
                    ExpiringTag.SOON -> {
                        tvTag.text = "SOON"
                        tvTag.background = pill("#FB8C00")
                    }
                    ExpiringTag.UPCOMING -> {
                        tvTag.text = "UPCOMING"
                        tvTag.background = pill("#1E7DF2")
                    }
                }

                itemView.setOnClickListener { onClick(item) }
            }

            private fun pill(colorHex: String): GradientDrawable {
                return GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(Color.parseColor(colorHex))
                }
            }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<ExpiringReminderItem>() {
                override fun areItemsTheSame(o: ExpiringReminderItem, n: ExpiringReminderItem) =
                    o.docId == n.docId && o.isoDate == n.isoDate

                override fun areContentsTheSame(o: ExpiringReminderItem, n: ExpiringReminderItem) =
                    o == n
            }

            private fun createRowView(parent: ViewGroup): View {
                val ctx = parent.context

                val card = CardView(ctx).apply {
                    radius = dp(ctx, 16f)
                    cardElevation = dp(ctx, 4f)
                    setCardBackgroundColor(Color.WHITE)
                    useCompatPadding = true
                    layoutParams = RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT,
                        RecyclerView.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dpInt(ctx, 12f)
                    }
                }

                val root = ConstraintLayout(ctx).apply {
                    id = View.generateViewId()
                    setPadding(dpInt(ctx, 14f), dpInt(ctx, 14f), dpInt(ctx, 14f), dpInt(ctx, 14f))
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }

                val tvTag = TextView(ctx).apply {
                    id = View.generateViewId()
                    tag = "tvTag"
                    text = "SOON"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(dpInt(ctx, 10f), dpInt(ctx, 6f), dpInt(ctx, 10f), dpInt(ctx, 6f))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 999f
                        setColor(Color.parseColor("#FB8C00"))
                    }
                }

                val tvTitle = TextView(ctx).apply {
                    id = View.generateViewId()
                    tag = "tvTitle"
                    text = "Document Title"
                    setTextColor(Color.parseColor("#111827"))
                    textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)
                    maxLines = 2
                }

                val tvSubtitle = TextView(ctx).apply {
                    id = View.generateViewId()
                    tag = "tvSubtitle"
                    text = "Expires in 4 days"
                    setTextColor(Color.parseColor("#6B7280"))
                    textSize = 13f
                    maxLines = 2
                }

                val tvDate = TextView(ctx).apply {
                    id = View.generateViewId()
                    tag = "tvDate"
                    text = "Jan 12, 2026"
                    setTextColor(Color.parseColor("#111827"))
                    textSize = 13f
                    setTypeface(typeface, Typeface.BOLD)
                }

                root.addView(tvTag)
                root.addView(tvTitle)
                root.addView(tvSubtitle)
                root.addView(tvDate)

                val set = ConstraintSet()
                set.clone(root)

                set.connect(tvTag.id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
                set.connect(tvTag.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)

                set.connect(tvTitle.id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
                set.connect(tvTitle.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
                set.connect(tvTitle.id, ConstraintSet.END, tvTag.id, ConstraintSet.START)
                set.setMargin(tvTitle.id, ConstraintSet.END, dpInt(ctx, 10f))

                set.connect(tvSubtitle.id, ConstraintSet.TOP, tvTitle.id, ConstraintSet.BOTTOM)
                set.connect(tvSubtitle.id, ConstraintSet.START, tvTitle.id, ConstraintSet.START)
                set.connect(tvSubtitle.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
                set.setMargin(tvSubtitle.id, ConstraintSet.TOP, dpInt(ctx, 8f))

                set.connect(tvDate.id, ConstraintSet.TOP, tvSubtitle.id, ConstraintSet.BOTTOM)
                set.connect(tvDate.id, ConstraintSet.START, tvTitle.id, ConstraintSet.START)
                set.connect(tvDate.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
                set.setMargin(tvDate.id, ConstraintSet.TOP, dpInt(ctx, 10f))

                set.applyTo(root)

                card.addView(root)
                return card
            }

            private fun dp(ctx: android.content.Context, v: Float): Float {
                return v * ctx.resources.displayMetrics.density
            }

            private fun dpInt(ctx: android.content.Context, v: Float): Int {
                return (v * ctx.resources.displayMetrics.density).toInt()
            }
        }
    }
}
