package com.docnest.app

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityOcrEditBinding
import java.util.Calendar
import java.util.Locale

class OcrEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOcrEditBinding
    private var details: OcrDetails = OcrDetails()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOcrEditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        details = OcrDetails.fromJson(intent.getStringExtra("OCR_DETAILS_JSON"))

        setupToolbar()
        setupDatePicker()
        setupEmiSwitch()
        bindData()
        setupButtons()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener {
            setResult(RESULT_CANCELED)
            onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun bindData() {
        binding.etProductName.setText(details.productName ?: "")
        binding.etPurchaseDate.setText(details.purchaseDate ?: "")
        binding.etWarranty.setText(details.warrantyMonths?.toString() ?: "")
        binding.etPrice.setText(details.totalAmount?.replace("₹", "")?.replace(",", "") ?: "")
        binding.etSeller.setText(details.seller ?: "")
        binding.etSerialNumber.setText(details.invoiceOrSerial ?: "")

        binding.switchEmi.isChecked = true
        binding.llEmiDetails.visibility = View.VISIBLE
    }

    private fun setupDatePicker() {
        binding.etPurchaseDate.setOnClickListener {
            val calendar = Calendar.getInstance()
            DatePickerDialog(
                this,
                { _, year, month, day ->
                    binding.etPurchaseDate.setText(
                        String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
                    )
                },
                calendar.get(Calendar.YEAR),
                calendar.get(Calendar.MONTH),
                calendar.get(Calendar.DAY_OF_MONTH)
            ).show()
        }
    }

    private fun setupEmiSwitch() {
        binding.switchEmi.setOnCheckedChangeListener { _, isChecked ->
            binding.llEmiDetails.visibility = if (isChecked) View.VISIBLE else View.GONE
        }
    }

    private fun setupButtons() {
        binding.btnCancel.setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }

        binding.btnSaveChanges.setOnClickListener {
            val pd = binding.etPurchaseDate.text?.toString()?.trim()
            val wm = binding.etWarranty.text?.toString()?.trim()?.toIntOrNull()

            val updated = details.copy(
                productName = binding.etProductName.text?.toString()?.trim().takeIf { !it.isNullOrBlank() },
                purchaseDate = pd.takeIf { !it.isNullOrBlank() },
                warrantyMonths = wm,
                warrantyExpiry = OcrFieldExtractor.computeExpiry(pd, wm),
                totalAmount = binding.etPrice.text?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let { "₹$it" },
                seller = binding.etSeller.text?.toString()?.trim().takeIf { !it.isNullOrBlank() },
                invoiceOrSerial = binding.etSerialNumber.text?.toString()?.trim().takeIf { !it.isNullOrBlank() }
            )

            val data = Intent().apply {
                putExtra("OCR_DETAILS_JSON", updated.toJson())
            }
            setResult(RESULT_OK, data)
            finish()
        }
    }
}
