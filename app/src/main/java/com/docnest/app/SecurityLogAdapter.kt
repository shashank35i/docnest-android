package com.docnest.app

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.databinding.ItemSecurityLogCardBinding

class SecurityLogAdapter(
    private val logs: List<SecurityLogModel>
) : RecyclerView.Adapter<SecurityLogAdapter.LogViewHolder>() {

    inner class LogViewHolder(val binding: ItemSecurityLogCardBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LogViewHolder {
        val binding = ItemSecurityLogCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return LogViewHolder(binding)
    }

    override fun onBindViewHolder(holder: LogViewHolder, position: Int) {
        val log = logs[position]
        val context = holder.binding.root.context

        holder.binding.tvTitle.text = log.title
        holder.binding.tvSubtitle.text = log.status
        holder.binding.tvTime.text = log.timestamp

        val tint = if (log.isSuccess)
            ContextCompat.getColor(context, R.color.color_success)
        else
            ContextCompat.getColor(context, R.color.color_error)

        val iconRes = if (log.isSuccess) R.drawable.ic_check_circle else R.drawable.ic_warning
        holder.binding.ivIcon.setImageResource(iconRes)
        holder.binding.ivIcon.setColorFilter(tint)

        if (!log.isSuccess) holder.binding.tvSubtitle.setTextColor(tint)
    }

    override fun getItemCount(): Int = logs.size
}
