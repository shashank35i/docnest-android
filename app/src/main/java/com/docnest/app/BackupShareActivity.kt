package com.docnest.app

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityBackupShareBinding

class BackupShareActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBackupShareBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBackupShareBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbarOfflineShare)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.toolbarOfflineShare.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        setupOptions()
    }

    private fun setupOptions() {
        val container = binding.layoutShareOptions

        if (container.childCount >= 3) {
            setupOption(container.getChildAt(0), R.drawable.ic_qr, "QR Code")
            setupOption(container.getChildAt(1), R.drawable.ic_wifi, "Wi-Fi Direct")
            setupOption(container.getChildAt(2), R.drawable.ic_usb, "USB Export")
        }
    }

    private fun setupOption(view: View, icon: Int, title: String) {
        view.findViewById<ImageView>(R.id.ivIcon).setImageResource(icon)
        view.findViewById<TextView>(R.id.tvTitle).text = title

        view.setOnClickListener {
            Toast.makeText(this, "$title selected", Toast.LENGTH_SHORT).show()
        }
    }
}
