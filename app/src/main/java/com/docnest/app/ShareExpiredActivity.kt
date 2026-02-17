package com.docnest.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityShareExpiredBinding

class ShareExpiredActivity : AppCompatActivity() {

    private lateinit var binding: ActivityShareExpiredBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityShareExpiredBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Setup toolbar
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // Return to dashboard
        binding.btnReturn.setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
    }
}
