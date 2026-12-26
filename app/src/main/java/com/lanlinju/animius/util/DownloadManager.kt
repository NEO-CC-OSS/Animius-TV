package com.lanlinju.animius.util

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.BrowserUserAgent
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.statement.bodyAsText

/**
 * Network util
 */
fun createHttpClient(
    clientConfig: HttpClientConfig<*>.() -> Unit = {},
) = HttpClient(OkHttp) {
    engine {
        // 源站 TLS 缺中间证书时补链（Mxdm/Nyafun 等），详见 TlsChainFix
        val (socketFactory, trustManager) = TlsChainFix.socketFactoryWithTrustManager()
        config {
            sslSocketFactory(socketFactory, trustManager)
        }
    }
    install(HttpCookies)
    install(HttpTimeout) {
        requestTimeoutMillis = 300_000
        connectTimeoutMillis = 30_000
        socketTimeoutMillis = 30_000
    }
    BrowserUserAgent()
    followRedirects = true
    install(HttpRedirect) {
        checkHttpMethod = false
        allowHttpsDowngrade = true
    }
    install(Logging) {
        logger = object : Logger {
            override fun log(message: String) {
                message.log("HttpClient")
            }
        }
        level = LogLevel.HEADERS
    }
    clientConfig()
}

object DownloadManager {
    private val httpClient = createHttpClient()

    /** HTTP 文本响应：状态码 + 正文。`getHtml` 不判状态（403 挑战页也会当正文返回） */
    data class HttpText(val status: Int, val body: String)

    /*private const val FAKE_BASE_URL = "http://www.example.com"

    private val client = OkHttpClient.Builder()
//        .addInterceptor(interceptor)
        .readTimeout(1L, TimeUnit.MINUTES)
        .build()

    private fun apiCreator(): Api {
        val retrofit = Retrofit.Builder()
            .baseUrl(FAKE_BASE_URL)
            .client(client)
            .build()
        return retrofit.create(Api::class.java)
    }

    private val api = apiCreator()

    suspend fun request(
        url: String,
        header: Map<String, String> = emptyMap()
    ): Response<ResponseBody> {
        return api.get(url, header)
    }*/

    /**
     * [connectTimeoutMs]/[requestTimeoutMs] 非空时以请求级超时覆盖全局值（install 级 30s/300s），
     * 供个别慢站点/故障节点快速失败用（如橘子 cloudplay 线路探测）；null 保持全局默认。
     */
    suspend fun getHtml(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Long? = null,
        requestTimeoutMs: Long? = null,
    ): String = getHtmlWithStatus(url, headers, connectTimeoutMs, requestTimeoutMs).body

    /**
     * 带 HTTP 状态码的 GET（源侧错误分类 S-3）：403/429 挑战页可以识别成「被限流/验证码」，
     * 不再被 `getHtml` 当成正常正文 → 解析 0 命中 → 误报「搜索无匹配」。
     */
    suspend fun getHtmlWithStatus(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Long? = null,
        requestTimeoutMs: Long? = null,
    ): HttpText {
        val response = httpClient.get(url) {
            headers {
                headers.forEach { (key, value) ->
                    append(key, value)
                }
            }
            if (connectTimeoutMs != null || requestTimeoutMs != null) {
                timeout {
                    connectTimeoutMs?.let { connectTimeoutMillis = it }
                    requestTimeoutMs?.let { requestTimeoutMillis = it }
                }
            }
        }
        return HttpText(response.status.value, response.bodyAsText())
    }

    /*
        suspend fun getHtml(url: String, headers: Map<String, String> = emptyMap()): String {
            return withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).headers(headers.toHeaders()).get().build()
                val response = client.newCall(request).execute()
                var html: String
                if (response.isSuccessful) {
                    response.body!!.let { body ->
                        html = body.charStream().readText()
                    }
                } else {
                    throw IOException(response.toString())
                }
                html
            }
        }

        private fun Map<String, String>.toHeaders(): Headers {
            val builder = Headers.Builder()
            if (isEmpty()) return builder.build()

            for ((name, value) in this) {
                builder.add(name, value)
            }
            return builder.build()
        }*/
}

/*
interface Api {

    @GET
    @Streaming
    suspend fun get(
        @Url url: String,
        @HeaderMap headers: Map<String, String>
    ): Response<ResponseBody>
}

val interceptor = Interceptor { chain: Interceptor.Chain ->
    var request = chain.request()

    if (request.url.toString().contains("silisili")) {
        request = request.newBuilder()
            .addHeader("Cookie", "silisili=on;path=/;max-age=86400")
            .build()
    }

    chain.proceed(request)
}*/


