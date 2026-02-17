package com.docnest.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.button.MaterialButton
import kotlin.math.max

class OnboardingActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "secure_vault_prefs"
        private const val KEY_DONE = "onboarding_done"
    }

    private lateinit var root: ConstraintLayout
    private lateinit var pager: ViewPager2
    private lateinit var tvSkip: TextView
    private lateinit var btnContinue: MaterialButton
    private lateinit var dotsRow: LinearLayout
    private lateinit var dotViews: List<View>

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val allGranted = PermissionGate.requiredPermissions().all { p -> result[p] == true }
            if (allGranted) {
                completeAndGoMain()
            } else {
                showPermissionBlockedDialog()
                // keep button text correct even after dialog
                refreshCta(pager.currentItem)
            }
        }

    private val pages: List<PageModel> by lazy {
        listOf(
            PageModel(
                bgRes = R.drawable.bg_onboarding_blue,
                tileBgRes = R.drawable.bg_tile_blue,
                iconRes = R.drawable.ic_shield_outline,
                title = "Welcome to DocNest",
                subtitle = "Your personal digital identity manager\nthat keeps everything encrypted and\noffline."
            ),
            PageModel(
                bgRes = R.drawable.bg_onboarding_teal,
                tileBgRes = R.drawable.bg_tile_teal,
                iconRes = R.drawable.ic_shield_outline,
                title = "100% Offline & Encrypted",
                subtitle = "All your documents are stored locally\nwith military-grade AES-256 encryption.\nNo cloud, no tracking."
            ),
            PageModel(
                bgRes = R.drawable.bg_onboarding_purple,
                tileBgRes = R.drawable.bg_tile_purple,
                iconRes = R.drawable.ic_folder_outline,
                title = "Smart Organization",
                subtitle = "Automatically categorize documents, set\nreminders for expiry dates, and never\nmiss important deadlines."
            ),
            PageModel(
                bgRes = R.drawable.bg_onboarding_teal2,
                tileBgRes = R.drawable.bg_tile_cyan,
                iconRes = R.drawable.ic_upload_outline,
                title = "Secure Sharing",
                subtitle = "Share documents with timed access,\npassword protection, and screenshot\nblocking for maximum security."
            )
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // If already done + permissions ok, skip onboarding
        if (isOnboardingDone() && PermissionGate.allRequiredGranted(this)) {
            goMain()
            return
        }

        setContentView(R.layout.activity_onboarding)

        root = findViewById(R.id.rootOnboarding)
        pager = findViewById(R.id.pager)
        tvSkip = findViewById(R.id.tvSkip)
        btnContinue = findViewById(R.id.btnContinue)
        dotsRow = findViewById(R.id.dots)

        // ✅ force black text + visible always
        btnContinue.isAllCaps = false
        btnContinue.setTextColor(Color.parseColor("#0B2A4A"))
        btnContinue.textSize = 16f
        applyContinueButtonStyle()

        dotViews = listOf(
            findViewById(R.id.dot0),
            findViewById(R.id.dot1),
            findViewById(R.id.dot2),
            findViewById(R.id.dot3)
        )

        pager.adapter = OnboardingAdapter(pages)
        pager.offscreenPageLimit = 1

        applyPageTheme(0)
        updateDots(0, animate = false)
        refreshCta(0)

        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                applyPageTheme(position)
                updateDots(position, animate = true)
                refreshCta(position)
            }
        })

        tvSkip.setOnClickListener {
            // Big apps: skip still checks permissions then enters app
            ensurePermissionsThenProceed()
        }

        btnContinue.setOnClickListener {
            val pos = pager.currentItem
            if (pos < pages.lastIndex) {
                pager.currentItem = pos + 1
            } else {
                ensurePermissionsThenProceed()
            }
        }
    }

    private fun refreshCta(position: Int) {
        val isLast = position == pages.lastIndex
        btnContinue.text = if (isLast) "Get Started" else "Continue"
        applyContinueButtonStyle()
    }


    private fun ensurePermissionsThenProceed() {
        val missing = PermissionGate.missingPermissions(this)
        if (missing.isEmpty()) {
            completeAndGoMain()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }
    private fun applyContinueButtonStyle() {
        btnContinue.setBackgroundResource(R.drawable.bg_continue_outline)

        // ✅ IMPORTANT: remove Material tint that makes it pink
        btnContinue.backgroundTintList = null

        // keep your text styling
        btnContinue.isAllCaps = false
        btnContinue.setTextColor(Color.parseColor("#0B2A4A"))
        btnContinue.textSize = 16f
    }

    private fun completeAndGoMain() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DONE, true)
            .apply()
        goMain()
    }

    private fun goMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
        overridePendingTransition(0, 0)
    }

    private fun isOnboardingDone(): Boolean =
        getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_DONE, false)

    private fun applyPageTheme(position: Int) {
        root.setBackgroundResource(pages[position].bgRes)
    }

    private fun updateDots(active: Int, animate: Boolean) {
        val activeW = dp(28)
        val inactiveW = dp(6)
        val h = dp(6)

        dotViews.forEachIndexed { i, v ->
            val lp = v.layoutParams as ViewGroup.MarginLayoutParams
            val targetW = if (i == active) activeW else inactiveW

            if (animate) animateWidth(v, max(1, lp.width), targetW)
            else {
                lp.width = targetW
                v.layoutParams = lp
            }

            lp.height = h
            v.layoutParams = lp

            v.background = if (i == active) getDrawable(R.drawable.dot_active_pill)
            else getDrawable(R.drawable.dot_inactive_circle)
        }
    }

    private fun animateWidth(view: View, from: Int, to: Int) {
        if (from == to) return
        val diff = to - from
        val steps = 10
        var step = 0
        val r = object : Runnable {
            override fun run() {
                step++
                val t = step.toFloat() / steps
                val w = (from + diff * t).toInt()
                val lp = view.layoutParams as ViewGroup.MarginLayoutParams
                lp.width = w
                view.layoutParams = lp
                if (step < steps) view.postDelayed(this, 10L)
            }
        }
        view.post(r)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun showPermissionBlockedDialog() {
        AlertDialog.Builder(this)
            .setTitle("Permissions required")
            .setMessage(
                "DocNest needs:\n\n" +
                        "• Camera (scan documents)\n" +
                        "• Photos (import from gallery)\n" +
                        "• Notifications (expiry reminders)\n\n" +
                        "Please enable them in Settings to continue."
            )
            .setCancelable(false)
            .setPositiveButton("Open Settings") { _, _ -> openAppSettings() }
            .setNegativeButton("Try Again") { d, _ ->
                d.dismiss()
                ensurePermissionsThenProceed()
            }
            .show()
    }

    private fun openAppSettings() {
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        startActivity(i)
    }

    // ===== Model + Adapter (same file) =====

    private data class PageModel(
        val bgRes: Int,
        val tileBgRes: Int,
        val iconRes: Int,
        val title: String,
        val subtitle: String
    )

    private class OnboardingAdapter(private val pages: List<PageModel>) :
        RecyclerView.Adapter<OnboardingAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_onboarding_page, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = pages.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.bind(pages[position])
        }

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivTile: ImageView = itemView.findViewById(R.id.ivTile)
            private val tvTitle: TextView = itemView.findViewById(R.id.tvTitle)
            private val tvSubtitle: TextView = itemView.findViewById(R.id.tvSubtitle)

            fun bind(p: PageModel) {
                ivTile.setBackgroundResource(p.tileBgRes)
                ivTile.setImageResource(p.iconRes)
                tvTitle.text = p.title
                tvSubtitle.text = p.subtitle
            }
        }
    }

    // ===== Permission helper (same file) =====
    private object PermissionGate {

        fun requiredPermissions(): List<String> {
            val list = ArrayList<String>()

            list.add(android.Manifest.permission.CAMERA)

            if (android.os.Build.VERSION.SDK_INT >= 33) {
                list.add(android.Manifest.permission.READ_MEDIA_IMAGES)
                list.add(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                @Suppress("DEPRECATION")
                list.add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }

            return list
        }

        fun allRequiredGranted(ctx: Context): Boolean {
            return requiredPermissions().all { p ->
                ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
            }
        }

        fun missingPermissions(ctx: Context): List<String> {
            return requiredPermissions().filter { p ->
                ContextCompat.checkSelfPermission(ctx, p) != PackageManager.PERMISSION_GRANTED
            }
        }
    }
}
