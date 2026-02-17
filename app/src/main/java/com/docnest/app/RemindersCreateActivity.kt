package com.docnest.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityRemindersCreateBinding
import com.google.android.material.datepicker.MaterialDatePicker

class RemindersCreateActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemindersCreateBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRemindersCreateBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbarCreate.setNavigationOnClickListener { finish() }

        binding.etDate.setOnClickListener {
            val picker = MaterialDatePicker.Builder.datePicker().build()
            picker.show(supportFragmentManager, "DATE_PICKER")
            picker.addOnPositiveButtonClickListener {
                binding.etDate.setText(picker.headerText)
            }
        }

        binding.btnCreateReminder.setOnClickListener { finish() }
    }
}
