/*
 *  _   __                          _   
 * | | / /                         | |  
 * | |/ / _ __ ___  ___ _ __   ___ | |_ 
 * |    \| '__/ _ \/ __| '_ \ / _ \| __|
 * | |\  \ | |  __/\__ \ |_) | (_) | |_ 
 * \_| \_/_|  \___||___/ .__/ \___/ \__|
 *                     | |              
 *                     |_|              
 *
 * Copyright (c) 2026 23fpsz (Quackify). All Rights Reserved.
 * Original repository: https://github.com/23fpsz/Quackify
 *
 * PROPRIETARY / SOURCE-AVAILABLE MODULE:
 * You may view and audit this source code for personal or educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.core.net

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response as RawResponse
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.NET)

private const val NETWORK_ATTEMPTS = 3
private const val NETWORK_BACKOFF_MS = 700L
object Net {

    @Volatile
    var enabled: Boolean = true

    @Volatile
    var onUnauthorized: (suspend (sentToken: String, reason: String) -> String?)? = null

    private val refreshGate = kotlinx.coroutines.sync.Mutex()

    private suspend fun refreshed(sent: String, reason: String): String? {
        val hook = onUnauthorized ?: return null
        return refreshGate.withLock {
            log.w("$reason 401, asking for a fresh access token")
            hook(sent, reason)
        }
    }

    private fun bearerOf(headers: Map<String, String>): String {
        val value = headers.entries
            .firstOrNull { it.key.equals("Authorization", ignoreCase = true) }
            ?.value.orEmpty()
        return value.removePrefix("Bearer ").trim()
    }

    private fun withBearer(headers: Map<String, String>, token: String): Map<String, String> {
        if (token.isBlank()) return headers
        val key = headers.keys.firstOrNull { it.equals("Authorization", ignoreCase = true) }
            ?: return headers
        return headers + (key to "Bearer $token")
    }

    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/150.0.0.0 Safari/537.36"

    data class Response(
        val code: Int,
        val body: String,
        val contentType: String,
        val millis: Long,
        val url: String,
    ) {
        val ok: Boolean get() = code in 200..299
        val bytes: Int get() = body.length
        fun json(): JSONObject? = runSuspendCatching { JSONObject(body) }.getOrNull()
        fun jsonArray(): JSONArray? = runSuspendCatching { JSONArray(body) }.getOrNull()
    }

    data class Blob(
        val code: Int,
        val bytes: ByteArray,
        val contentType: String,
        val millis: Long,
        val headers: Map<String, String> = emptyMap(),
    ) {
        val ok: Boolean get() = code in 200..299
        val size: Int get() = bytes.size
        fun header(name: String): String = headers[name.lowercase()].orEmpty()
        val retryAfterSeconds: Long? get() = header("retry-after").trim().toLongOrNull()
    }

    private val counter = AtomicInteger(0)

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            }
        )
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .build()

    private val longClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun contentTypeOf(headers: Map<String, String>): MediaType? =
        headers.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value?.toMediaTypeOrNull()

    private fun buildRequest(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
    ): Request {
        val builder = Request.Builder().url(url)
        if (body != null) {
            builder.method(method, body.toRequestBody(contentTypeOf(headers)))
        } else {
            builder.method(method, null)
        }
        headers.forEach { (k, v) ->
            if (body != null && k.equals("Content-Type", ignoreCase = true)) return@forEach
            builder.header(k, v)
        }
        return builder.build()
    }

    // Keep cancellation wired until the complete body has been consumed.
    private suspend fun <T> Call.awaitBody(consume: (RawResponse) -> T): T = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: RawResponse) {
                if (!continuation.isActive) { response.close(); return }
                try {
                    val result = response.use(consume)
                    continuation.resumeWith(Result.success(result))
                } catch (error: Exception) {
                    continuation.resumeWith(Result.failure(error))
                }
            }

            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWith(Result.failure(e))
            }
        })
    }

    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        tag: String = "",
    ): Response? = request("GET", url, headers, null, tag)

    suspend fun postJson(
        url: String,
        json: String,
        headers: Map<String, String> = emptyMap(),
        tag: String = "",
    ): Response? = request(
        "POST",
        url,
        if (headers.containsKey("Content-Type")) {
            headers
        } else {
            headers + mapOf("Content-Type" to "application/json")
        },
        json,
        tag,
    )

    suspend fun putJson(
        url: String,
        json: String,
        headers: Map<String, String> = emptyMap(),
        tag: String = "",
    ): Response? = request(
        "PUT",
        url,
        if (headers.containsKey("Content-Type")) {
            headers
        } else {
            headers + mapOf("Content-Type" to "application/json")
        },
        json,
        tag,
    )

    suspend fun postBytes(
        url: String,
        bytes: ByteArray,
        contentType: String,
        headers: Map<String, String> = emptyMap(),
        tag: String = "",
    ): Response? = requestBytes(
        "POST",
        url,
        headers + mapOf("Content-Type" to contentType),
        bytes,
        tag,
    )

    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        tag: String = "",
    ): Response? = requestBytes(method, url, headers, body?.toByteArray(), tag, body)

    /**
     * A one-shot request: unlike [request] it never swaps its Authorization
     * header for a refreshed token on a 401, because the caller's credentials
     * belong to an account that is not — or is about to stop being — the
     * active one, and a silent retry under the active session would act on
     * the wrong account.
     */
    suspend fun requestOnce(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        tag: String = "",
    ): Response? = attempt(method, url, headers, body?.toByteArray(), tag, body)

    suspend fun requestBytes(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        tag: String = "",
        bodyPreview: String? = null,
    ): Response? {
        val first = attempt(method, url, headers, body, tag, bodyPreview)
        // Only a request that actually carried a bearer may consult the
        // refresh hook: the hook itself mints tokens over cookie-only
        // endpoints, and a 401 from one of those re-entering the gate while
        // it is already held deadlocks every fetch in the app.
        val sentBearer = bearerOf(headers)
        if (first == null || first.code != 401 || sentBearer.isBlank()) return first
        val fresh = refreshed(sentBearer, "$method ${short(url)}") ?: return first
        log.w("${tag.ifBlank { method }} retrying with a token ${fresh.length}B long after a 401")
        return attempt(method, url, withBearer(headers, fresh), body, tag, bodyPreview)
    }

    /** Local refusal used while offline: nothing is dialed, nothing is retried. */
    private fun offlineRefusal(label: String, url: String): Response? {
        log.w("$label blocked: device is offline, not sending ${short(url)}")
        return null
    }

    private fun offlineBlobRefusal(label: String, url: String): Blob? {
        log.w("$label blocked: device is offline, not sending ${short(url)}")
        return null
    }

    private suspend fun attempt(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
        tag: String,
        bodyPreview: String?,
    ): Response? = withContext(Dispatchers.IO) {
        val id = counter.incrementAndGet()
        val label = if (tag.isBlank()) "#$id" else "#$id/$tag"
        if (ConnectivityMonitor.isOffline()) {
            return@withContext offlineRefusal(label, url)
        }
        logRequest(label, method, url, headers, bodyPreview, if (bodyPreview == null) body?.size ?: 0 else 0)

        var attempt = 1
        while (true) {
            val started = System.currentTimeMillis()
            val outcome = runCatching {
                baseClient.newCall(buildRequest(method, url, headers, body)).awaitBody { raw ->
                    val text = raw.body.string()
                    val type = raw.header("Content-Type").orEmpty()
                    val millis = System.currentTimeMillis() - started
                    logResponse(label, raw.code, millis, text, type)
                    Response(code = raw.code, body = text, contentType = type, millis = millis, url = url)
                }
            }
            outcome.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            outcome.onFailure {
                val millis = System.currentTimeMillis() - started
                log.e("$label ✗ ${it.javaClass.simpleName}: ${it.message} after ${millis}ms ${short(url)}")
            }

            val failure = outcome.exceptionOrNull()
            val neverLeftTheDevice = failure is java.net.UnknownHostException ||
                failure is java.net.ConnectException
            if (failure == null || !neverLeftTheDevice || attempt >= NETWORK_ATTEMPTS) {
                return@withContext outcome.getOrNull()
            }
            // The network died under us: stop retrying while the watchdog says
            // there is nothing to talk to, the reconnect path will re-fire the
            // fetches that matter once traffic is possible again.
            if (ConnectivityMonitor.isOffline()) {
                return@withContext offlineRefusal(label, url)
            }
            val wait = attempt * NETWORK_BACKOFF_MS
            log.w("$label ${failure.javaClass.simpleName} on attempt $attempt/$NETWORK_ATTEMPTS, retrying in ${wait}ms"
            )
            delay(wait)
            attempt++
        }
        null
    }

    suspend fun blob(
        url: String,
        headers: Map<String, String> = emptyMap(),
        tag: String = "",
    ): Blob? = withContext(Dispatchers.IO) {
        val id = counter.incrementAndGet()
        val label = if (tag.isBlank()) "#$id" else "#$id/$tag"
        if (ConnectivityMonitor.isOffline()) {
            return@withContext offlineBlobRefusal(label, url)
        }
        log.i("$label → GET ${short(url)} ${headers.size} headers")
        val started = System.currentTimeMillis()
        val outcome = runCatching {
            longClient.newCall(buildRequest("GET", url, headers, null)).awaitBody { raw ->
                val bytes = raw.body.bytes()
                val type = raw.header("Content-Type").orEmpty()
                val fromServer = received(raw.headers)
                val millis = System.currentTimeMillis() - started
                val mark = if (raw.code in 200..299) "←" else "✗"
                log.i("$label $mark ${raw.code} ${millis}ms ${bytes.size}B ${type.ifBlank { "?" }}")
                Blob(raw.code, bytes, type, millis, fromServer)
            }
        }
        outcome.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        outcome.onFailure {
            log.e("$label ✗ ${it.javaClass.simpleName}: ${it.message} ${short(url)}")
        }
        outcome.getOrNull()
    }

    /** Bounded, metadata-checked range read. Never truncate a response into a valid chunk. */
    suspend fun range(url: String, start: Long, end: Long, total: Long,
                      headers: Map<String, String> = emptyMap(), tag: String = "cdn"): ByteArray? =
        withContext(Dispatchers.IO) {
            require(start >= 0 && end >= start && end < total && end - start < 1024 * 1024)
            val callerContext = kotlinx.coroutines.currentCoroutineContext()
            try {
                val sent = headers + mapOf("Range" to "bytes=$start-$end", "Accept-Encoding" to "identity")
                longClient.newCall(buildRequest("GET", url, sent, null)).awaitBody { raw ->
                    when (raw.code) {
                        206 -> {
                            val match = Regex("bytes (\\d+)-(\\d+)/(\\d+)")
                                .matchEntire(raw.header("Content-Range").orEmpty()) ?: return@awaitBody null
                            val numbers = match.groupValues.drop(1).map { it.toLongOrNull() }
                            if (numbers != listOf(start, end, total)) return@awaitBody null
                        }
                        200 -> {
                            // A server ignoring Range starts its body at zero, not at 'start'.
                            if (raw.body.contentLength() != total) return@awaitBody null
                        }
                        else -> return@awaitBody null
                    }
                    raw.body.byteStream().use { input ->
                        if (raw.code == 200) {
                            var remaining = start
                            val discard = ByteArray(64 * 1024)
                            while (remaining > 0) {
                                callerContext.ensureActive()
                                val n = input.read(discard, 0, minOf(remaining, discard.size.toLong()).toInt())
                                if (n <= 0) return@awaitBody null
                                remaining -= n
                            }
                        }
                        val bytes = ByteArray((end - start + 1).toInt())
                        var at = 0
                        while (at < bytes.size) {
                            callerContext.ensureActive()
                            val n = input.read(bytes, at, bytes.size - at)
                            if (n <= 0) return@awaitBody null
                            at += n
                        }
                        if (raw.code == 206 && input.read() != -1) return@awaitBody null
                        bytes
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: java.io.IOException) {
                log.w("$tag range failed: ${failure.javaClass.simpleName}")
                null
            }
        }

    suspend fun fetch(
        url: String,
        start: Int,
        end: Int,
        headers: Map<String, String> = emptyMap(),
        tag: String = "cdn",
    ): ByteArray? = blob(url, headers + mapOf("Range" to "bytes=$start-$end"), tag)
        ?.takeIf { it.ok }
        ?.bytes

    suspend fun postBlob(
        url: String,
        body: ByteArray,
        contentType: String?,
        headers: Map<String, String> = emptyMap(),
        tag: String = "",
    ): Blob? {
        val first = attemptPostBlob(url, body, contentType, headers, tag)
        val sentBearer = bearerOf(headers)
        if (first == null || first.code != 401 || sentBearer.isBlank()) return first
        val fresh = refreshed(sentBearer, "POST ${short(url)}") ?: return first
        log.w("${tag.ifBlank { "postBlob" }} retrying with a fresh token after a 401")
        return attemptPostBlob(url, body, contentType, withBearer(headers, fresh), tag)
    }

    private suspend fun attemptPostBlob(
        url: String,
        body: ByteArray,
        contentType: String?,
        headers: Map<String, String>,
        tag: String,
    ): Blob? = withContext(Dispatchers.IO) {
        val id = counter.incrementAndGet()
        val label = if (tag.isBlank()) "#$id" else "#$id/$tag"
        if (ConnectivityMonitor.isOffline()) {
            return@withContext offlineBlobRefusal(label, url)
        }
        log.i("$label → POST ${short(url)} body(${body.size}B binary)")
        if (enabled) headers.forEach { (k, v) -> log.i("$label   $k: ${redact(k, v)}") }
        val started = System.currentTimeMillis()
        val sent = if (contentType != null) {
            headers + mapOf("Content-Type" to contentType)
        } else {
            headers
        }
        val outcome = runCatching {
            longClient.newCall(
                buildRequest("POST", url, sent, body)
            ).awaitBody { raw ->
                val bytes = raw.body.bytes()
                val type = raw.header("Content-Type").orEmpty()
                val fromServer = received(raw.headers)
                val millis = System.currentTimeMillis() - started
                val mark = if (raw.code in 200..299) "←" else "✗"
                log.i("$label $mark ${raw.code} ${millis}ms ${bytes.size}B ${type.ifBlank { "?" }}")
                Blob(raw.code, bytes, type, millis, fromServer)
            }
        }
        outcome.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        outcome.onFailure {
            log.e("$label ✗ ${it.javaClass.simpleName}: ${it.message} ${short(url)}")
        }
        outcome.getOrNull()
    }

    private fun received(headers: okhttp3.Headers): Map<String, String> {
        val out = LinkedHashMap<String, String>(headers.size)
        for (i in 0 until headers.size) {
            out[headers.name(i).lowercase()] = headers.value(i)
        }
        return out
    }

    private fun logRequest(
        label: String,
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        binaryBytes: Int = 0,
    ) {
        if (!enabled) return
        log.i("$label → $method ${short(url)}")
        headers.forEach { (k, v) -> log.i("$label   $k: ${redact(k, v)}") }
        if (binaryBytes > 0) {
            log.i("$label   body($binaryBytes B binary)")
        } else if (!body.isNullOrEmpty()) {
            log.i("$label   body(${body.length}B) ${preview(body)}")
        }
    }

    private fun logResponse(label: String, code: Int, millis: Long, body: String, type: String) {
        if (!enabled) return
        val mark = if (code in 200..299) "←" else "✗"
        log.i("$label $mark $code ${millis}ms ${body.length}B ${type.ifBlank { "?" }}")
        if (body.isNotBlank()) log.i("$label   ${preview(body)}")
    }

    private fun short(url: String): String =
        if (url.length <= 180) url else url.take(180) + "…(${url.length})"

    private val whitespace = Regex("\\s+")

    private fun preview(body: String): String {
        val flat = whitespace.replace(body, " ").trim()
        val safe = tokenValue.replace(flat) { match ->
            "\"${match.groupValues[1]}\":\"…${match.groupValues[2].length}B\""
        }
        return if (safe.length <= 700) safe else safe.take(700) + "…+${safe.length - 700}"
    }

    private val tokenValue = Regex(
        "\"(accessToken|access_token|refreshToken|refresh_token|clientToken|client_token|id_token|token)\"\\s*:\\s*\"([^\"]*)\""
    )

    private fun redact(name: String, value: String): String {
        val lower = name.lowercase()
        val sensitive = lower == "authorization" ||
            lower == "cookie" ||
            lower == "client-token" ||
            lower == "set-cookie"
        if (!sensitive) return value
        val scheme = value.substringBefore(' ', "")
        val head = if (scheme == "Bearer" || scheme == "Basic") "$scheme " else ""
        return "$head${value.takeLast(6)} (${value.length}B)"
    }
}
