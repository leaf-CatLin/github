package com.github.catlina

import android.app.Application
import com.github.catlina.di.AppContainer

/**
 * 应用入口：持有全局单例 [AppContainer]。
 *
 * 不引入 Hilt —— 依赖关系很浅，手工持有更直观、也便于测试时替换。
 */
class GitHubApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
