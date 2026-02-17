package com.docnest.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityBackupFailedBinding

class BackupFailedActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBackupFailedBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBackupFailedBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnTryAgain.setOnClickListener {
            finish()
        }

        binding.tvCancel.setOnClickListener {
            finish()
        }
    }
}
