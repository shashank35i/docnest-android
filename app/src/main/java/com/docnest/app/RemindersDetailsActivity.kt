package com.docnest.app

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityRemindersDetailsBinding

class RemindersDetailsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemindersDetailsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRemindersDetailsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbarDetails)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.toolbarDetails.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // Sample data
        binding.tvReminderTitle.text = "Pay Electricity Bill"
        binding.tvDueDateValue.text = "Tomorrow, 10:00 AM"

        binding.btnMarkDone.setOnClickListener {
            Toast.makeText(this, "Marked as Done", Toast.LENGTH_SHORT).show()
            finish()
        }

        binding.btnDelete.setOnClickListener {
            Toast.makeText(this, "Reminder Deleted", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
