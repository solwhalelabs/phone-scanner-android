package com.solwhalelabs.phonescanner.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.solwhalelabs.phonescanner.R
import com.solwhalelabs.phonescanner.databinding.ItemFlaggedAppBinding
import com.solwhalelabs.phonescanner.engine.FlagCategory
import com.solwhalelabs.phonescanner.engine.ScannedAppResult
import kotlinx.coroutines.CoroutineScope

class FlaggedAppAdapter(
    private val scope: CoroutineScope,
    private val onItemClick: (ScannedAppResult) -> Unit
) : RecyclerView.Adapter<FlaggedAppAdapter.FlaggedAppViewHolder>() {

    private var items: List<ScannedAppResult> = emptyList()

    fun submitList(newItems: List<ScannedAppResult>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FlaggedAppViewHolder {
        val binding = ItemFlaggedAppBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return FlaggedAppViewHolder(binding, scope, onItemClick)
    }

    override fun onBindViewHolder(holder: FlaggedAppViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    class FlaggedAppViewHolder(
        private val binding: ItemFlaggedAppBinding,
        private val scope: CoroutineScope,
        private val onItemClick: (ScannedAppResult) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ScannedAppResult) {
            val ctx = binding.root.context
            binding.tvAppName.text = item.app.appName
            binding.tvPrimaryReason.text = item.primaryReason

            val dotColor = when (item.primaryCategory) {
                FlagCategory.THREAT -> R.color.status_threat
                FlagCategory.REVIEW -> R.color.status_review
                else -> R.color.status_neutral
            }
            binding.viewRiskDot.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, dotColor))

            AppIconLoader.load(ctx, scope, item.app.packageName, binding.ivAppIcon)

            binding.root.setOnClickListener {
                onItemClick(item)
            }
        }
    }
}
