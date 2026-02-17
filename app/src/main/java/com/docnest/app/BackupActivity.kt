package com.docnest.app

import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import androidx.core.os.bundleOf
import com.docnest.app.databinding.ActivityBackupBinding

class BackupActivity : LockedActivity() {

    private lateinit var binding: ActivityBackupBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        runCatching { SecurityCore.init(applicationContext) }

        binding = ActivityBackupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbarBackup)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.toolbarBackup.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // ✅ Listen once: when backup completes, update UI immediately
        supportFragmentManager.setFragmentResultListener(
            BackupCreateBottomSheet.RESULT_BACKUP_CREATED,
            this
        ) { _, _ ->
            refreshLastBackupCard()
        }

        binding.btnCreateBackup.setOnClickListener {
            BackupCreateBottomSheet().show(supportFragmentManager, BackupCreateBottomSheet.TAG)
        }

        binding.btnRestoreBackup.setOnClickListener {
            startActivity(Intent(this, BackupRestoreActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshLastBackupCard()
    }

    private fun refreshLastBackupCard() {
        val meta = SecurityCore.getLastBackupMeta()
        if (meta == null) {
            // If you have IDs in your Backup screen, bind them; if not, skip.
            runCatching {
                binding.tvLastBackupTime.text = "Never"
                binding.tvLastBackupSize.text = "0 MB"
                binding.tvLastBackupDocs.text = "0"
            }
            return
        }

        runCatching {
            binding.tvLastBackupTime.text = TimeUtil.formatBackupTime(meta.timestampMs)
            binding.tvLastBackupSize.text = Formatter.formatShortFileSize(this, meta.sizeBytes)
            binding.tvLastBackupDocs.text = meta.docCount.toString()
        }
    }
}
