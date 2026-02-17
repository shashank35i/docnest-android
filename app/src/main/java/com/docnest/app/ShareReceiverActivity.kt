package com.docnest.app

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityShareReceiveBinding
import org.json.JSONObject

class ShareReceiverActivity : AppCompatActivity() {

    private lateinit var binding: ActivityShareReceiveBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityShareReceiveBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        val data = intent?.data
        val payloadEncoded = data?.getQueryParameter("payload")

        val payloadJson = payloadEncoded?.let { SharePayloadCodec.decode(it) }
        if (payloadJson.isNullOrBlank()) {
            binding.tvTitle.text = getString(R.string.invalid_qr)
            binding.tvSubtitle.text = getString(R.string.invalid_qr_desc)
            return
        }

        val o = runCatching { JSONObject(payloadJson) }.getOrNull()
        val title = o?.optString("title", "Document") ?: "Document"

        binding.tvTitle.text = getString(R.string.ready_to_receive)
        binding.tvSubtitle.text = getString(R.string.receiving_desc, title)

        binding.btnOpenBluetooth.setOnClickListener {
            // Opens Bluetooth settings to make transfer easy (offline)
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
