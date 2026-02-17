package com.docnest.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivitySettingsAboutBinding
import com.docnest.app.databinding.ItemAboutOptionBinding

class SettingsAboutActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsAboutBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Toolbar
        setSupportActionBar(binding.toolbarAbout)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbarAbout.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        setupAboutOptions()
    }

    private fun setupAboutOptions() {

        // Website
        setupOption(
            binding.containerWebsite,
            icon = R.drawable.globe,
            title = "Website",
            subtitle = "Visit our official website"
        ) {
            openUrl("https://example.com")
        }

        // Contact Support
        setupOption(
            binding.containerSupport,
            icon = R.drawable.ic_support,
            title = "Contact Support",
            subtitle = "Get help or report an issue"
        ) {
            openEmail("support@example.com")
        }

        // Licenses
        setupOption(
            binding.containerLicenses,
            icon = R.drawable.ic_document,
            title = "Open Source Licenses",
            subtitle = "Libraries and acknowledgements"
        ) {
            // Open licenses screen later
        }
    }

    private fun setupOption(
        binding: ItemAboutOptionBinding,
        icon: Int,
        title: String,
        subtitle: String,
        onClick: () -> Unit
    ) {
        binding.ivIcon.setImageResource(icon)
        binding.tvTitle.text = title
        binding.tvSubtitle.text = subtitle
        binding.root.setOnClickListener { onClick() }
    }

    private fun openUrl(url: String) {
        startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
        )
    }

    private fun openEmail(email: String) {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:$email")
        }
        startActivity(intent)
    }
}
