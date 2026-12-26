package com.tunivo.app.performance

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import com.tunivo.app.library.ArtworkManager

/** Releases RAM-only caches when Android signals memory pressure. */
class MemoryManager(private val artwork: ArtworkManager) : ComponentCallbacks2 {

    fun register(app: Application) = app.registerComponentCallbacks(this)

    override fun onTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE || level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ->
                artwork.trimMemory(aggressive = true)
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ->
                artwork.trimMemory(aggressive = false)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Replaced by onTrimMemory", ReplaceWith(""))
    override fun onLowMemory() = artwork.trimMemory(aggressive = true)
}
