package com.github.catlina.data.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 应用偏好设置（普通 SharedPreferences；只放非敏感 UI 偏好，Token 仍走加密存储）。
 *
 * 当前项：
 *  - [codeWrap]：代码查看是否自动换行，默认 false（不换行，超出屏幕左右滚动）。
 */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _codeWrap = MutableStateFlow(prefs.getBoolean(KEY_CODE_WRAP, false))
    val codeWrap: StateFlow<Boolean> = _codeWrap.asStateFlow()

    fun setCodeWrap(enabled: Boolean) {
        _codeWrap.value = enabled
        prefs.edit().putBoolean(KEY_CODE_WRAP, enabled).apply()
    }

    private companion object {
        const val PREFS_NAME = "settings"
        const val KEY_CODE_WRAP = "code_wrap"
    }
}
