package com.solwhalelabs.phonescanner.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.solwhalelabs.phonescanner.R
import com.solwhalelabs.phonescanner.databinding.ItemFlaggedAppBinding
import com.solwhalelabs.phonescanner.engine.FlagCategory
import com.solwhalelabs.phonescanner.engine.ScannedAppResult

class FlaggedAppAdapter(
    private val onOpenAppInfo: (String) -> Unit
) : RecyclerView.Adapter<FlaggedAppAdapter.FlaggedAppViewHolder>() {

    private val items = mutableListOf<ScannedAppResult>()

    fun submitList(newItems: List<ScannedAppResult>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FlaggedAppViewHolder {
        val binding = ItemFlaggedAppBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return FlaggedAppViewHolder(binding, onOpenAppInfo)
    }

    override fun onBindViewHolder(holder: FlaggedAppViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    class FlaggedAppViewHolder(
        private val binding: ItemFlaggedAppBinding,
        private val onOpenAppInfo: (String) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ScannedAppResult) {
            val ctx = binding.root.context
            binding.tvAppName.text = item.app.appName
            binding.tvPackageName.text = item.app.packageName
            binding.tvInstaller.text = ctx.getString(R.string.installer_label, item.installerLabel)

            val topCategory = item.flags.minByOrNull { it.category.priority }?.category
            when (topCategory) {
                FlagCategory.KNOWN_INDICATOR -> {
                    binding.tvSeverityBadge.text = ctx.getString(R.string.badge_indicator)
                    binding.tvSeverityBadge.setTextColor(ContextCompat.getColor(ctx, R.color.accent_red))
                    binding.tvSeverityBadge.setBackgroundResource(R.drawable.bg_badge_red)
                }
                FlagCategory.HIGH_RISK_COMBO -> {
                    binding.tvSeverityBadge.text = ctx.getString(R.string.badge_high_risk)
                    binding.tvSeverityBadge.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber))
                    binding.tvSeverityBadge.setBackgroundResource(R.drawable.bg_badge_amber)
                }
                else -> {
                    binding.tvSeverityBadge.text = ctx.getString(R.string.badge_sideloaded)
                    binding.tvSeverityBadge.setTextColor(ContextCompat.getColor(ctx, R.color.accent_blue))
                    binding.tvSeverityBadge.setBackgroundResource(R.drawable.bg_badge_blue)
                }
            }

            binding.tvReasons.text = item.flags.joinToString("\n") { flag ->
                "• ${flag.title}: ${flag.detail}"
            }

            binding.btnOpenAppInfo.setOnClickListener {
                onOpenAppInfo(item.app.packageName)
            }
        }
    }
}
