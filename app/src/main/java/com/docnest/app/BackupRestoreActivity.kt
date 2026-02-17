package com.docnest.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityBackupRestoreBinding

class BackupRestoreActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBackupRestoreBinding
    private var selectedBackupUri: Uri? = null
    private lateinit var tvBrowseHint: TextView

    // 📂 File picker
    private val filePickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let {
                selectedBackupUri = it

                // Persist permission
                contentResolver.takePersistableUriPermission(
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )

                // Update existing UI text (NO layout change)
                tvBrowseHint.text = getFileName(it)
                binding.btnRestoreData.isEnabled = true
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBackupRestoreBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        bindBrowseTextView()
        setupBrowseClick()
        setupRestore()
    }

    // ================= TOOLBAR =================
    private fun setupToolbar() {
        setSupportActionBar(binding.toolbarRestore)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.toolbarRestore.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
    }

    // ================= FIND EXISTING TEXTVIEW =================
    private fun bindBrowseTextView() {
        // Second TextView inside card_select_backup (Tap to browse files)
        tvBrowseHint =
            (binding.cardSelectBackup.getChildAt(0) as ViewGroup)
                .getChildAt(2) as TextView
    }

    // ================= BROWSE =================
    private fun setupBrowseClick() {
        binding.cardSelectBackup.setOnClickListener {
            openFilePicker()
        }
    }

    private fun openFilePicker() {
        filePickerLauncher.launch(
            arrayOf(
                "application/zip",
                "application/octet-stream",
                "*/*"
            )
        )
    }

    // ================= RESTORE =================
    private fun setupRestore() {
        binding.btnRestoreData.isEnabled = false

        binding.btnRestoreData.setOnClickListener {
            // Later: actual restore logic using selectedBackupUri
            startActivity(
                Intent(this, BackupSuccessActivity::class.java)
            )
        }
    }

    // ================= UTIL =================
    private fun getFileName(uri: Uri): String {
        var name = "Selected backup file"
        val cursor = contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex("_display_name")
                if (index >= 0) {
                    name = it.getString(index)
                }
            }
        }
        return name
    }
}
