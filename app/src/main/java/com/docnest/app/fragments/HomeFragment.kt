package com.docnest.app.fragments

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.*
import com.docnest.app.databinding.FragmentHomeBinding
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private var lastClickAt = 0L
    private val debounceMs = 450L

    private var expiringAdapter: HomeDocAdapter? = null
    private var billsAdapter: HomeDocAdapter? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setInitialStatsToZero()

        applyHomeInsets() // ✅ notch/nav safe, no UI overlap/cut

        setupHeaderClicks()
        setupEncryptionClick()
        setupStatsClicks()
        setupQuickActions()
        setupQuickAddFab()
        setupSectionClicks()

        setupHomeLists()
        refreshHomeLists()
    }

    override fun onResume() {
        super.onResume()
        refreshHomeLists()
    }

    private fun setupHomeLists() {
        val rvExpiring = binding.root.findViewById<RecyclerView>(R.id.rvExpiring)
        val rvBills = binding.root.findViewById<RecyclerView>(R.id.rvBills)

        rvExpiring.layoutManager = LinearLayoutManager(requireContext())
        rvBills.layoutManager = LinearLayoutManager(requireContext())

        // ✅ smoother inside NestedScrollView
        rvExpiring.isNestedScrollingEnabled = false
        rvBills.isNestedScrollingEnabled = false

        expiringAdapter = HomeDocAdapter { row ->
            val i = Intent(requireContext(), DocumentsSecureViewActivity::class.java).apply {
                putExtra("DOC_ID", row.docId)
            }
            startActivity(i)
        }

        billsAdapter = HomeDocAdapter { row ->
            val i = Intent(requireContext(), DocumentsSecureViewActivity::class.java).apply {
                putExtra("DOC_ID", row.docId)
            }
            startActivity(i)
        }

        rvExpiring.adapter = expiringAdapter
        rvBills.adapter = billsAdapter
    }

    /**
     * ✅ Big-app behavior:
     * - Reads real saved OCR docs from internal storage (filesDir/secure_docs)
     * - Expiring uses expiryDate OR warrantyExpiry and shows countdown like "5h / 1d / 2d / 12d"
     * - Bills uses docs that look like bills (amount present) else shows recent docs
     * - Stats are real and refresh on resume
     */
    private fun refreshHomeLists() {
        val docs = DocumentStore.listDocs(requireContext())
        val totalCount = docs.size

        // Bills = docs that contain an amount (OCR extracted)
        val billDocs = docs.filter { meta ->
            val d = OcrDetails.fromJson(meta.detailsJson)
            !d.totalAmount.isNullOrBlank()
        }

        // Expiring = expiryDate OR warrantyExpiry within next 30 days
        val expiringDocs = docs.mapNotNull { meta ->
            val d = OcrDetails.fromJson(meta.detailsJson)

            val expiryIso: String? =
                d.expiryDate?.trim().takeIf { !it.isNullOrBlank() }
                    ?: d.warrantyExpiry?.trim().takeIf { !it.isNullOrBlank() }

            val days = daysUntil(expiryIso)
            if (days != null && days in 0..30) {
                val expiryMillis =
                    SecureDate.parseYyyyMmDdToMillis(expiryIso ?: "") ?: return@mapNotNull null

                val right = ReminderCenter.nextReminderForExpiry(expiryMillis)?.label
                    ?: ReminderCenter.countdownTextTo(expiryMillis)

                HomeDocRow(
                    docId = meta.docId,
                    title = meta.title,
                    subtitle = meta.subtitle,
                    rightText = right
                )
            } else null
        }

        val expiringSoon = expiringDocs.take(3)

        val billsList = (if (billDocs.isNotEmpty()) billDocs else docs)
            .take(3)
            .map { meta ->
                HomeDocRow(
                    docId = meta.docId,
                    title = meta.title,
                    subtitle = meta.subtitle,
                    rightText = "Saved"
                )
            }

        // ✅ update stats
        val expiringCount = expiringDocs.size
        val billsCount = billDocs.size
        val securedCount = totalCount

        setStatValue(binding.cardTotal.root, totalCount.toString())
        setStatValue(binding.cardExpiring.root, expiringCount.toString())
        setStatValue(binding.cardBills.root, billsCount.toString())
        setStatValue(binding.cardSecured.root, securedCount.toString())

        // ✅ Expiring: empty/list toggle + clear adapter to avoid stale items
        val emptyExpiring = binding.root.findViewById<View>(R.id.emptyExpiring)
        val rvExpiring = binding.root.findViewById<RecyclerView>(R.id.rvExpiring)
        if (expiringSoon.isEmpty()) {
            emptyExpiring.visibility = View.VISIBLE
            rvExpiring.visibility = View.GONE
            expiringAdapter?.submit(emptyList())
        } else {
            emptyExpiring.visibility = View.GONE
            rvExpiring.visibility = View.VISIBLE
            expiringAdapter?.submit(expiringSoon)
        }

        // ✅ Bills: empty/list toggle + clear adapter to avoid stale items
        val emptyBills = binding.root.findViewById<View>(R.id.emptyBills)
        val rvBills = binding.root.findViewById<RecyclerView>(R.id.rvBills)
        if (billsList.isEmpty()) {
            emptyBills.visibility = View.VISIBLE
            rvBills.visibility = View.GONE
            billsAdapter?.submit(emptyList())
        } else {
            emptyBills.visibility = View.GONE
            rvBills.visibility = View.VISIBLE
            billsAdapter?.submit(billsList)
        }
    }

    private fun daysUntil(dateStr: String?): Int? {
        if (dateStr.isNullOrBlank()) return null
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val target = sdf.parse(dateStr.trim()) ?: return null

            // compare at start-of-day to avoid “flips” during the day
            val calNow = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val calTarget = Calendar.getInstance().apply {
                time = target
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val diff = calTarget.timeInMillis - calNow.timeInMillis
            (diff / (1000L * 60 * 60 * 24)).toInt()
        } catch (_: Exception) {
            null
        }
    }

    private fun setInitialStatsToZero() {
        setStatValue(binding.cardTotal.root, "0")
        setStatValue(binding.cardExpiring.root, "0")
        setStatValue(binding.cardBills.root, "0")
        setStatValue(binding.cardSecured.root, "0")
    }

    /**
     * ✅ Updates the TextView that looks like the COUNT,
     * by picking the one with the largest textSize in the stat card.
     */
    private fun setStatValue(cardRoot: View, value: String) {
        val tv = findBestStatValueTextView(cardRoot)
        if (tv != null) tv.text = value
    }

    private fun findBestStatValueTextView(root: View): TextView? {
        val all = ArrayList<TextView>(6)
        collectTextViews(root, all)
        if (all.isEmpty()) return null
        return all.maxByOrNull { it.textSize }
    }

    private fun collectTextViews(v: View, out: MutableList<TextView>) {
        if (v is TextView) {
            out.add(v)
            return
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                collectTextViews(v.getChildAt(i), out)
            }
        }
    }

    private fun setupHeaderClicks() {
        binding.ivSearch.setOnClickListener(debouncedClick {
            startActivity(Intent(requireContext(), SearchActivity::class.java))
        })

        binding.ivGrid.setOnClickListener(debouncedClick {
            startActivity(Intent(requireContext(), CategoriesActivity::class.java))
        })
    }

    private fun setupEncryptionClick() {
        binding.layoutEncryption.setOnClickListener(debouncedClick {
            startActivity(Intent(requireContext(), SecurityActivity::class.java))
        })
    }

    private fun setupStatsClicks() {
        binding.cardTotal.root.setOnClickListener(debouncedClick {
            switchBottomTab(R.id.nav_documents)
        })

        binding.cardExpiring.root.setOnClickListener(debouncedClick {
            startActivity(Intent(requireContext(), RemindersExpiringActivity::class.java))
        })

        binding.cardBills.root.setOnClickListener(debouncedClick {
            startActivity(Intent(requireContext(), RemindersBillsActivity::class.java))
        })

        binding.cardSecured.root.setOnClickListener(debouncedClick {
            startActivity(Intent(requireContext(), SecurityActivity::class.java))
        })
    }

    private fun setupQuickActions() {
        binding.cardQuickActions.setOnClickListener(debouncedClick {
            QuickActionsBottomSheet().show(parentFragmentManager, "QuickActions")
        })
    }

    private fun setupQuickAddFab() {
        binding.fabQuickAdd.setOnClickListener(debouncedClick {
            QuickActionsBottomSheet().show(parentFragmentManager, "QuickActions")
        })
    }

    private fun setupSectionClicks() {
        binding.root.findViewById<View?>(R.id.tvViewAllExpiring)?.setOnClickListener(debouncedClick {
            startActivity(Intent(requireContext(), RemindersExpiringActivity::class.java))
        })

        binding.root.findViewById<View?>(R.id.tvViewAllBills)?.setOnClickListener(debouncedClick {
            startActivity(Intent(requireContext(), RemindersBillsActivity::class.java))
        })
    }

    private fun switchBottomTab(menuId: Int) {
        val nav = activity?.findViewById<BottomNavigationView>(R.id.bottomNavigation) ?: return
        nav.selectedItemId = menuId
    }

    private fun debouncedClick(action: () -> Unit): View.OnClickListener {
        return View.OnClickListener {
            val now = SystemClock.elapsedRealtime()
            if (now - lastClickAt >= debounceMs) {
                lastClickAt = now
                action()
            }
        }
    }

    /**
     * ✅ Makes header + scroll + FAB safe on:
     * - Notches (status bar)
     * - Gesture nav (bottom nav bar)
     * - Different OEM inset behaviors
     *
     * DOES NOT change your design; only adds padding/margins dynamically.
     */
    private fun applyHomeInsets() {
        val root = binding.root
        val header = binding.layoutHeader
        val scroll = binding.scrollHome
        val fab = binding.fabQuickAdd

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())

            // Push header down below status bar without changing existing padding values
            header.setPadding(
                header.paddingLeft,
                sys.top + header.paddingTop,
                header.paddingRight,
                header.paddingBottom
            )

            // Give scroll bottom padding so content never hides behind nav bar / FAB
            scroll.setPadding(
                scroll.paddingLeft,
                scroll.paddingTop,
                scroll.paddingRight,
                sys.bottom + 24 /* base */ + 72 /* FAB breathing room */
            )

            // Lift FAB above gesture navbar
            fab.updateLayoutParams<ConstraintLayout.LayoutParams> {
                bottomMargin = sys.bottom + 20
            }

            insets
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
