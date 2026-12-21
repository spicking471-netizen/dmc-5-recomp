package com.osiris.emu

import android.app.Application
import android.content.ComponentCallbacks2
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.osiris.emu.i18n.Tr
import com.osiris.emu.library.Reports
import com.osiris.emu.ui.covers
import com.osiris.emu.ui.headers
import java.io.File

class OsirisApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Reports.install(this)
        Tr.init(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizePercent(0.15)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(File(cacheDir, "image_cache"))
                .maxSizeBytes(64L * 1024 * 1024)
                .build()
        }
        .respectCacheHeaders(false)
        .build()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            headers.evictAll()
            covers.evictAll()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        headers.evictAll()
        covers.evictAll()
    }

    companion object {
        @Volatile
        var instance: OsirisApplication? = null
            private set
    }
}
