package com.docnest.app

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.docnest.app.databinding.ActivitySecurityAutolockBinding

class SecurityAutoLockActivity : LockedActivity() {

    private lateinit var binding: ActivitySecurityAutolockBinding
    private var selectedTimeOption: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySecurityAutolockBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        // Restore + wire switches
        val autoEnabled = SecurityCore.getAutoLockMs() != Long.MAX_VALUE
        binding.switchAutoLock.isChecked = autoEnabled

        binding.switchBackgroundLock.isChecked = SecurityCore.isLockOnBackgroundEnabled()

        binding.switchAutoLock.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                // Enable with default 5m if previously "Never"
                if (SecurityCore.getAutoLockMs() == Long.MAX_VALUE) {
                    SecurityCore.setAutoLockMs(5 * 60_000L)
                }
                setTimeOptionsEnabled(true)
                // refresh selection highlight
                selectFromSaved()
            } else {
                // Disable => "Never"
                SecurityCore.setAutoLockMs(Long.MAX_VALUE)
                setTimeOptionsEnabled(false)
                clearSelectionCheckmarks()
            }
        }

        binding.switchBackgroundLock.setOnCheckedChangeListener { _, isChecked ->
            SecurityCore.setLockOnBackgroundEnabled(isChecked)
        }

        setupTimeOptions()
        setTimeOptionsEnabled(autoEnabled)
    }

    private fun setupTimeOptions() {
        fun configOption(view: View, labelRes: Int, ms: Long) {
            view.findViewById<TextView>(R.id.tvTimeLabel).setText(labelRes)
            view.setOnClickListener {
                if (!binding.switchAutoLock.isChecked) return@setOnClickListener
                selectTimeOption(view)
                SecurityCore.setAutoLockMs(ms)
            }
        }

        configOption(binding.time30s.root, R.string.time_30_seconds, 30_000L)
        configOption(binding.time1m.root, R.string.time_1_minute, 60_000L)
        configOption(binding.time5m.root, R.string.time_5_minutes, 5 * 60_000L)
        configOption(binding.time15m.root, R.string.time_15_minutes, 15 * 60_000L)
        configOption(binding.time30m.root, R.string.time_30_minutes, 30 * 60_000L)
        configOption(binding.timeNever.root, R.string.time_never, Long.MAX_VALUE)

        selectFromSaved()
    }

    private fun selectFromSaved() {
        val saved = SecurityCore.getAutoLockMs()
        val rootToSelect = when (saved) {
            30_000L -> binding.time30s.root
            60_000L -> binding.time1m.root
            15 * 60_000L -> binding.time15m.root
            30 * 60_000L -> binding.time30m.root
            Long.MAX_VALUE -> binding.timeNever.root
            else -> binding.time5m.root
        }
        if (binding.switchAutoLock.isChecked) selectTimeOption(rootToSelect)
    }

    private fun setTimeOptionsEnabled(enabled: Boolean) {
        val views = listOf(
            binding.time30s.root,
            binding.time1m.root,
            binding.time5m.root,
            binding.time15m.root,
            binding.time30m.root,
            binding.timeNever.root
        )
        for (v in views) {
            v.isEnabled = enabled
            v.alpha = if (enabled) 1f else 0.45f
        }
    }

    private fun clearSelectionCheckmarks() {
        selectedTimeOption?.findViewById<ImageView>(R.id.ivCheck)?.visibility = View.GONE
        selectedTimeOption = null

        val views = listOf(
            binding.time30s.root,
            binding.time1m.root,
            binding.time5m.root,
            binding.time15m.root,
            binding.time30m.root,
            binding.timeNever.root
        )
        for (v in views) {
            v.findViewById<ImageView>(R.id.ivCheck)?.visibility = View.GONE
            v.findViewById<TextView>(R.id.tvTimeLabel)?.setTextColor(
                ContextCompat.getColor(this, R.color.colorTextPrimary)
            )
        }
    }

    private fun selectTimeOption(view: View) {
        selectedTimeOption?.findViewById<ImageView>(R.id.ivCheck)?.visibility = View.GONE
        selectedTimeOption?.findViewById<TextView>(R.id.tvTimeLabel)?.setTextColor(
            ContextCompat.getColor(this, R.color.colorTextPrimary)
        )

        view.findViewById<ImageView>(R.id.ivCheck).visibility = View.VISIBLE
        view.findViewById<TextView>(R.id.tvTimeLabel).setTextColor(
            ContextCompat.getColor(this, R.color.colorButtonBlue)
        )

        selectedTimeOption = view
    }
}
