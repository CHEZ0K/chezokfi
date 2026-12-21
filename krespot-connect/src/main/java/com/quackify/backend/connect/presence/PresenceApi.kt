package com.quackify.backend.connect.presence

import com.quackify.backend.core.log.Logs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.PRESENCE)

/** What the linked account looks like, for the row in settings. */
data class LinkedAccount(
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
)

/**
 * The few REST calls the presence needs beside its socket. Kept apart from
 * [GatewaySocket] because they answer different questions: the socket carries
 * the live card, these say who is linked and turn image URLs into ones the
 * card is allowed to show.
 */
object PresenceApi {

    private const val API = "https://discord.com/api/v9"

    /** How many registered images stay mapped; each is tiny but the list is unbounded without it. */
    private const val ASSET_CACHE = 48

    /**
     * Registered handles by source url, so an image the service has already
     * seen resolves instantly on the next track change instead of paying the
     * round trip — and the endpoint is spared a re-register per push.
     */
    private val assetHandles = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean {
            return size > ASSET_CACHE
        }
    }

    /** The fingerprint of a stock Android client, base64 of its properties. */
    private val superProperties: String by lazy {
        val props = JSONObject()
            .put("os", "Android")
            .put("browser", "Discord Android")
            .put("device", android.os.Build.DEVICE)
            .put("system_locale", java.util.Locale.getDefault().toString())
            .put("client_version", "314.13 - Stable")
            .put("release_channel", "googleRelease")
            .put("device_vendor_id", java.util.UUID.randomUUID().toString())
            .put("client_uuid", java.util.UUID.randomUUID().toString())
            .put("client_launch_id", java.util.UUID.randomUUID().toString())
            .put("os_version", android.os.Build.VERSION.RELEASE)
            .put("os_sdk_version", android.os.Build.VERSION.SDK_INT.toString())
            .put("client_build_number", 314013)
            .put("client_event_source", JSONObject.NULL)
            .put("design_id", 0)
        android.util.Base64.encodeToString(
            props.toString().toByteArray(),
            android.util.Base64.NO_WRAP,
        )
    }

    private val userAgent = "Discord-Android/314013;RNA"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Whose token this is; null when the token is dead or the call fails. */
    suspend fun account(token: String): LinkedAccount? = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val request = Request.Builder()
                .url("$API/users/@me")
                .header("Authorization", token)
                .header("User-Agent", userAgent)
                .header("X-Super-Properties", superProperties)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    log.w("account lookup http ${response.code}")
                    return@runSuspendCatching null
                }
                val body = response.body?.string() ?: return@runSuspendCatching null
                val json = JSONObject(body)
                val id = json.optString("id").takeIf { it.isNotBlank() } ?: return@runSuspendCatching null
                val username = json.optString("username")
                val display = json.optString("global_name").takeIf { it.isNotBlank() } ?: username
                val avatar = json.optString("avatar")
                LinkedAccount(
                    userId = id,
                    username = username,
                    displayName = display,
                    avatarUrl = avatar.takeIf { it.isNotBlank() }
                        ?.let { "https://cdn.discordapp.com/avatars/$id/$it.png" },
                )
            }
        }.getOrNull()
    }

    /**
     * Registers [imageUrl] with the application so the card may show it. The
     * card only draws images the service has seen before; external URLs go
     * through this call and come back as a handle it accepts. A failure is
     * not fatal — the card simply falls back to whatever it can show without
     * the image.
     */
    suspend fun registerAsset(
        token: String,
        applicationId: String,
        imageUrl: String,
    ): String? = withContext(Dispatchers.IO) {
        synchronized(assetHandles) { assetHandles[imageUrl] }?.let { return@withContext it }
        val handle = runSuspendCatching {
            val body = """{"urls":["$imageUrl"]}"""
                .toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url("$API/applications/$applicationId/external-assets")
                .header("Authorization", token)
                .header("User-Agent", userAgent)
                .header("X-Super-Properties", superProperties)
                .post(body)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    log.w("asset registration http ${response.code}")
                    return@runSuspendCatching null
                }
                val text = response.body?.string() ?: return@runSuspendCatching null
                val array = org.json.JSONArray(text)
                if (array.length() == 0) return@runSuspendCatching null
                val path = array.optJSONObject(0)?.optString("external_asset_path")
                    ?.takeIf { it.isNotBlank() } ?: return@runSuspendCatching null
                "mp:$path"
            }
        }.getOrNull()
        if (handle != null) {
            synchronized(assetHandles) { assetHandles[imageUrl] = handle }
        }
        handle
    }
}
