package com.docnest.app.fragments

import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.ImageView
import androidx.fragment.app.Fragment
import com.docnest.app.*
import com.docnest.app.databinding.FragmentSettingsBinding

class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentSettingsBinding.bind(view)

        // ✅ ensure prefs ready
        runCatching { SecurityCore.init(requireContext().applicationContext) }

        setupToolbar()
        setupGeneral()
        setupSecurity()
        setupDataAndStorage()
        setupAbout()
        setupLockVault()

        // initial
        updateStorageLabel()
        updateAboutVersion()
    }

    override fun onResume() {
        super.onResume()
        // ✅ big-app behavior: refresh dynamic values when user returns
        updateStorageLabel()
        updateAboutVersion()
    }

    // ---------------- TOOLBAR ----------------
    private fun setupToolbar() {
        binding.toolbarSettings.setNavigationOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
    }

    // ---------------- GENERAL ----------------
    private fun setupGeneral() {
        binding.containerSettingsNotifications.apply {
            tvTitle.text = "Notifications"
            setRowIcon(root.findViewById(R.id.ivIcon), R.drawable.ic_bell_alert)
            root.setOnClickListener {
                startActivity(Intent(requireContext(), RemindersSettingsActivity::class.java))
            }
        }
    }

    // ---------------- SECURITY ----------------
    private fun setupSecurity() {
        binding.containerSettingsSecurity.apply {
            tvTitle.text = "Security Settings"
            setRowIcon(root.findViewById(R.id.ivIcon), R.drawable.ic_lock)
            root.setOnClickListener {
                startActivity(Intent(requireContext(), SecurityActivity::class.java))
            }
        }
    }

    // ---------------- DATA & STORAGE ----------------
    private fun setupDataAndStorage() {
        binding.containerSettingsStorage.apply {
            tvTitle.text = "Storage Usage"
            tvValue.text = "0 MB"
            setRowIcon(root.findViewById(R.id.ivIcon), R.drawable.ic_storage)
            root.setOnClickListener {
                startActivity(Intent(requireContext(), SettingsStorageActivity::class.java))
            }
        }

        binding.containerSettingsBackup.apply {
            tvTitle.text = "Backup & Restore"
            setRowIcon(root.findViewById(R.id.ivIcon), R.drawable.ic_backup)
            root.setOnClickListener {
                startActivity(Intent(requireContext(), BackupActivity::class.java))
            }
        }
    }

    // ---------------- ABOUT ----------------
    private fun setupAbout() {
        binding.containerSettingsAbout.apply {
            tvTitle.text = "About App"
            tvValue.text = "v1.0.0"
            setRowIcon(root.findViewById(R.id.ivIcon), R.drawable.ic_info)
            root.setOnClickListener {
                startActivity(Intent(requireContext(), SettingsAboutActivity::class.java))
            }
        }

        binding.containerSettingsPrivacy.apply {
            tvTitle.text = "Privacy Policy"
            setRowIcon(root.findViewById(R.id.ivIcon), R.drawable.ic_shield)
            root.setOnClickListener {
                // open later
            }
        }
    }

    // ---------------- LOCK VAULT ----------------
    private fun setupLockVault() {
        binding.btnLockVault.setOnClickListener { goLock() }
    }

    private fun goLock() {
        val ctx = requireActivity()

        // 1) lock immediately
        runCatching { SecurityCore.lockNow("Manual lock") }

        // 2) open unlock screen (make it top, don’t stack)
        val i = Intent(ctx, VaultUnlockActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        // small delay prevents race with any “restricted overlay” logic
        binding.root.postDelayed({
            runCatching { ctx.startActivity(i) }
                .onFailure {
                    it.printStackTrace()
                    android.widget.Toast.makeText(
                        ctx,
                        "Unlock screen not found. Check manifest for VaultUnlockActivity.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
        }, 80)
    }

    // ---------------- DYNAMIC LABELS ----------------
    private fun updateStorageLabel() {
        binding.root.post {
            runCatching {
                val usedBytes = StorageUtil.getAppStorageBytes(requireContext())
                binding.containerSettingsStorage.tvValue.text =
                    Formatter.formatShortFileSize(requireContext(), usedBytes)
            }.onFailure {
                // keep "0 MB"
            }
        }
    }

    private fun updateAboutVersion() {
        runCatching {
            val pInfo = requireContext().packageManager.getPackageInfo(requireContext().packageName, 0)
            binding.containerSettingsAbout.tvValue.text = "v${pInfo.versionName}"
        }
    }

    // ---------------- UTIL ----------------
    private fun setRowIcon(iv: ImageView?, res: Int) {
        iv?.setImageResource(res)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
