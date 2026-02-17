package com.docnest.app

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.databinding.ItemReminderHistoryBinding

class ReminderHistoryAdapter :
    ListAdapter<ReminderHistoryItem, ReminderHistoryAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemReminderHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    class VH(private val b: ItemReminderHistoryBinding) : RecyclerView.ViewHolder(b.root) {

        fun bind(item: ReminderHistoryItem) {
            b.tvTitle.text = item.title
            b.tvDate.text = item.dateText

            when (item.status) {
                ReminderStatus.COMPLETED -> {
                    b.tvStatus.text = "COMPLETED"
                    b.statusDot.setBackgroundResource(R.drawable.bg_status_dot_green)
                    b.tvStatus.setBackgroundResource(R.drawable.bg_status_pill_green)
                }
                ReminderStatus.DISMISSED -> {
                    b.tvStatus.text = "DISMISSED"
                    b.statusDot.setBackgroundResource(R.drawable.bg_status_dot_gray)
                    b.tvStatus.setBackgroundResource(R.drawable.bg_status_pill_gray)
                }
            }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ReminderHistoryItem>() {
            override fun areItemsTheSame(oldItem: ReminderHistoryItem, newItem: ReminderHistoryItem): Boolean {
                return oldItem.title == newItem.title && oldItem.dateText == newItem.dateText
            }

            override fun areContentsTheSame(oldItem: ReminderHistoryItem, newItem: ReminderHistoryItem): Boolean {
                return oldItem == newItem
            }
        }
    }
}
