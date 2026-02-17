package com.docnest.app.fragments

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import androidx.core.content.ContextCompat
import androidx.core.view.setPadding
import androidx.fragment.app.Fragment
import com.docnest.app.DocumentsSecureViewActivity
import com.docnest.app.R
import com.docnest.app.RemindersScheduler
import com.docnest.app.databinding.FragmentRemindersBinding
import com.google.android.material.card.MaterialCardView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

class RemindersFragment : Fragment(R.layout.fragment_reminders) {

    private var _binding: FragmentRemindersBinding? = null
    private val binding get() = _binding!!

    private enum class Filter { ALL, WEEK, MONTH }
    private var currentFilter = Filter.ALL

    // ✅ prevents recursion when we programmatically set chip checked states
    private var suppressChipCallbacks = false

    private val askNotifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // permission result can come after view is destroyed
            if (_binding != null) render()
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentRemindersBinding.bind(view)

        setupToolbar()
        setupFilters()

        RemindersScheduler.onDocsChanged(requireContext())
        maybeAskNotificationPermission()

        render()
    }

    override fun onResume() {
        super.onResume()
        RemindersScheduler.onDocsChanged(requireContext())
        render()
    }

    private fun setupToolbar() {
        binding.toolbarReminders.setNavigationOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
    }

    /**
     * ✅ FIX: Chips not working usually happens when chips are not "checkable"
     * (or ChipGroup manages checks and click listeners don't toggle UI).
     *
     * We force chips to be checkable/clickable here WITHOUT changing any XML styling,
     * then listen to checked changes (not just clicks).
     */
    private fun setupFilters() {
        // Force checkable/clickable so UI state updates reliably + show ripple feedback
        val ripple = ColorStateList.valueOf(
            ColorUtils.setAlphaComponent(
                ContextCompat.getColor(requireContext(), R.color.colorAccent),
                80
            )
        )
        listOf(binding.chipAll, binding.chipWeek, binding.chipMonth).forEach { chip ->
            chip.isCheckable = true
            chip.isClickable = true
            chip.isFocusable = true
            chip.isFocusableInTouchMode = true
            chip.rippleColor = ripple
            chip.isSelected = false
            chip.isEnabled = true
            chip.alpha = 1f
        }

        // Use checked-change callbacks (works with ChipGroup singleSelection too)
        binding.chipAll.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressChipCallbacks && isChecked) selectFilter(Filter.ALL)
        }
        binding.chipWeek.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressChipCallbacks && isChecked) selectFilter(Filter.WEEK)
        }
        binding.chipMonth.setOnCheckedChangeListener { _, isChecked ->
            if (!suppressChipCallbacks && isChecked) selectFilter(Filter.MONTH)
        }

        // Optional fallback: if some device/theme doesn't trigger checked change properly
        binding.chipAll.setOnClickListener { selectFilter(Filter.ALL) }
        binding.chipWeek.setOnClickListener { selectFilter(Filter.WEEK) }
        binding.chipMonth.setOnClickListener { selectFilter(Filter.MONTH) }

        // Default
        selectFilter(Filter.ALL)
    }

    private fun selectFilter(filter: Filter) {
        if (currentFilter == filter) {
            // still ensure chips reflect state
            syncChips(filter)
            return
        }
        currentFilter = filter
        syncChips(filter)
        render()
    }

    private fun syncChips(filter: Filter) {
        suppressChipCallbacks = true
        try {
            binding.chipAll.isChecked = filter == Filter.ALL
            binding.chipWeek.isChecked = filter == Filter.WEEK
            binding.chipMonth.isChecked = filter == Filter.MONTH

            // visual pressed state reset so ripple shows next tap
            listOf(binding.chipAll, binding.chipWeek, binding.chipMonth).forEach { chip ->
                chip.isPressed = false
                chip.jumpDrawablesToCurrentState()
            }
        } finally {
            suppressChipCallbacks = false
        }
    }

    private fun maybeAskNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        val granted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) askNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private data class Row(
        val docId: String,
        val title: String,
        val kind: String,   // EXPIRY/WARRANTY
        val dateIso: String,
        val daysLeft: Int
    )

    private fun render() {
        val rows = buildRows()

        val upcoming = rows.filter { it.daysLeft >= 0 }
        val expired = rows.filter { it.daysLeft < 0 }

        val dueThisWeek = upcoming.count { it.daysLeft in 0..7 }
        val expiredCount = expired.size

        binding.tvSummaryTitle.text = "${rows.size} reminders"
        binding.tvSummarySub.text = buildString {
            append("$dueThisWeek due in 7 days")
            if (expiredCount > 0) append(" • $expiredCount expired")
        }

        binding.layoutExpiringList.removeAllViews()

        if (rows.isEmpty()) {
            binding.layoutExpiringList.addView(emptyStateCard())
            return
        }

        // Expired first (professional grouping)
        if (expired.isNotEmpty()) {
            binding.layoutExpiringList.addView(sectionHeader("Expired"))
            expired.forEach { binding.layoutExpiringList.addView(reminderCard(it)) }
        }

        if (upcoming.isNotEmpty()) {
            binding.layoutExpiringList.addView(sectionHeader("Upcoming"))
            upcoming.forEach { binding.layoutExpiringList.addView(reminderCard(it)) }
        }
    }

    private fun buildRows(): List<Row> {
        val today = startOfDay(Calendar.getInstance())
        val reminders = RemindersScheduler.scanExpiryReminders(requireContext())

        val out = ArrayList<Row>()
        val seen = HashMap<String, Row>() // key by doc+date to avoid duplicate cards

        for (rem in reminders) {
            val cal = parseIsoToCal(rem.dateIso) ?: continue
            val due = startOfDay(cal)

            val diffDays = ((due.timeInMillis - today.timeInMillis) / DAY_MS).toInt()

            val within = when (currentFilter) {
                Filter.ALL -> diffDays <= 60 && diffDays >= -30      // show last 30 days expired
                Filter.WEEK -> diffDays in -7..7
                Filter.MONTH -> diffDays in -7..30
            }
            if (!within) continue

            val key = "${rem.docId}|${rem.dateIso}"
            val existing = seen[key]
            val row = Row(
                docId = rem.docId,
                title = rem.title.ifBlank { "Untitled document" },
                kind = rem.kind,
                dateIso = rem.dateIso,
                daysLeft = diffDays
            )

            // Prefer EXPIRY over WARRANTY when both exist on same date; otherwise keep existing
            val chosen = when {
                existing == null -> row
                existing.kind == "WARRANTY" && rem.kind == "EXPIRY" -> row
                else -> existing
            }
            seen[key] = chosen
        }

        out.addAll(seen.values)
        out.sortWith(compareBy<Row> { it.daysLeft }.thenBy { it.title.lowercase(Locale.getDefault()) })
        return out
    }

    private fun openDoc(docId: String) {
        val i = Intent(requireContext(), DocumentsSecureViewActivity::class.java).apply {
            putExtra("DOC_ID", docId)
        }
        startActivity(i)
    }

    private fun reminderCard(r: Row): View {
        val ctx = requireContext()

        val strokeColor = when {
            r.daysLeft < 0 -> ContextCompat.getColor(ctx, android.R.color.holo_red_dark)
            r.daysLeft <= 7 -> ContextCompat.getColor(ctx, R.color.colorWarning)
            else -> ContextCompat.getColor(ctx, R.color.colorOutline)
        }

        val card = MaterialCardView(ctx).apply {
            radius = dp(16)
            cardElevation = 0f
            strokeWidth = dpInt(1)
            this.strokeColor = strokeColor
            setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.colorSurface))
            isClickable = true
            isFocusable = true

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dpInt(16), dpInt(10), dpInt(16), 0) }

            setOnClickListener { openDoc(r.docId) }
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(16), dpInt(14), dpInt(16), dpInt(14))
        }

        // Top row: Title + Kind pill
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(ctx).apply {
            text = r.title
            setTextColor(ContextCompat.getColor(ctx, R.color.colorOnSurface))
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val kindPill = pill(
            text = when (r.kind) {
                "WARRANTY" -> "Warranty"
                else -> "Expiry"
            },
            bg = ContextCompat.getColor(ctx, R.color.colorSurfaceVariant),
            fg = ContextCompat.getColor(ctx, R.color.colorOnSurface)
        )

        topRow.addView(title)
        topRow.addView(spaceW(10))
        topRow.addView(kindPill)

        // Second row: Status pill + Date
        val secondRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val statusText = when {
            r.daysLeft < 0 -> "Expired ${abs(r.daysLeft)} day(s) ago"
            r.daysLeft == 0 -> "Due today"
            r.daysLeft == 1 -> "Due tomorrow"
            else -> "Due in ${r.daysLeft} days"
        }

        val statusPill = pill(
            text = statusText,
            bg = tintBgForStatus(ctx, r.daysLeft),
            fg = tintFgForStatus(ctx, r.daysLeft)
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val dateText = TextView(ctx).apply {
            text = formatIsoPretty(r.dateIso)
            setTextColor(ContextCompat.getColor(ctx, R.color.colorOnSurfaceVariant))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dpInt(10)
            }
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.END
        }

        secondRow.addView(statusPill)
        secondRow.addView(dateText)

        // Hint row
        val hint = TextView(ctx).apply {
            text = "Tap to open document"
            setTextColor(ContextCompat.getColor(ctx, R.color.colorOnSurfaceVariant))
            textSize = 12f
        }

        root.addView(topRow)
        root.addView(spaceH(10))
        root.addView(secondRow)
        root.addView(spaceH(10))
        root.addView(hint)

        card.addView(root)
        return card
    }

    private fun emptyStateCard(): View {
        val ctx = requireContext()

        val card = MaterialCardView(ctx).apply {
            radius = dp(16)
            cardElevation = 0f
            strokeWidth = dpInt(1)
            strokeColor = ContextCompat.getColor(ctx, R.color.colorOutline)
            setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.colorSurface))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dpInt(16), dpInt(18), dpInt(16), 0) }
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dpInt(16), dpInt(18), dpInt(16), dpInt(18))
        }

        val icon = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_warning)
            imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            layoutParams = LinearLayout.LayoutParams(dpInt(34), dpInt(34))
        }

        val title = TextView(ctx).apply {
            text = "No reminders yet"
            setTextColor(ContextCompat.getColor(ctx, R.color.colorOnSurface))
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        val sub = TextView(ctx).apply {
            text = "Add expiry or warranty dates while saving documents to see them here."
            setTextColor(ContextCompat.getColor(ctx, R.color.colorOnSurfaceVariant))
            textSize = 13f
            gravity = Gravity.CENTER
        }

        root.addView(icon)
        root.addView(spaceH(10))
        root.addView(title)
        root.addView(spaceH(6))
        root.addView(sub)

        card.addView(root)
        return card
    }

    private fun sectionHeader(text: String): View {
        return TextView(requireContext()).apply {
            this.text = text
            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dpInt(16), dpInt(18), dpInt(16), dpInt(6))
        }
    }

    private fun pill(text: String, bg: Int, fg: Int): View {
        val ctx = requireContext()
        return MaterialCardView(ctx).apply {
            radius = dp(999)
            cardElevation = 0f
            setCardBackgroundColor(bg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            addView(TextView(ctx).apply {
                this.text = text
                setTextColor(fg)
                textSize = 12f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(dpInt(10), dpInt(6), dpInt(10), dpInt(6))
            })
        }
    }

    private fun tintBgForStatus(ctx: android.content.Context, daysLeft: Int): Int {
        return when {
            daysLeft < 0 -> ContextCompat.getColor(ctx, android.R.color.holo_red_light)
            daysLeft <= 7 -> ContextCompat.getColor(ctx, R.color.colorWarning)
            else -> ContextCompat.getColor(ctx, R.color.colorSurfaceVariant)
        }
    }

    private fun tintFgForStatus(ctx: android.content.Context, daysLeft: Int): Int {
        return when {
            daysLeft < 0 -> ContextCompat.getColor(ctx, android.R.color.white) // red bg, white text
            daysLeft <= 7 -> ContextCompat.getColor(ctx, R.color.colorOnSurface)
            else -> ContextCompat.getColor(ctx, R.color.colorOnSurface)
        }
    }

    private fun spaceH(h: Int): View {
        return View(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dpInt(h)
            )
        }
    }

    private fun spaceW(w: Int): View {
        return View(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                dpInt(w),
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }
    }

    private fun dp(v: Int): Float = (v * resources.displayMetrics.density)
    private fun dpInt(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun parseIsoToCal(dateIso: String): Calendar? {
        return try {
            val df = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val d = df.parse(dateIso) ?: return null
            Calendar.getInstance().apply { time = d }
        } catch (_: Throwable) {
            null
        }
    }

    private fun startOfDay(c: Calendar): Calendar {
        return (c.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    private fun formatIsoPretty(dateIso: String): String {
        val cal = parseIsoToCal(dateIso) ?: return dateIso
        val df = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
        return df.format(cal.time)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}
