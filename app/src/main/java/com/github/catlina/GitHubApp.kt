package com.github.catlina

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.decode.SvgDecoder
import com.github.catlina.di.AppContainer

/**
 * 应用入口：持有全局单例 [AppContainer]，并提供全局 Coil [ImageLoader]。
 *
 * 不引入 Hilt —— 依赖关系很浅，手工持有更直观、也便于测试时替换。
 */
class GitHubApp : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /**
     * 全局图片加载器（Coil）：
     * - **SVG 支持**：`coil-svg` 的 [SvgDecoder]，README 里的 `<img src="*.svg">`、徽章、
     *   贡献图等都能解码显示；
     * - **头像 / 图片缓存**：同一 URL 走内存缓存（最多 25% 可用内存）+ 磁盘缓存
     *   （`cacheDir/image_cache`，上限 100MB，跨进程重启保留），再次打开页面不再重复下载；
     * - 默认的 HTTP 缓存头（`Cache-Control` 等）仍然生效：GitHub 头像 URL 带长缓存头，
     *   命中磁盘缓存后不会重新请求。
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components { add(SvgDecoder.Factory()) }
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("image_cache"))
                .maxSizeBytes(100L * 1024 * 1024)
                .build()
        }
        .crossfade(true)
        .build()
}
