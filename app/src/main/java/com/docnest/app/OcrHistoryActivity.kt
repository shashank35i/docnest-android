// OcrHistoryActivity.kt
package com.docnest.app

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.databinding.ActivityOcrHistoryBinding
import com.docnest.app.databinding.ItemOcrHistoryBinding

class OcrHistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOcrHistoryBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOcrHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }
        setupRecyclerView()
    }

    private fun setupRecyclerView() {
        val historyItems = listOf(
            HistoryItem("iPhone 15 Pro Max Bill", "Jan 15, 2024"),
            HistoryItem("MacBook Pro Warranty", "Jan 10, 2024"),
            HistoryItem("Samsung TV Receipt", "Jan 8, 2024"),
            HistoryItem("Washing Machine Bill", "Jan 5, 2024")
        )

        binding.rvHistory.apply {
            layoutManager = LinearLayoutManager(this@OcrHistoryActivity)
            adapter = HistoryAdapter(historyItems)
        }
    }

    data class HistoryItem(val name: String, val date: String)

    inner class HistoryAdapter(private val items: List<HistoryItem>) :
        RecyclerView.Adapter<HistoryAdapter.ViewHolder>() {

        inner class ViewHolder(val binding: ItemOcrHistoryBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemOcrHistoryBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.binding.tvDocName.text = item.name
            holder.binding.tvScanDate.text = "Scanned ${item.date}"
            holder.itemView.setOnClickListener {
                // navigation handled later
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
