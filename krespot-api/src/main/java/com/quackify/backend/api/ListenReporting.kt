/*
 *  _   __                          _
 * | | / /                         | |
 * | |/ / _ __ ___  ___ _ __   ___ | |_
 * |    \| '__| _ \/ __| '_ \ / _ \| __|
 * |\  \ | |  __/\__ \ |_) | (_) | |_
 * \_| \_/_|  \___||___/ .__/ \___/ \__|
 *                     | |
 *                     |_|
 *
 * Copyright (c) 2026 23fpsz (Quackify). All Rights Reserved.
 * Original repository: https://github.com/23fpsz/Quackify
 *
 * PROPRIETARY / SOURCE-AVAILABLE MODULE:
 * You may view and audit this source code for personal and educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.api

import android.content.Context
import com.quackify.backend.core.auth.EncoreAuth
import com.quackify.backend.core.log.Logs
import com.quackify.backend.core.net.Net
import org.json.JSONArray
import org.json.JSONObject

private val log = Logs.of(Logs.Module.MELODY)

/**
 * One queued report waiting for its turn on the wire. Reports are tiny and
 * order-free, so a failure costs nothing but a retry of a single line.
 */
internal data class PendingPlayReport(
    val eventName: String,
    val fields: Map<String, String>,
)

/**
 * Resolves the ingest host the same way the connect stack does: ask the
 * public apresolve endpoint for the spclient front door, then cache the
 * answer for a few hours.
 *
 * The listen pipeline used to post to a dedicated Google App Engine host,
 * but that name stopped resolving entirely (NXDOMAIN) when the ingestion
 * moved behind the same edge as every other client call. Falling back to
 * the resolved spclient host keeps reports flowing through the front door
 * that actually exists.
 */
internal object IngestHost {

    private const val APRESOLVE = "https://apresolve.spotify.com/?type=spclient"

    private const val FALLBACK_HOST = "spclient.wg.spotify.com"

    private const val TTL_MS = 6 * 60 * 60 * 1000L

    @Volatile
    private var cached: Pair<String, Long>? = null

    suspend fun resolve(): String {
        cached?.takeIf { System.currentTimeMillis() - it.second <= TTL_MS }?.let {
            return it.first
        }
        val host = Net.get(APRESOLVE, tag = "apresolve")?.json()
            ?.optJSONArray("spclient")
            ?.optString(0)
            ?.substringBefore(':')
            .orEmpty()
            .ifBlank { FALLBACK_HOST }
        cached = host to System.currentTimeMillis()
        return host
    }
}

/**
 * Posts reports as a batched event envelope to the event receiver behind
 * the resolved client edge, with the same credentials every other call
 * carries. The envelope mirrors what the web player sends: one object per
 * event carrying its name, a monotonically increasing sequence, and the
 * play fields, wrapped with a persist flag the receiver honours.
 */
internal object ListenReportTransport {

    private const val INGEST_PATH = "/gabo-receiver-service/v3/events"

    private val sequence = java.util.concurrent.atomic.AtomicLong(
        System.currentTimeMillis() % 100_000L
    )

    suspend fun deliver(context: Context, report: PendingPlayReport): Boolean {
        val token = EncoreAuth.token(context)
        if (token.isBlank()) {
            log.w("listen report dropped, no token")
            return false
        }
        val host = IngestHost.resolve()
        val headers = buildMap {
            put("Authorization", "Bearer $token")
            put("Content-Type", "application/json")
            EncoreAuth.clientToken(context).takeIf { it.isNotBlank() }?.let {
                put("client-token", it)
            }
            put("app-platform", "WebPlayer")
            put("Accept", "application/json")
            put("Origin", "https://open.spotify.com")
            put("Referer", "https://open.spotify.com/")
        }
        val payload = JSONObject()
            .put("suppress_persist", false)
            .put(
                "events",
                JSONArray().put(
                    JSONObject()
                        .put("event_name", report.eventName)
                        .put("sequence_id", "0")
                        .put("sequence_number", sequence.incrementAndGet())
                        .put(
                            "payload",
                            JSONObject(
                                report.fields.entries.associate { it.key to it.value },
                            ),
                        ),
                ),
            )
        val response = Net.postJson(
            "https://$host$INGEST_PATH",
            payload.toString(),
            headers,
            tag = "listen-report",
        )
        val ok = response?.ok == true
        if (!ok) {
            log.w("listen report '${report.eventName}' failed " +
                "${response?.code ?: "no response"} ${response?.body?.take(120).orEmpty()}")
        }
        return ok
    }
}
