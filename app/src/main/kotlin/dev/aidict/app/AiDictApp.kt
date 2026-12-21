package dev.aidict.app

import android.app.Application
import android.content.ComponentCallbacks2
import dev.aidict.llama.LlamaEngine

class AiDictApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        LlamaEngine.libDir = applicationInfo.nativeLibraryDir
        container = AppContainer(this)
    }

    @Deprecated("Deprecated in Java")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // 后台且内存紧张时释放本地模型（几百 MB 到几 GB）
        @Suppress("DEPRECATION")
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) { container.ai.release(); container.voices.release() }
    }
}
