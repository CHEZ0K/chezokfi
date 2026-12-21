package com.quackify.backend.api

import android.content.Context
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.net.ClientToken
import com.quackify.backend.core.net.Net
import org.json.JSONObject
import java.io.ByteArrayOutputStream

private val log = Logs.of(Logs.Module.PROFILE)

/**
 * Writes to the signed-in account's own profile: display name, profile
 * photo, and the three privacy switches that decide what the profile shows
 * to other people.
 *
 * Every write goes through the same services the web player uses when its
 * edit dialog saves. The two privacy services speak protobuf on the wire —
 * both directions — so the messages are packed and parsed by hand below:
 * each message is a handful of scalar fields, and hand-rolling them keeps
 * this module free of a schema dependency for the sake of six fields.
 *
 * The photo flow is two steps, and the first happens the moment a picture
 * is picked, not when Save is pressed: the bytes go up to the image
 * service, which answers with a token; committing that token is what
 * actually swaps the photo on the account.
 */
object ProfileEditing {

    private const val IMAGE_UPLOAD = "https://image-upload.spotify.com/v4/user-profile"
    private const val IDENTITY = "https://spclient.wg.spotify.com/identity/v3"
    private const val PRIVACY = "https://spclient.wg.spotify.com/profile-privacy/v2"

    /** The profile photo constraints the official editor enforces client-side. */
    const val MIN_IMAGE_DIMENSION = 300
    const val MAX_IMAGE_DIMENSION = 10_000
    const val MAX_IMAGE_BYTES = 10L * 1024 * 1024

    data class PrivacySettings(
        val allowFollows: Boolean = true,
        val showFollows: Boolean = true,
        val showPublishedPlaylists: Boolean = true,
    )

    /**
     * Uploads raw image bytes and returns the token that commits them to
     * the account. The upload does not change anything on its own: the
     * photo only moves over once [setProfileImage] posts the token.
     */
    suspend fun uploadProfileImage(
        context: Context,
        bytes: ByteArray,
        contentType: String,
    ): String? {
        val token = EncoreAuth.token(context)
        if (token.isBlank()) {
            log.w("image upload: no token")
            return null
        }
        val response = Net.postBytes(
            IMAGE_UPLOAD,
            bytes,
            contentType,
            headers = mapOf(
                "Authorization" to "Bearer $token",
                "app-platform" to "WebPlayer",
                "Accept" to "application/json",
            ),
            tag = "profile/image-upload",
        )
        if (response == null || !response.ok) {
            log.w("image upload http=${response?.code ?: -1}")
            return null
        }
        val uploadToken = response.json()?.optString("uploadToken")
            ?.takeIf { it.isNotBlank() }
        if (uploadToken == null) {
            log.w("image upload: no token in response")
            return null
        }
        log.i("image upload ok, token ${uploadToken.length}B")
        return uploadToken
    }

    /** Points the account's photo at an uploaded image token. */
    suspend fun setProfileImage(context: Context, uploadToken: String): Boolean {
        val username = username(context) ?: return false
        val response = Net.requestBytes(
            "POST",
            "$IDENTITY/profile-image/$username/$uploadToken",
            headers(context),
            tag = "profile/image-commit",
        )
        val ok = response?.ok == true
        if (!ok) log.w("image commit http=${response?.code ?: -1}")
        return ok
    }

    /** Removes the account's photo entirely. */
    suspend fun clearProfileImage(context: Context): Boolean {
        val username = username(context) ?: return false
        val response = Net.requestBytes(
            "DELETE",
            "$IDENTITY/profile-image/$username",
            headers(context),
            tag = "profile/image-clear",
        )
        val ok = response?.ok == true
        if (!ok) log.w("image clear http=${response?.code ?: -1}")
        return ok
    }

    /**
     * Renames the account. The request body is a protobuf message with a
     * field mask: `mask` names the one field being touched, `user_profile`
     * carries the new value. A blank name is refused locally — the server
     * rejects it, and clearer to say so before anything is sent.
     */
    suspend fun setDisplayName(context: Context, newName: String): Boolean {
        if (newName.isBlank()) {
            log.w("rename: blank name")
            return false
        }
        val username = username(context) ?: return false
        // UpdateUserRequest { mask: FieldMask["name"] user_profile { name: StringValue } }:
        // the mask names the field being touched (field 1, a FieldMask), the
        // nested message (field 2) wraps the new value in a StringValue.
        val profileMessage = protobufMessage(2, protobufField(1, newName))
        val body = ByteArrayOutputStream()
        body.writeAll(fieldMaskMessage(1, listOf("name")))
        body.writeAll(protobufMessage(2, profileMessage))
        val response = Net.requestBytes(
            "POST",
            "$IDENTITY/user/username/$username",
            headers(context) + mapOf(
                "Content-Type" to "application/x-protobuf",
                "Accept" to "application/x-protobuf",
            ),
            body.toByteArray(),
            tag = "profile/rename",
        )
        val ok = response?.ok == true
        if (!ok) log.w("rename http=${response?.code ?: -1}")
        return ok
    }

    /**
     * Reads the three privacy switches; null when the call fails or the
     * server answers nothing. The read rides the same request the settings
     * screen's own privacy section sends, and lands in the same cache, so
     * the profile sheet and the settings screen never disagree about the
     * account's switches.
     */
    suspend fun privacySettings(context: Context): PrivacySettings? {
        val username = username(context) ?: return null
        val read = Settings.privacy(context, username) ?: return null
        return PrivacySettings(
            allowFollows = read.allowFollows,
            showFollows = read.showFollows,
            showPublishedPlaylists = read.showPublishedPlaylists,
        )
    }

    /**
     * Writes whichever privacy switches are not null, in one call through
     * the settings screen's own store, so both surfaces stay on the same
     * wire and the same cache.
     */
    suspend fun setPrivacySettings(
        context: Context,
        allowFollows: Boolean? = null,
        showFollows: Boolean? = null,
        showPublishedPlaylists: Boolean? = null,
    ): Boolean {
        val username = username(context) ?: return false
        return Settings.setPrivacy(
            context,
            username,
            showFollows = showFollows,
            showPublishedPlaylists = showPublishedPlaylists,
            allowFollows = allowFollows,
        )
    }

    private suspend fun username(context: Context): String? {
        val id = EncoreAuth.userId(context)
        if (id.isBlank()) {
            log.w("no user id for a profile write")
            return null
        }
        return id
    }

    private suspend fun headers(context: Context): Map<String, String> = buildMap {
        put("Authorization", "Bearer ${EncoreAuth.token(context)}")
        put("app-platform", "WebPlayer")
        put("Accept", "application/json")
        ClientToken.get(context).takeIf { it.isNotBlank() }?.let { put("client-token", it) }
    }

    // ---- Hand-rolled protobuf -------------------------------------------
    // Only what the two privacy messages and the rename mask need: length-
    // delimited strings, nested messages, and varint bools. Wire format:
    // tag = field_number << 3 | wire_type; type 2 = length-delimited,
    // type 0 = varint.

    /**
     * ByteArrayOutputStream.writeBytes only exists from API 33, and a call
     * bound to it crashes with NoSuchMethodError on Android 12 and older;
     * the explicit three-argument write has been there since API 1.
     */
    private fun java.io.ByteArrayOutputStream.writeAll(bytes: ByteArray) {
        write(bytes, 0, bytes.size)
    }

    private fun tagOf(field: Int, wireType: Int): Int = (field shl 3) or wireType

    /** A length-delimited bytes/string field. */
    private fun protobufField(field: Int, value: String): ByteArray {
        val payload = value.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        out.writeAll(varintTag(tagOf(field, 2)))
        out.writeAll(varintLengthPrefix(payload.size))
        out.writeAll(payload)
        return out.toByteArray()
    }

    /** A length-delimited nested message: its tag, its length, then the payload. */
    private fun protobufMessage(field: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.writeAll(varintTag(tagOf(field, 2)))
        out.writeAll(varintLengthPrefix(payload.size))
        out.writeAll(payload)
        return out.toByteArray()
    }

    /** A FieldMask: a nested message whose only field is the repeated path list. */
    private fun fieldMaskMessage(field: Int, paths: List<String>): ByteArray {
        val inner = ByteArrayOutputStream()
        for (path in paths) inner.writeAll(protobufField(1, path))
        return protobufMessage(field, inner.toByteArray())
    }

    private fun varintTag(tag: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var t = tag.toLong()
        while (true) {
            val byte = (t and 0x7F).toInt()
            t = t ushr 7
            if (t == 0L) {
                out.write(byte)
                break
            }
            out.write(byte or 0x80)
        }
        return out.toByteArray()
    }

    /** A bare varint, as used to prefix a nested message's length. */
    private fun varintLengthPrefix(length: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var v = length.toLong()
        while (true) {
            val byte = (v and 0x7F).toInt()
            v = v ushr 7
            if (v == 0L) {
                out.write(byte)
                break
            }
            out.write(byte or 0x80)
        }
        return out.toByteArray()
    }
}
