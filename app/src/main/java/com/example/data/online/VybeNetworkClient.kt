package com.example.data.online

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class HttpResponsePayload(
    val code: Int,
    val body: String,
    val finalUrl: String,
    val contentType: String?,
    val durationMs: Long = 0L,
)

class HttpStatusException(
    val code: Int,
    val url: String,
    val bodySnippet: String = "",
) : IOException("HTTP $code for $url")

object VybeNetworkClient {

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    const val USER_AGENT = "VYBE-Music-Player/6.0.0 (Android)"
    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; RMX3760) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun isNetworkAvailable(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching true
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            val hasTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && hasTransport
        }.getOrElse { true }
    }

    suspend fun getString(url: String, extraHeaders: Map<String, String> = emptyMap()): String {
        return getDetailed(url, extraHeaders).body
    }

    suspend fun getDetailed(
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpResponsePayload = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .get()
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }

        executeCancellable(httpClient, builder.build()) { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code, url, rawBody.take(160))
            }
            HttpResponsePayload(
                code = response.code,
                body = rawBody,
                finalUrl = response.request.url.toString(),
                contentType = response.header("Content-Type"),
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
            )
        }
    }

    suspend fun postFormDetailed(
        url: String,
        formParams: Map<String, String>,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpResponsePayload = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val formBuilder = FormBody.Builder()
        formParams.forEach { (k, v) -> formBuilder.add(k, v) }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .post(formBuilder.build())
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }

        executeCancellable(httpClient, builder.build()) { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code, url, rawBody.take(160))
            }
            HttpResponsePayload(
                code = response.code,
                body = rawBody,
                finalUrl = response.request.url.toString(),
                contentType = response.header("Content-Type"),
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
            )
        }
    }

    suspend fun getHtml(url: String, referer: String? = null): String {
        return getHtmlDetailed(url, referer).body
    }

    suspend fun getHtmlDetailed(url: String, referer: String? = null): HttpResponsePayload =
        withContext(Dispatchers.IO) {
            val startMs = System.currentTimeMillis()
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
                .get()
            if (!referer.isNullOrBlank()) {
                builder.header("Referer", referer)
            }

            executeCancellable(httpClient, builder.build()) { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw HttpStatusException(response.code, url, rawBody.take(160))
                }
                HttpResponsePayload(
                    code = response.code,
                    body = rawBody,
                    finalUrl = response.request.url.toString(),
                    contentType = response.header("Content-Type"),
                    durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
                )
            }
        }

    suspend fun getBytes(url: String, referer: String? = null): ByteArray? = withContext(Dispatchers.IO) {
        val needsBrowserUa = url.contains("hitmos.fm", ignoreCase = true) ||
            url.contains("lmusic.kz", ignoreCase = true) ||
            url.contains("rs-cont.ru", ignoreCase = true)
        val effectiveReferer = referer ?: when {
            url.contains("lmusic.kz", ignoreCase = true) || url.contains("rs-cont.ru", ignoreCase = true) ->
                "https://lmusic.kz/"
            url.contains("hitmos.fm", ignoreCase = true) ->
                "https://hitmos.fm/"
            else -> null
        }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", if (needsBrowserUa) BROWSER_USER_AGENT else USER_AGENT)
            .get()
        if (!effectiveReferer.isNullOrBlank()) {
            builder.header("Referer", effectiveReferer)
        }

        runCatching {
            executeCancellable(httpClient, builder.build()) { response ->
                if (!response.isSuccessful) null else response.body?.bytes()
            }
        }.getOrNull()
    }

    private suspend fun <T> executeCancellable(
        client: OkHttpClient,
        request: Request,
        parser: (Response) -> T,
    ): T = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation {
            call.cancel()
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) {
                    continuation.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    try {
                        val result = parser(resp)
                        if (continuation.isActive) {
                            continuation.resume(result)
                        }
                    } catch (t: Throwable) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(t)
                        }
                    }
                }
            }
        })
    }
}
