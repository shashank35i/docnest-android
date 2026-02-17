package com.docnest.app

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.recyclerview.widget.LinearLayoutManager
import com.docnest.app.databinding.ActivityRemindersHistoryBinding

class RemindersHistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemindersHistoryBinding
    private lateinit var adapter: ReminderHistoryAdapter

    private var fullList: List<ReminderHistoryItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRemindersHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupRecycler()
        loadDummyData()
    }

    private fun setupToolbar() {
        setSupportActionBar(binding.toolbarHistory)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbarHistory.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun setupRecycler() {
        adapter = ReminderHistoryAdapter()
        binding.rvHistoryList.layoutManager = LinearLayoutManager(this)
        binding.rvHistoryList.adapter = adapter
    }

    private fun loadDummyData() {
        fullList = listOf(
            ReminderHistoryItem("iPhone EMI Due", "Jan 5, 2026", ReminderStatus.COMPLETED),
            ReminderHistoryItem("Passport Expiry", "Jan 3, 2026", ReminderStatus.DISMISSED),
            ReminderHistoryItem("MacBook EMI Due", "Jan 1, 2026", ReminderStatus.COMPLETED),
            ReminderHistoryItem("Insurance Renewal", "Dec 28, 2025", ReminderStatus.COMPLETED),
            ReminderHistoryItem("TV Warranty Expiry", "Dec 25, 2025", ReminderStatus.DISMISSED)
        )
        adapter.submitList(fullList)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_history, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {

            R.id.action_filter -> {
                showFilterMenu()
                true
            }

            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun showFilterMenu() {
        val anchor = binding.toolbarHistory.findViewById<android.view.View>(R.id.action_filter)
            ?: binding.toolbarHistory

        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, "All")
        popup.menu.add(0, 2, 1, "Completed")
        popup.menu.add(0, 3, 2, "Dismissed")

        popup.setOnMenuItemClickListener { m ->
            when (m.itemId) {
                1 -> adapter.submitList(fullList)
                2 -> adapter.submitList(fullList.filter { it.status == ReminderStatus.COMPLETED })
                3 -> adapter.submitList(fullList.filter { it.status == ReminderStatus.DISMISSED })
            }
            true
        }
        popup.show()
    }
}
