// DocumentsShareActivity.kt
package com.docnest.app

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityDocumentsShareBinding
import com.docnest.app.databinding.ItemShareOptionBinding

class DocumentsShareActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDocumentsShareBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDocumentsShareBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbarShare.setNavigationOnClickListener { finish() }

        setupOption(
            binding.optionTimed,
            R.drawable.ic_timer,
            "Timed Access Share",
            "Share with auto-expiry timer",
            true
        )

        setupOption(
            binding.optionQr,
            R.drawable.ic_qr,
            "QR Code",
            "Generate scannable QR code"
        )

        setupOption(
            binding.optionUsb,
            R.drawable.ic_usb,
            "USB / File Export",
            "Export encrypted file to storage"
        )

        setupOption(
            binding.optionWifi,
            R.drawable.ic_wifi,
            "Wi-Fi Direct",
            "Share directly to nearby device"
        )
    }

    private fun setupOption(
        item: ItemShareOptionBinding,
        icon: Int,
        title: String,
        desc: String,
        recommended: Boolean = false
    ) {
        item.iconOption.setImageResource(icon)
        item.tvOptionTitle.text = title
        item.tvOptionDesc.text = desc
        item.tvOptionBadge.visibility = if (recommended) View.VISIBLE else View.GONE

        item.root.setOnClickListener {
            Toast.makeText(this, title, Toast.LENGTH_SHORT).show()
        }
    }
}
