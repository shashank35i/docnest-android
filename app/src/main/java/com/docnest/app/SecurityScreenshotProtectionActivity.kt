package com.docnest.app

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.docnest.app.databinding.ActivityScreenshotProtectionBinding
import com.google.android.material.card.MaterialCardView

class SecurityScreenshotProtectionActivity : LockedActivity() {

    private lateinit var binding: ActivityScreenshotProtectionBinding
    private var bindingUi = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        runCatching { SecurityCore.init(applicationContext) }

        binding = ActivityScreenshotProtectionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        bindState()

        binding.switchEnable.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi) return@setOnCheckedChangeListener

            SecurityCore.setScreenshotProtection(isChecked)
            SecurityCore.applyScreenshotProtection(this, isChecked)

            bindingUi = true
            binding.switchRecording.isChecked = isChecked
            binding.switchRecording.isEnabled = isChecked
            binding.switchBanner.isEnabled = isChecked
            bindingUi = false

            renderStatusCard(isChecked)
        }

        binding.switchRecording.setOnCheckedChangeListener { _, _ ->
            if (bindingUi) return@setOnCheckedChangeListener
            bindingUi = true
            binding.switchRecording.isChecked = binding.switchEnable.isChecked
            bindingUi = false
        }

        binding.switchBanner.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi) return@setOnCheckedChangeListener
            SecurityCore.setScreenshotBannerEnabled(isChecked)
        }

        renderProtectedScreensList()
    }

    override fun onResume() {
        super.onResume()
        bindState()
    }

    private fun bindState() {
        val enabled = SecurityCore.isScreenshotProtectionEnabled()
        val banner = SecurityCore.isScreenshotBannerEnabled()

        bindingUi = true
        binding.switchEnable.isChecked = enabled
        binding.switchRecording.isChecked = enabled
        binding.switchRecording.isEnabled = enabled
        binding.switchBanner.isChecked = banner
        binding.switchBanner.isEnabled = enabled
        bindingUi = false

        SecurityCore.applyScreenshotProtection(this, enabled)
        renderStatusCard(enabled)
    }

    private fun renderStatusCard(enabled: Boolean) {
        val firstCard = findFirstCardRoot(binding.root) ?: binding.root
        val title = if (enabled) "Protection Active" else "Protection Off"
        val sub = if (enabled) "Screenshots and screen recording are blocked" else "Screenshots are allowed"
        setCardTitleSubtitle(firstCard, title, sub)
    }

    private fun renderProtectedScreensList() {
        val labels = listOf(
            "Home & Dashboard",
            "Documents & Files",
            "Reminders & Bills",
            "Security & Settings",
            "OCR / Scan Screens"
        )

        val allTVs = collectTextViews(binding.root)

        var idx = 0
        for (tv in allTVs) {
            if (idx >= labels.size) break
            val t = tv.text?.toString()?.trim().orEmpty()

            val looksLikeRowLabel = t.length in 0..18
            if (looksLikeRowLabel && (t.isEmpty() || t.equals("Enabled", true) || t.equals("Active", true))) {
                tv.text = labels[idx]
                idx++
            }
        }
    }

    private fun findFirstCardRoot(root: View): View? {
        fun dfs(v: View): View? {
            if (v is MaterialCardView) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) dfs(v.getChildAt(i))?.let { return it }
            return null
        }
        return dfs(root)
    }

    private fun setCardTitleSubtitle(card: View, title: String, subtitle: String) {
        card.post {
            val tvs = collectTextViews(card)
            if (tvs.isEmpty()) return@post

            val pos = tvs.map { tv ->
                val xy = IntArray(2)
                tv.getLocationOnScreen(xy)
                Triple(tv, xy[0], xy[1])
            }.sortedWith(compareBy({ it.third }, { it.second }))

            pos.getOrNull(0)?.first?.text = title
            pos.getOrNull(1)?.first?.text = subtitle
        }
    }

    private fun collectTextViews(root: View): List<TextView> {
        val out = ArrayList<TextView>()
        fun dfs(v: View) {
            if (v is TextView) out.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) dfs(v.getChildAt(i))
        }
        dfs(root)
        return out
    }
}
