package com.docnest.app

import android.app.TimePickerDialog
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.TextViewCompat
import com.docnest.app.databinding.ActivityRemindersSettingsBinding
import com.google.android.material.chip.Chip
import com.google.android.material.switchmaterial.SwitchMaterial
import java.util.Locale

class RemindersSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemindersSettingsBinding

    private val prefs by lazy { getSharedPreferences("dn_reminder_settings", MODE_PRIVATE) }

    companion object {
        private const val KEY_ENABLE_ALL = "enable_all"
        private const val KEY_REMIND_DAYS = "remind_days"
        private const val KEY_TIME_MINUTES = "time_minutes"

        private const val KEY_TOGGLE_DOC = "toggle_doc"
        private const val KEY_TOGGLE_EMI = "toggle_emi"
        private const val KEY_TOGGLE_WARRANTY = "toggle_warranty"

        private const val DEFAULT_ENABLE_ALL = true
        private const val DEFAULT_REMIND_DAYS = 7
        private const val DEFAULT_TIME_MINUTES = 9 * 60
    }

    // We copy “Selected” look from chip7, and “Unselected” look from chip1 (exactly as your styles define)
    private var selectedTemplate: ChipVisual? = null
    private var unselectedTemplate: ChipVisual? = null

    data class ChipVisual(
        val bg: android.content.res.ColorStateList?,
        val strokeColor: android.content.res.ColorStateList?,
        val strokeWidth: Float,
        val textColors: android.content.res.ColorStateList?,
        val ripple: android.content.res.ColorStateList?,
        val iconTint: android.content.res.ColorStateList?,
        val textAppearanceResId: Int?
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRemindersSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbarSettings)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbarSettings.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        // Force chip behavior to be “choice chips” like big apps
        setupChipsAsChoice()

        setupReminderTypes()
        setupRemindBeforeChips()
        setupTimePicker()

        restoreAll()

        binding.switchEnableNotifications.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_ENABLE_ALL, isChecked).apply()
            applyEnabledState(isChecked)
            reschedule()
        }
    }

    // ---------------- Chips (Fix selection + visuals + saving) ----------------

    private fun setupChipsAsChoice() {
        val chips = chips()

        // Ensure checkable + clickable regardless of style attributes
        chips.forEach { c ->
            c.isCheckable = true
            c.isClickable = true
            c.isFocusable = true
            c.setOnClickListener {
                binding.chipGroupRemindBefore.check(c.id)
            }
        }

        // Capture visuals from your existing styles (no hardcoding)
        // chip7 is styled as selected in XML, chip1 is styled unselected.
        selectedTemplate = snapshotChip(binding.chip7)
        unselectedTemplate = snapshotChip(binding.chip1)
    }

    private fun snapshotChip(c: Chip): ChipVisual {
        // Try to read text appearance id (not always available)
        val taResId = try {
            // Chip extends TextView so currentTextColor list is accessible
            null
        } catch (_: Throwable) {
            null
        }

        return ChipVisual(
            bg = c.chipBackgroundColor,
            strokeColor = c.chipStrokeColor,
            strokeWidth = c.chipStrokeWidth,
            textColors = c.textColors,
            ripple = c.rippleColor,
            iconTint = c.chipIconTint,
            textAppearanceResId = taResId
        )
    }

    private fun applyVisuals(checkedId: Int) {
        val sel = selectedTemplate
        val unsel = unselectedTemplate
        if (sel == null || unsel == null) return

        for (c in chips()) {
            val isSel = c.id == checkedId
            val v = if (isSel) sel else unsel

            c.chipBackgroundColor = v.bg
            c.chipStrokeColor = v.strokeColor
            c.chipStrokeWidth = v.strokeWidth
            c.rippleColor = v.ripple
            c.chipIconTint = v.iconTint

            // Preserve exact text colors from your style
            v.textColors?.let { c.setTextColor(it) }

            // Keep checked state correct too
            c.isChecked = isSel
        }
    }

    private fun chips(): List<Chip> =
        listOf(binding.chip1, binding.chip3, binding.chip7, binding.chip14, binding.chip30)

    private fun setupRemindBeforeChips() {
        val map = mapOf(
            binding.chip1.id to 1,
            binding.chip3.id to 3,
            binding.chip7.id to 7,
            binding.chip14.id to 14,
            binding.chip30.id to 30
        )

        // Support both old + new listeners (so it works on all Material versions)
        binding.chipGroupRemindBefore.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == View.NO_ID) return@setOnCheckedChangeListener
            val days = map[checkedId] ?: DEFAULT_REMIND_DAYS
            prefs.edit().putInt(KEY_REMIND_DAYS, days).apply()
            applyVisuals(checkedId)
            reschedule()
        }

        binding.chipGroupRemindBefore.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val days = map[checkedId] ?: DEFAULT_REMIND_DAYS
            prefs.edit().putInt(KEY_REMIND_DAYS, days).apply()
            applyVisuals(checkedId)
            reschedule()
        }
    }

    // ---------------- Reminder Types ----------------

    private fun setupReminderTypes() {
        setupItem(
            root = binding.root.findViewById(R.id.itemDocument),
            title = "Document Expiry",
            description = "Get notified before documents expire",
            prefKey = KEY_TOGGLE_DOC,
            defaultValue = true
        )

        setupItem(
            root = binding.root.findViewById(R.id.itemEmi),
            title = "EMI Payments",
            description = "Reminders for upcoming EMI due dates",
            prefKey = KEY_TOGGLE_EMI,
            defaultValue = true
        )

        setupItem(
            root = binding.root.findViewById(R.id.itemWarranty),
            title = "Warranty Expiry",
            description = "Get notified before warranties expire",
            prefKey = KEY_TOGGLE_WARRANTY,
            defaultValue = true
        )
    }

    private fun setupItem(
        root: View,
        title: String,
        description: String,
        prefKey: String,
        defaultValue: Boolean
    ) {
        root.findViewById<TextView>(R.id.tvTitle).text = title
        root.findViewById<TextView>(R.id.tvDesc).text = description

        val toggle = findFirstSwitch(root) ?: return

        toggle.setOnCheckedChangeListener(null)
        toggle.isChecked = prefs.getBoolean(prefKey, defaultValue)

        toggle.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(prefKey, isChecked).apply()
            reschedule()
        }
    }

    private fun findFirstSwitch(root: View): SwitchMaterial? {
        if (root is SwitchMaterial) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findFirstSwitch(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    // ---------------- Time Picker ----------------

    private fun setupTimePicker() {
        val click = View.OnClickListener { openTimePicker() }
        binding.layoutTimeRow.setOnClickListener(click)
        binding.tvChangeTime.setOnClickListener(click)
    }

    private fun openTimePicker() {
        val minutes = prefs.getInt(KEY_TIME_MINUTES, DEFAULT_TIME_MINUTES)
        val hour = minutes / 60
        val min = minutes % 60

        TimePickerDialog(
            this,
            { _, h, m ->
                val total = h * 60 + m
                prefs.edit().putInt(KEY_TIME_MINUTES, total).apply()
                binding.tvTimeValue.text = formatTime(h, m)
                reschedule()
            },
            hour,
            min,
            false
        ).show()
    }

    private fun formatTime(hour24: Int, minute: Int): String {
        val ampm = if (hour24 >= 12) "PM" else "AM"
        val h12 = when (val h = hour24 % 12) { 0 -> 12 else -> h }
        return String.format(Locale.getDefault(), "%d:%02d %s", h12, minute, ampm)
    }

    // ---------------- Restore + Enable/Disable UI ----------------

    private fun restoreAll() {
        val enableAll = prefs.getBoolean(KEY_ENABLE_ALL, DEFAULT_ENABLE_ALL)

        binding.switchEnableNotifications.setOnCheckedChangeListener(null)
        binding.switchEnableNotifications.isChecked = enableAll
        binding.switchEnableNotifications.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_ENABLE_ALL, isChecked).apply()
            applyEnabledState(isChecked)
            reschedule()
        }

        val days = prefs.getInt(KEY_REMIND_DAYS, DEFAULT_REMIND_DAYS)
        val chipId = when (days) {
            1 -> binding.chip1.id
            3 -> binding.chip3.id
            7 -> binding.chip7.id
            14 -> binding.chip14.id
            30 -> binding.chip30.id
            else -> binding.chip7.id
        }

        // Force-check + apply correct visuals
        binding.chipGroupRemindBefore.check(chipId)
        applyVisuals(chipId)

        val minutes = prefs.getInt(KEY_TIME_MINUTES, DEFAULT_TIME_MINUTES)
        val h = minutes / 60
        val m = minutes % 60
        binding.tvTimeValue.text = formatTime(h, m)

        applyEnabledState(enableAll)
        reschedule()
    }

    private fun applyEnabledState(enabled: Boolean) {
        setEnabledRecursive(binding.cardReminderTypes, enabled)
        setEnabledRecursive(binding.chipGroupRemindBefore, enabled)
        setEnabledRecursive(binding.cardNotificationTime, enabled)

        binding.tvReminderTypesTitle.alpha = if (enabled) 1f else 0.45f
        binding.tvRemindBeforeTitle.alpha = if (enabled) 1f else 0.45f
        binding.cardReminderTypes.alpha = if (enabled) 1f else 0.55f
        binding.cardNotificationTime.alpha = if (enabled) 1f else 0.55f
    }

    private fun setEnabledRecursive(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) setEnabledRecursive(view.getChildAt(i), enabled)
        }
        if (view is Chip) view.isClickable = enabled
    }

    private fun reschedule() {
        runCatching { RemindersScheduler.onDocsChanged(applicationContext) }
    }
}
