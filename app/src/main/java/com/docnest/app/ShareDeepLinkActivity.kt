package com.docnest.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class ShareDeepLinkActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val data: Uri? = intent?.data
        val encoded = data?.getQueryParameter("payload")

        if (encoded.isNullOrBlank()) {
            toast(getString(R.string.share_invalid_qr))
            finish(); return
        }

        val json = SharePayloadCodec.decode(encoded)
        if (json.isNullOrBlank()) {
            toast(getString(R.string.share_invalid_qr))
            finish(); return
        }

        ShareSession.save(this, json)

        // Go to a simple screen or directly to Documents list
        startActivity(Intent(this, ShareSetupActivity::class.java))
        finish()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
