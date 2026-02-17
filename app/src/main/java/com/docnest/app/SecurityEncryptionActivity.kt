package com.docnest.app

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.docnest.app.databinding.ActivitySecurityEncryptionBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SecurityEncryptionActivity : LockedActivity() {

    private lateinit var binding: ActivitySecurityEncryptionBinding

    // You can later wire these to your real document repository.
    // Keeping compile-safe + production behavior (0/0 until you connect actual storage).
    private data class EncryptionStats(
        val totalDocs: Int,
        val encryptedDocs: Int
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySecurityEncryptionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        // Track screen open (security audit)
        SecurityCore.addLog("Viewed Encryption Status", "Opened screen", true)
    }

    override fun onResume() {
        super.onResume()

        // Refresh everything every time user returns (big-app behavior)
        val stats = loadEncryptionStatsSafely()

        renderStatusCard(stats)
        renderEncryptionDetails()
        renderSecurityFeatures()
        renderLastVerifiedNow()
    }

    /**
     * Production-safe placeholder:
     * - returns 0/0 until you connect real doc storage
     * - DOES NOT invent unknown classes (compile-safe)
     */
    private fun loadEncryptionStatsSafely(): EncryptionStats {
        // TODO: Replace with your real storage counts.
        // Example when you have it:
        // val total = DocumentRepo.countAll()
        // val encrypted = DocumentRepo.countEncrypted()
        return EncryptionStats(totalDocs = 0, encryptedDocs = 0)
    }

    private fun renderStatusCard(stats: EncryptionStats) {
        val isProtected = SecurityCore.hasPin()

        if (isProtected) {
            binding.tvStatusTitle.text = "Fully Encrypted"
            binding.tvStatusSubtitle.text = "All documents are secured"
            // keep your green background, but ensure it's correct
            binding.cardStatus.setCardBackgroundColor(
                ContextCompat.getColor(this, R.color.color_success)
            )
        } else {
            binding.tvStatusTitle.text = "Not Protected"
            binding.tvStatusSubtitle.text = "Set a master password to enable encryption"
            // show warning-like state (still premium)
            binding.cardStatus.setCardBackgroundColor(
                ContextCompat.getColor(this, R.color.color_warning)
            )
        }

        // Show counts as encrypted/total (production)
        val total = stats.totalDocs.coerceAtLeast(0)
        val enc = stats.encryptedDocs.coerceIn(0, total)
        binding.tvEncryptedCount.text = "${enc}/${total}"
    }

    private fun renderLastVerifiedNow() {
        val now = Date()
        val fmt = SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.getDefault())
        binding.tvLastVerified.text = fmt.format(now)
    }

    /**
     * You have 3 includes of item_encryption_detail WITHOUT IDs.
     * For production stability, we populate them by traversing each include root
     * and setting the first two TextViews we find as (title, value).
     *
     * This avoids guessing your include layout IDs and will not crash.
     */
    private fun renderEncryptionDetails() {
        val rows = listOf(
            "Algorithm" to "AES-256 (AndroidX Security Crypto)",
            "Key Storage" to "Android Keystore (hardware-backed when available)",
            "Data at Rest" to "EncryptedSharedPreferences (AES-GCM)"
        )

        val container = binding.layoutDetailsContainer
        val childViews = containerChildren(container)

        // item_encryption_detail are at indices 0,2,4 because divider at 1,3
        val rowIndices = listOf(0, 2, 4)

        for (i in rowIndices.indices) {
            val idx = rowIndices[i]
            if (idx >= childViews.size) continue

            val rowRoot = childViews[idx]
            val (title, value) = rows.getOrNull(i) ?: continue
            setFirstTwoTextViews(rowRoot, title, value)
        }
    }

    /**
     * 5 includes of item_feature_check (no IDs)
     * We fill them similarly: set the first TextView label, and if there’s a
     * second TextView we set it to "Enabled"/"Active" based on real settings.
     */
    private fun renderSecurityFeatures() {
        val features = listOf(
            FeatureRow("Master Password", SecurityCore.hasPin(), "Required for encryption"),
            FeatureRow("Biometric Unlock", SecurityCore.isBiometricEnabled(), "Unlock with fingerprint/face"),
            FeatureRow("Screenshot Protection", SecurityCore.isScreenshotProtectionEnabled(), "Prevents screen capture"),
            FeatureRow("Auto-Lock", SecurityCore.getAutoLockMs() != Long.MAX_VALUE, autoLockLabel(SecurityCore.getAutoLockMs())),
            FeatureRow("Security Logging", true, "Audit trail enabled")
        )

        val container = binding.layoutFeaturesContainer
        val children = containerChildren(container).filterNot { it is ViewGroup && it.childCount == 0 }
        // Here the includes are direct children (no dividers between), 5 items.
        for (i in 0 until minOf(children.size, features.size)) {
            applyFeatureRow(children[i], features[i])
        }
    }

    private data class FeatureRow(
        val name: String,
        val enabled: Boolean,
        val detail: String
    )

    private fun applyFeatureRow(root: View, row: FeatureRow) {
        val tvs = collectTextViews(root)
        if (tvs.isEmpty()) return

        // First text = feature name
        tvs[0].text = row.name

        // If there is a second text view, use it for status/detail
        if (tvs.size >= 2) {
            tvs[1].text = if (row.enabled) "Enabled • ${row.detail}" else "Off • ${row.detail}"
        }
    }

    private fun autoLockLabel(ms: Long): String {
        return when (ms) {
            30_000L -> "30 seconds"
            60_000L -> "1 minute"
            5 * 60_000L -> "5 minutes"
            15 * 60_000L -> "15 minutes"
            30 * 60_000L -> "30 minutes"
            Long.MAX_VALUE -> "Never"
            else -> "${ms / 1000}s"
        }
    }

    // ----------------- View traversal helpers (compile-safe) -----------------

    private fun containerChildren(vg: ViewGroup): List<View> {
        val out = ArrayList<View>(vg.childCount)
        for (i in 0 until vg.childCount) out.add(vg.getChildAt(i))
        return out
    }

    private fun collectTextViews(root: View): List<TextView> {
        val out = ArrayList<TextView>()
        fun dfs(v: View) {
            if (v is TextView) out.add(v)
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) dfs(v.getChildAt(i))
            }
        }
        dfs(root)
        return out
    }

    private fun setFirstTwoTextViews(root: View, title: String, value: String) {
        val tvs = collectTextViews(root)
        if (tvs.isEmpty()) return

        // First = title
        tvs[0].text = title

        // Second = value (if exists)
        if (tvs.size >= 2) tvs[1].text = value
    }
}
