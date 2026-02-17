// DocumentsCategoryActivity.kt
package com.docnest.app

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.card.MaterialCardView
import com.docnest.app.databinding.ActivityDocumentsCategoryBinding

class DocumentsCategoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDocumentsCategoryBinding
    private var selectedCard: MaterialCardView? = null
    private var selectedCategory: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDocumentsCategoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.topBar.setNavigationOnClickListener { finish() }

        setupCategories()
        setupContinue()
    }

    private fun setupCategories() {

        val cards = listOf(
            binding.cardCertificates to "Certificates",
            binding.cardBills to "Bills & Receipts",
            binding.cardFinancial to "Financial Documents",
            binding.cardOther to "Other"
        )

        cards.forEach { (card, name) ->
            card.setOnClickListener {

                // Reset previous selection
                selectedCard?.strokeWidth = 0

                // Highlight selected card
                card.strokeWidth = 3
                card.strokeColor = ContextCompat.getColor(
                    this,
                    R.color.color_primary
                )

                selectedCard = card
                selectedCategory = name
                binding.btnContinue.isEnabled = true
            }
        }
    }

    private fun setupContinue() {
        binding.btnContinue.setOnClickListener {

            if (binding.etDocumentName.text.isNullOrBlank()) {
                binding.etDocumentName.error = "Required"
                return@setOnClickListener
            }

            val intent = Intent(this, EditDocumentActivity::class.java)
            intent.putExtra("CATEGORY_NAME", selectedCategory)
            intent.putExtra("DOCUMENT_NAME", binding.etDocumentName.text.toString())
            startActivity(intent)
        }
    }
}
