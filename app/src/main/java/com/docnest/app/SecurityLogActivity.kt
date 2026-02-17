package com.docnest.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.docnest.app.databinding.ActivitySecurityLogBinding
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SecurityLogActivity : LockedActivity() {

    private lateinit var binding: ActivitySecurityLogBinding

    // matches TimeUtil.nowPretty(): "dd MMM, hh:mm a"
    private val parseFormats = arrayOf(
        SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()),
        SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()),
        SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()),
        SimpleDateFormat("dd MMM yyyy, h:mm a", Locale.getDefault())
    )

    // Header like "Jan 20"
    private val headerFormat = SimpleDateFormat("MMM dd", Locale.getDefault())
    // Time like "2:30 PM"
    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySecurityLogBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
    }

    override fun onResume() {
        super.onResume()
        renderLogs()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_CLEAR, 0, "Clear")
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }
            MENU_CLEAR -> {
                confirmClear()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("Clear security log?")
            .setMessage("This will delete all security events stored on this device.")
            .setPositiveButton("Clear") { _, _ ->
                SecurityCore.clearLogs()
                SecurityCore.addLog("Security Log Cleared", "User action", true)
                renderLogs()
                toast("Logs cleared")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderLogs() {
        val container = binding.logContainer
        container.removeAllViews()

        val logs = SecurityCore.getLogs()
        if (logs.isEmpty()) {
            container.addView(buildEmptyStateView())
            return
        }

        val rows = logs.map { l ->
            val parsed = parseDateSafe(l.timestamp)
            UiRow(
                title = l.title.ifBlank { "Security Event" },
                subtitle = l.status.ifBlank { if (l.isSuccess) "Success" else "Failed" },
                rawTimestamp = l.timestamp.ifBlank { "—" },
                isSuccess = l.isSuccess,
                parsedDate = parsed
            )
        }

        // Group by day header
        val grouped = linkedMapOf<String, MutableList<UiRow>>()
        for (r in rows) {
            val key = if (r.parsedDate != null) headerFormat.format(r.parsedDate) else "Recent"
            grouped.getOrPut(key) { mutableListOf() }.add(r)
        }

        // Sort groups: Recent first, then latest date
        val keys = grouped.keys.toMutableList()
        keys.sortWith { a, b ->
            if (a == "Recent" && b != "Recent") return@sortWith -1
            if (b == "Recent" && a != "Recent") return@sortWith 1
            b.compareTo(a)
        }

        for (i in keys.indices) {
            val key = keys[i]
            val list = grouped[key].orEmpty()

            container.addView(buildDateHeaderView(key, topMargin = if (i == 0) 0 else dp(20)))

            for (row in list) {
                val card = layoutInflater.inflate(R.layout.item_security_log_card, container, false)
                bindCard(card, row)
                container.addView(card)
            }
        }
    }

    private fun bindCard(view: View, row: UiRow) {
        // ✅ YOUR REAL IDS:
        val ivIcon = view.findViewById<ImageView>(R.id.ivIcon)
        val tvTitle = view.findViewById<TextView>(R.id.tvTitle)
        val tvSubtitle = view.findViewById<TextView>(R.id.tvSubtitle)
        val tvTime = view.findViewById<TextView>(R.id.tvTime)

        tvTitle.text = row.title
        tvSubtitle.text = row.subtitle

        // show only time on right
        val time = row.parsedDate?.let { timeFormat.format(it) } ?: row.rawTimestamp
        tvTime.text = time

        // icon + tint
        val successColor = safeColor(R.color.color_success, android.R.color.holo_green_dark)
        val errorColor = safeColor(R.color.color_error, android.R.color.holo_red_dark)

        val tint = if (row.isSuccess) successColor else errorColor
        val iconRes = if (row.isSuccess) R.drawable.ic_check_circle else R.drawable.ic_warning

        ivIcon.setImageResource(iconRes)
        ivIcon.setColorFilter(tint)

        // subtitle color can reflect status
        tvSubtitle.setTextColor(
            if (row.isSuccess) safeColor(R.color.text_secondary, android.R.color.darker_gray)
            else tint
        )

        // click = details
        view.setOnClickListener { showDetails(row) }

        // long press = copy
        view.setOnLongClickListener {
            copyToClipboard(formatDetails(row))
            toast("Copied")
            true
        }
    }

    private fun showDetails(row: UiRow) {
        AlertDialog.Builder(this)
            .setTitle("Security Event")
            .setMessage(formatDetails(row))
            .setPositiveButton("OK", null)
            .setNeutralButton("Copy") { _, _ ->
                copyToClipboard(formatDetails(row))
                toast("Copied")
            }
            .show()
    }

    private fun formatDetails(row: UiRow): String {
        val badge = if (row.isSuccess) "SUCCESS" else "FAILED"
        return """
            Title: ${row.title}
            Time: ${row.rawTimestamp}
            Status: ${row.subtitle}
            Result: $badge
        """.trimIndent()
    }

    private fun buildDateHeaderView(text: String, topMargin: Int): View {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 14f
        tv.setTextColor(safeColor(R.color.text_secondary, android.R.color.darker_gray))

        val lp = android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = topMargin
        lp.bottomMargin = dp(8)
        tv.layoutParams = lp
        return tv
    }

    private fun buildEmptyStateView(): View {
        val tv = TextView(this)
        tv.text = "No security events yet"
        tv.textSize = 14f
        tv.setTextColor(safeColor(R.color.text_secondary, android.R.color.darker_gray))
        tv.gravity = android.view.Gravity.CENTER

        val lp = android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            dp(220)
        )
        tv.layoutParams = lp
        return tv
    }

    private fun parseDateSafe(ts: String?): Date? {
        if (ts.isNullOrBlank()) return null
        val s = ts.trim()
        for (fmt in parseFormats) {
            try {
                return fmt.parse(s)
            } catch (_: ParseException) {}
        }
        return null
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Security Event", text))
    }

    private fun safeColor(preferred: Int, fallback: Int): Int {
        return try {
            ContextCompat.getColor(this, preferred)
        } catch (_: Exception) {
            ContextCompat.getColor(this, fallback)
        }
    }

    private fun dp(v: Int): Int {
        val d = resources.displayMetrics.density
        return (v * d).toInt()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private data class UiRow(
        val title: String,
        val subtitle: String,
        val rawTimestamp: String,
        val isSuccess: Boolean,
        val parsedDate: Date?
    )

    companion object {
        private const val MENU_CLEAR = 1201
    }
}
