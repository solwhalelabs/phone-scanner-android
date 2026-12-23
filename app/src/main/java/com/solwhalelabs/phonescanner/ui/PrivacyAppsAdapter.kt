package com.solwhalelabs.phonescanner.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.solwhalelabs.phonescanner.R
import com.solwhalelabs.phonescanner.databinding.ItemFlaggedAppBinding
import com.solwhalelabs.phonescanner.engine.InstalledAppInfo
import kotlinx.coroutines.CoroutineScope

class PrivacyAppsAdapter(
    private val scope: CoroutineScope,
    private val items: List<InstalledAppInfo>,
    private val onOpenAppSettings: (String) -> Unit
) : RecyclerView.Adapter<PrivacyAppsAdapter.VH>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemFlaggedAppBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VH(binding, scope, onOpenAppSettings)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    class VH(
        private val binding: ItemFlaggedAppBinding,
        private val scope: CoroutineScope,
        private val onOpenAppSettings: (String) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(app: InstalledAppInfo) {
            val ctx = binding.root.context
            binding.tvAppName.text = app.appName
            binding.tvPrimaryReason.text = app.packageName
            binding.viewRiskDot.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_neutral))
            AppIconLoader.load(ctx, scope, app.packageName, binding.ivAppIcon)
            binding.root.setOnClickListener {
                onOpenAppSettings(app.packageName)
            }
        }
    }
}
