package com.docnest.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityBackupSuccessBinding

class BackupSuccessActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBackupSuccessBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBackupSuccessBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Return Home button
        binding.btnReturnHome.setOnClickListener {
            finish()
        }

        // Tap anywhere to close (optional UX)
        binding.root.setOnClickListener {
            finish()
        }
    }
}
