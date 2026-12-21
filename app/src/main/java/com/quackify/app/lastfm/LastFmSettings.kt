package com.quackify.app.lastfm

import android.content.Context
import com.quackify.backend.core.store.PrefCrypto

data class LastFmSettings(
    val scrobblingEnabled: Boolean = false,
    val nowPlayingEnabled: Boolean = true,
    val syncLikesEnabled: Boolean = false,
    val thresholdPercent: Int = 50,
    val minimumTrackDurationMs: Long = 30_000L,
    val maximumScrobbleTimeMs: Long = 240_000L,
    val apiKey: String = "",
    val sharedSecret: String = ""
) {
    companion object {
        private const val PREFS = "lastfm_settings"

        // The API credentials are the store's only secrets, so they ride
        // the Keystore-backed AES/GCM like the account sessions do; the
        // flags and thresholds around them stay plainly readable. open()
        // passes a plaintext row through untouched, so values saved before
        // the crypto keep reading until the next save seals them.
        private fun seal(value: String): String =
            value.trim().let { PrefCrypto.encrypt(it) ?: it }

        private fun open(value: String?): String =
            value?.let { PrefCrypto.decrypt(it) } ?: ""

        @Volatile private var cached: LastFmSettings? = null
        @Volatile private var cacheValid = false

        fun load(context: Context): LastFmSettings {
            if (cacheValid) return cached!!
            val p = context.applicationContext.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE
            )
            val storedApiKey = p.getString("api_key", "")
            val storedSharedSecret = p.getString("shared_secret", "")
            val settings = LastFmSettings(
                scrobblingEnabled = p.getBoolean("scrobbling_enabled", false),
                nowPlayingEnabled = p.getBoolean("now_playing_enabled", true),
                syncLikesEnabled = p.getBoolean("sync_likes_enabled", false),
                thresholdPercent = p.getInt("threshold_percent", 50)
                    .coerceIn(1, 100),
                minimumTrackDurationMs = p.getLong(
                    "minimum_track_duration_ms", 30_000L
                ).coerceAtLeast(0L),
                maximumScrobbleTimeMs = p.getLong(
                    "maximum_scrobble_time_ms", 240_000L
                ).coerceAtLeast(1L),
                apiKey = open(storedApiKey),
                sharedSecret = open(storedSharedSecret)
            )
            if (cacheable(storedApiKey, settings.apiKey) &&
                cacheable(storedSharedSecret, settings.sharedSecret)
            ) {
                cached = settings
                cacheValid = true
            }
            return settings
        }

        // A sealed value that decrypted empty is a Keystore refusal, not a
        // stored blank: leave the cache unset so the next tick retries.
        private fun cacheable(stored: String?, decrypted: String): Boolean =
            stored.isNullOrBlank() || decrypted.isNotEmpty()

        fun save(context: Context, settings: LastFmSettings) {
            context.applicationContext.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE
            ).edit()
                .putBoolean("scrobbling_enabled", settings.scrobblingEnabled)
                .putBoolean("now_playing_enabled", settings.nowPlayingEnabled)
                .putBoolean("sync_likes_enabled", settings.syncLikesEnabled)
                .putInt(
                    "threshold_percent",
                    settings.thresholdPercent.coerceIn(1, 100)
                )
                .putLong(
                    "minimum_track_duration_ms",
                    settings.minimumTrackDurationMs.coerceAtLeast(0L)
                )
                .putLong(
                    "maximum_scrobble_time_ms",
                    settings.maximumScrobbleTimeMs.coerceAtLeast(1L)
                )
                .putString("api_key", seal(settings.apiKey))
                .putString("shared_secret", seal(settings.sharedSecret))
                .apply()
            cached = settings
            cacheValid = true
        }
    }
}
