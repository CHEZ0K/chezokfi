package com.quackify.backend.connect.presence

import android.os.SystemClock
import com.quackify.backend.core.log.Logs
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import com.quackify.backend.core.util.runSuspendCatching

private val log = Logs.of(Logs.Module.PRESENCE)

/**
 * One long-lived gateway session that publishes what the user is listening to.
 *
 * The whole life of the socket is a single reconnect loop: connect, pump
 * frames until the connection drops for any reason, wait out a backoff, go
 * round again. That shape matters because this socket mostly lives behind a
 * backgrounded app, where a sleeping radio, a wifi-to-cellular handover or the
 * server's own idle timeout will take it down repeatedly over a listening
 * session, and every one of those has to heal without the user noticing.
 *
 * Two cases the loop alone cannot cover:
 *
 *  - *Zombie sockets.* A TCP connection that died while the radio slept is
 *    not reported as closed; writes disappear into the void. [pumpHeartbeats]
 *    therefore insists on an ack for every heartbeat and tears the socket
 *    down when one is missed, or the app would publish into a dead socket
 *    until the process restarts.
 *
 *  - *A presence lost with its session.* The card only lives as long as the
 *    gateway session that set it, so a reconnect would leave the profile
 *    blank until the next track change. The last payload is replayed the
 *    moment a new session is ready.
 */
internal class GatewaySocket(
    private val token: String,
    private val device: String,
    private val onSession: (Boolean) -> Unit,
    private val onBlankSession: (() -> Unit)? = null,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(0, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** True between READY/RESUMED and the socket going down. */
    private val sessionUp = MutableStateFlow(false)

    @Volatile private var closed = false

    @Volatile private var lastPresence: PresencePayload? = null

    /** What this session has already been told, so a replay can skip it. */
    @Volatile private var delivered: PresencePayload? = null

    @Volatile private var sequence = 0
    @Volatile private var sessionId: String? = null
    @Volatile private var resumeUrl: String? = null

    @Volatile private var heartbeatInterval = 0L
    @Volatile private var awaitingAck = false
    @Volatile private var lastAckAt = 0L

    private var heartbeatJob: Job? = null
    private var loopJob: Job? = null

    /** Collapses the backoff when there is something worth saying right now. */
    private val hurry = Channel<Unit>(Channel.CONFLATED)

    /** Starts the reconnect loop if it is not already running. */
    fun start() {
        if (closed) return
        if (loopJob?.isActive == true) return
        loopJob = scope.launch { runLoop() }
    }

    /** Nudges the loop to skip its backoff and dial now. */
    fun nudge() {
        if (closed) return
        hurry.trySend(Unit)
    }

    /**
     * Drops the live socket wherever it stands and dials again at once.
     *
     * A manual cure for a session the loop thinks is healthy but is not: a
     * half-open TCP path the heartbeats have not caught yet, or a gateway
     * that stopped rendering the card. The reconnect keeps the resume
     * bookkeeping, so the card survives the hop, and replays it on the new
     * session rather than blanking until the next track change.
     */
    fun forceReconnect() {
        if (closed) return
        val dead = activeSocket
        activeSocket = null
        // cancel(), not close(): a graceful close waits for the server's
        // half of the handshake, which a half-open path never sends — the
        // wedged-session case this exists for. cancel() always fires
        // onFailure, so the loop always wakes and dials again.
        runSuspendCatching { dead?.cancel() }
        start()
        nudge()
    }

    private suspend fun runLoop() {
        var backoff = BACKOFF_FIRST_MS
        while (currentCoroutineContext().isActive && !closed) {
            val url = resumeUrl ?: GATEWAY
            var opened = false
            val ended = CompletableDeferred<Unit>()
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "en-US")
                    .header("Cache-Control", "no-cache")
                    .header("Pragma", "no-cache")
                    .build()
                log.i("dialing gateway $url")
                val inner = listener(ended)
                client.newWebSocket(request, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        opened = true
                        activeSocket = webSocket
                        inner.onOpen(webSocket, response)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        inner.onMessage(webSocket, text)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        inner.onFailure(webSocket, t, response)
                        ended.complete(Unit)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        inner.onClosed(webSocket, code, reason)
                        ended.complete(Unit)
                    }
                })
                backoff = BACKOFF_FIRST_MS
                ended.await()
            } catch (e: Exception) {
                if (!closed) log.w("gateway error ${e.message}")
            }
            sessionUp.value = false
            onSession(false)
            awaitingAck = false
            delivered = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            if (closed) break

            // An attempt that never opened says the resume URL is stale as
            // often as it says the network is down; a fresh identify is safer.
            if (!opened) {
                resumeUrl = null
                sessionId = null
                sequence = 0
            }

            withTimeoutOrNull(backoff) { hurry.receive() }
            backoff = (backoff * 2).coerceAtMost(BACKOFF_MAX_MS)
        }
    }

    private fun listener(ended: CompletableDeferred<Unit>) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            log.i("gateway open")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = runSuspendCatching { JSONObject(text) }.getOrNull() ?: return
            when (GatewayOp.of(frame.optInt("op", -1))) {
                GatewayOp.HELLO -> {
                    heartbeatInterval = frame.optJSONObject("d")
                        ?.optLong("heartbeat_interval", 0L) ?: 0L
                    log.i("hello: heartbeat_interval=${heartbeatInterval}ms")
                    if (sequence > 0 && !sessionId.isNullOrBlank()) {
                        log.i("resuming session=$sessionId seq=$sequence")
                        webSocket.send(envelope(GatewayOp.RESUME,
                            resumePayload(token, sessionId!!, sequence)))
                    } else {
                        log.i("identifying as Discord Android on '$device'")
                        webSocket.send(envelope(GatewayOp.IDENTIFY, identifyPayload(token, device)))
                    }
                    pumpHeartbeats(webSocket, heartbeatInterval)
                }
                GatewayOp.HEARTBEAT -> webSocket.send(heartbeatEnvelope(sequence))
                GatewayOp.HEARTBEAT_ACK -> {
                    awaitingAck = false
                    lastAckAt = SystemClock.elapsedRealtime()
                }
                GatewayOp.RECONNECT -> {
                    log.i("gateway asked for a reconnect")
                    // End the attempt before tearing the socket down: the loop
                    // cannot depend on the onFailure that cancel() merely induces.
                    ended.complete(Unit)
                    webSocket.cancel()
                }
                GatewayOp.INVALID_SESSION -> {
                    resumeUrl = null
                    sessionId = null
                    sequence = 0
                    scope.launch {
                        delay(150)
                        webSocket.send(envelope(GatewayOp.IDENTIFY, identifyPayload(token, device)))
                    }
                }
                GatewayOp.DISPATCH -> {
                    frame.optInt("s").takeIf { it > 0 }?.let { sequence = it }
                    when (frame.optString("t")) {
                        "READY" -> {
                            log.i("ready: session is up")
                            sessionId = frame.optJSONObject("d")?.optString("session_id")
                            resumeUrl = frame.optJSONObject("d")
                                ?.optString("resume_gateway_url")
                                ?.takeIf { it.isNotBlank() }
                                ?.let { "$it/?v=9&encoding=json" }
                            markReady()
                        }
                        "RESUMED" -> {
                            log.i("session resumed")
                            markReady()
                        }
                    }
                }
                else -> Unit
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            log.w("gateway failure ${t.message}")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            log.w("gateway closed: code=$code reason='$reason'")
        }
    }

    private fun markReady() {
        lastAckAt = SystemClock.elapsedRealtime()
        sessionUp.value = true
        onSession(true)
        val replay = lastPresence
        if (replay != null) {
            // Replay so a reconnect does not blank the card until the next track.
            scope.launch { runSuspendCatching { deliver(replay) } }
        } else {
            onBlankSession?.invoke()
        }
    }

    /**
     * Heartbeats, and the only thing that notices a socket which stopped
     * carrying traffic without closing. One unacknowledged beat means the
     * connection is gone whatever the socket claims; the only cure is a new
     * one, so this drops the socket and lets the loop dial again.
     */
    private fun pumpHeartbeats(socket: WebSocket, interval: Long) {
        heartbeatJob?.cancel()
        awaitingAck = false
        lastAckAt = SystemClock.elapsedRealtime()
        if (interval <= 0L) return
        heartbeatJob = scope.launch {
            while (isActive) {
                if (awaitingAck) {
                    log.w("heartbeat unacknowledged; dropping the socket")
                    socket.cancel()
                    return@launch
                }
                awaitingAck = true
                socket.send(heartbeatEnvelope(sequence))
                delay(interval)
            }
        }
    }

    /**
     * Publishes [payload], waiting briefly for a usable session if there is
     * not one yet. A push that gives up is not lost: it is the payload the
     * next session replays.
     */
    suspend fun publish(payload: PresencePayload) {
        lastPresence = payload
        if (closed) return
        start()
        nudge()
        val ready = withTimeoutOrNull(SESSION_WAIT_MS) { sessionUp.first { it } }
        if (ready == null) {
            log.w("no session after ${SESSION_WAIT_MS}ms; the payload will replay on connect")
            return
        }
        deliver(payload)
    }

    /**
     * Re-sends the last payload on the live session, dedupe aside: a manual
     * redial exists precisely because the session that "delivered" the card
     * may never have carried it.
     */
    suspend fun republishLast() {
        val payload = lastPresence ?: return
        if (closed) return
        start()
        nudge()
        val ready = withTimeoutOrNull(SESSION_WAIT_MS) { sessionUp.first { it } }
        if (ready == null) return
        delivered = null
        deliver(payload)
    }

    /**
     * Publishes an empty presence — the way a card is cleared — without ever
     * dialing for it: with the socket down there is nothing left to clear,
     * and the empty payload becomes what a reconnect replays.
     */
    suspend fun clear() {
        val empty = PresencePayload(activities = emptyList())
        lastPresence = empty
        if (closed || !sessionUp.value) return
        deliver(empty)
    }

    private val deliverLock = Mutex()

    private suspend fun deliver(payload: PresencePayload) {
        deliverLock.withLock {
            if (delivered == payload) {
                log.i("presence unchanged on this session; not resending")
                return // identical frame already sent this session
            }
            val body = payload.toJson()
            val sent = sendFrame(GatewayOp.PRESENCE_UPDATE, body)
            if (sent) {
                delivered = payload
                log.i("presence update sent: $body")
            } else {
                log.w("presence push failed: no live socket")
            }
        }
    }

    private fun sendFrame(op: GatewayOp, body: JSONObject): Boolean {
        val socket = activeSocket ?: return false
        return runSuspendCatching { socket.send(envelope(op, body)) }.getOrDefault(false)
    }

    @Volatile private var activeSocket: WebSocket? = null

    fun shutdown() {
        closed = true
        sessionUp.value = false
        lastPresence = null
        heartbeatJob?.cancel()
        loopJob?.cancel()
        activeSocket?.close(1000, "shutdown")
        activeSocket = null
        scope.cancel()
        runSuspendCatching { client.dispatcher.executorService.shutdown() }
    }

    companion object {
        private const val GATEWAY = "wss://gateway.discord.gg/?v=9&encoding=json"
        private const val USER_AGENT = "Discord-Android/314013;RNA"
        private const val BACKOFF_FIRST_MS = 1_000L
        private const val BACKOFF_MAX_MS = 60_000L
        private const val SESSION_WAIT_MS = 20_000L
    }
}
