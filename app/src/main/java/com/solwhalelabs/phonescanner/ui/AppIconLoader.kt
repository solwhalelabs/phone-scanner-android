package com.solwhalelabs.phonescanner.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.widget.ImageView
import com.solwhalelabs.phonescanner.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object AppIconLoader {
    private val cache = LruCache<String, Drawable>(160)

    fun load(
        context: Context,
        scope: CoroutineScope,
        packageName: String,
        imageView: ImageView
    ) {
        imageView.tag = packageName
        val cached = cache.get(packageName)
        if (cached != null) {
            imageView.setImageDrawable(cached)
            return
        }

        imageView.setImageResource(R.drawable.ic_app_fallback)
        val appCtx = context.applicationContext
        scope.launch {
            val drawable = withContext(Dispatchers.IO) {
                try {
                    appCtx.packageManager.getApplicationIcon(packageName)
                } catch (_: Exception) {
                    null
                }
            }
            if (drawable != null) {
                cache.put(packageName, drawable)
                if (imageView.tag == packageName) {
                    imageView.setImageDrawable(drawable)
                }
            }
        }
    }
}
