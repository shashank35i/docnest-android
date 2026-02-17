package com.docnest.app.fragments

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.docnest.app.R

data class HomeDocRow(
    val docId: String,
    val title: String,
    val subtitle: String,
    val rightText: String
)

class HomeDocAdapter(
    private val onClick: (HomeDocRow) -> Unit
) : RecyclerView.Adapter<HomeDocAdapter.VH>() {

    private val items = ArrayList<HomeDocRow>()

    fun submit(list: List<HomeDocRow>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_home_doc_row, parent, false)
        return VH(v, onClick)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])
    override fun getItemCount(): Int = items.size

    class VH(itemView: View, private val onClick: (HomeDocRow) -> Unit) : RecyclerView.ViewHolder(itemView) {
        private val ivIcon: ImageView = itemView.findViewById(R.id.ivIcon)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvTitle)
        private val tvSub: TextView = itemView.findViewById(R.id.tvSub)
        private val tvRight: TextView = itemView.findViewById(R.id.tvRight)

        fun bind(row: HomeDocRow) {
            tvTitle.text = row.title
            tvSub.text = row.subtitle
            tvRight.text = row.rightText
            itemView.setOnClickListener { onClick(row) }
        }
    }
}
