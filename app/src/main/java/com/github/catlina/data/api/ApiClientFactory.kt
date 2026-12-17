package com.github.catlina.data.api

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * [OkHttpClient] 工厂。
 *
 * 超时约定（任务规格）：连接超时 15s，读取超时 30s。写超时同样取 30s（当前层只发 GET，
 * 但为后续写接口预留一致行为）。
 *
 * [sharedClient] 是整个 App 共享的单例连接池；单元测试可自行注入指向 MockWebServer 的 client。
 */
object ApiClientFactory {

    /** GitHub REST API 的默认根地址。 */
    const val DEFAULT_BASE_URL: String = "https://api.github.com"

    const val CONNECT_TIMEOUT_SECONDS: Long = 15L
    const val READ_TIMEOUT_SECONDS: Long = 30L
    const val WRITE_TIMEOUT_SECONDS: Long = 30L

    /** 进程内共享的单例 client（复用连接池 / 线程池）。 */
    val sharedClient: OkHttpClient by lazy { createClient() }

    fun createClient(
        connectTimeoutSeconds: Long = CONNECT_TIMEOUT_SECONDS,
        readTimeoutSeconds: Long = READ_TIMEOUT_SECONDS,
        writeTimeoutSeconds: Long = WRITE_TIMEOUT_SECONDS,
    ): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
        .writeTimeout(writeTimeoutSeconds, TimeUnit.SECONDS)
        .build()
}
