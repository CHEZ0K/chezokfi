package com.quackify.backend.connect.presence

import org.json.JSONArray
import org.json.JSONObject

/**
 * Wire shapes of the gateway protocol, written with the platform's JSON the
 * same way the rest of this module talks to its sockets: the envelope carries
 * an opcode plus a raw JSON object, and each payload below knows how to turn
 * itself into that object. No behaviour lives here beyond serialisation, so
 * the socket layer stays the only place that knows how frames travel.
 */

/** Gateway opcodes the client sends or must understand. */
internal enum class GatewayOp(val code: Int) {
    DISPATCH(0),
    HEARTBEAT(1),
    IDENTIFY(2),
    PRESENCE_UPDATE(3),
    RESUME(6),
    RECONNECT(7),
    INVALID_SESSION(9),
    HELLO(10),
    HEARTBEAT_ACK(11);

    companion object {
        fun of(code: Int): GatewayOp? = entries.firstOrNull { it.code == code }
    }
}

/** A rich-presence activity: the card Discord draws on a profile. */
data class PresenceActivity(
    val name: String,
    val state: String? = null,
    val details: String? = null,
    val type: Int = TYPE_LISTENING,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val largeImage: String? = null,
    val largeText: String? = null,
    val smallImage: String? = null,
    val buttons: List<Pair<String, String>>? = null,
    val applicationId: String? = null,
    /** How the card leads: 0 the activity name, 1 the state line under
     *  the title. Stock clients always name one of these. */
    val displayType: Int = DISPLAY_STATE,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        state?.let { put("state", it) }
        details?.let { put("details", it) }
        put("type", type)
        put("status_display_type", displayType)
        if (startMs != null || endMs != null) {
            put("timestamps", JSONObject().apply {
                startMs?.let { put("start", it) }
                endMs?.let { put("end", it) }
            })
        }
        if (largeImage != null || largeText != null || smallImage != null) {
            put("assets", JSONObject().apply {
                largeImage?.let { put("large_image", it) }
                largeText?.let { put("large_text", it) }
                smallImage?.let { put("small_image", it) }
            })
        }
        buttons?.let { pairs ->
            put("buttons", JSONArray(pairs.map { it.first }))
            put("metadata", JSONObject().put("button_urls", JSONArray(pairs.map { it.second })))
        }
        applicationId?.let { put("application_id", it) }
    }

    companion object {
        const val TYPE_PLAYING = 0
        const val TYPE_LISTENING = 2
        const val TYPE_WATCHING = 3
        const val TYPE_COMPETING = 5

        /** The profile card leads with the state line under the title. */
        const val DISPLAY_NAME = 0
        const val DISPLAY_STATE = 1
        const val DISPLAY_DETAILS = 2
    }
}

/** A full presence update: zero activities clears the card. */
data class PresencePayload(
    val activities: List<PresenceActivity> = emptyList(),
    val status: String = "online",
    val sinceMs: Long? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("activities", JSONArray(activities.map { it.toJson() }))
        put("status", status)
        put("afk", true)
        put("since", sinceMs ?: 0L)
    }
}

/** The handshake that opens a session, dressed as a stock Android client. */
internal fun identifyPayload(
    token: String,
    device: String,
): JSONObject = JSONObject().apply {
    put("token", token)
    put("capabilities", 16381)
    put("compress", false)
    put("large_threshold", 100)
    put("properties", JSONObject()
        .put("os", "Android")
        .put("browser", "Discord Android")
        .put("device", device))
    // What a stock client tells the gateway about the state it opens from;
    // a bare token with none of it reads as a client the service does not
    // recognise and the session never comes up.
    put("client_state", JSONObject()
        .put("guild_versions", JSONObject())
        .put("highest_last_message_id", "0")
        .put("read_state_version", 0)
        .put("user_guild_settings_version", -1)
        .put("user_settings_version", -1)
        .put("private_channels_version", "0")
        .put("api_code_version", 0))
    put("presence", JSONObject()
        .put("status", "online")
        .put("since", 0)
        .put("activities", JSONArray())
        .put("afk", false))
    put("shard", JSONArray().put(0).put(1))
}

internal fun resumePayload(token: String, sessionId: String, seq: Int): JSONObject =
    JSONObject().apply {
        put("token", token)
        put("session_id", sessionId)
        put("seq", seq)
    }

internal fun envelope(op: GatewayOp, d: JSONObject? = null, seq: Int? = null): String =
    JSONObject().apply {
        put("op", op.code)
        d?.let { put("d", it) }
        seq?.let { put("s", it) }
    }.toString()

/** A heartbeat's d field is the bare sequence number, or null when none yet. */
internal fun heartbeatEnvelope(seq: Int): String =
    JSONObject().apply {
        put("op", GatewayOp.HEARTBEAT.code)
        put("d", if (seq == 0) JSONObject.NULL else seq)
    }.toString()
