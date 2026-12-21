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
 * You may view and audit this source code for personal or educational inspection.
 * Copying, modifying, distributing, or integrating this module (in whole or in part)
 * into any other software or project is strictly prohibited without prior written
 * permission from the author (23fpsz).
 */

package com.quackify.backend.connect.zeroconf

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.SystemClock
import com.quackify.backend.core.log.Logs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

private val log = Logs.of(Logs.Module.ZEROCONF)

/**
 * Finds the Spotify Connect devices of this network the way the official
 * clients do: a DNS-SD browse of `_spotify-connect._tcp`, then a getInfo
 * per box so every row it surfaces is a device that could actually be
 * played on — not a raw mDNS name.
 *
 * The browse runs while the device sheet is open; entries survive on a
 * lease so the rows do not blink, and a slow re-probe keeps them honest.
 */
object LanDiscovery {

    private const val SERVICE_TYPE = "_spotify-connect._tcp"

    /** How long a device that stopped answering stays listed. */
    private const val LEASE_MS = 60_000L

    /** How often every known device is re-probed while the browse runs. */
    private const val REPROBE_MS = 30_000L

    /** How long a resolve may stay silent before the queue moves on. */
    private const val RESOLVE_TIMEOUT_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _devices = MutableStateFlow<Map<String, LanDevice>>(emptyMap())

    /** The LAN devices that recently answered, keyed by their device id. */
    val devices: StateFlow<Map<String, LanDevice>> = _devices.asStateFlow()

    private val _scanning = MutableStateFlow(false)

    /** True while the mDNS browse runs. */
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private var nsd: NsdManager? = null

    private var browseJob: Job? = null

    /** The listener the running browse is registered under; the stop call needs it. */
    private var browseListener: NsdManager.DiscoveryListener? = null

    /** mDNS service name to device id, so a lost service can drop its row. */
    private val idsByName = ConcurrentHashMap<String, String>()

    /** Endpoints already probed or being probed, so one box is asked once. */
    private val probed = ConcurrentHashMap.newKeySet<String>()

    /** Services waiting for their turn in front of the one-at-a-time resolver. */
    private val queue = ConcurrentLinkedQueue<NsdServiceInfo>()

    @Volatile
    private var resolving = false

    /** Bumped by every resolve round, so a late watchdog lets the queue be. */
    @Volatile
    private var resolveGeneration = 0

    fun device(deviceId: String): LanDevice? = _devices.value[deviceId]

    /** Starts the mDNS browse; repeated calls while running do nothing. */
    fun start(context: Context) {
        if (browseJob?.isActive == true || browseListener != null) return
        val manager = nsd ?: run {
            (context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager)
                ?.also { nsd = it } ?: return
        }
        probed.clear()
        _scanning.value = true
        log.i("browsing for $SERVICE_TYPE on the local network")
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                log.w("browse failed to start, code $errorCode")
                _scanning.value = false
                browseListener = null
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                log.w("browse failed to stop, code $errorCode")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                queue.add(serviceInfo)
                pump()
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val id = idsByName.remove(serviceInfo.serviceName) ?: return
                log.i("'${serviceInfo.serviceName}' left the network, dropping its row")
                _devices.update { map -> map - id }
            }
        }
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (failure: Exception) {
            log.w("browse could not start: ${failure.javaClass.simpleName} ${failure.message}")
            _scanning.value = false
            return
        }
        browseListener = listener
        browseJob = scope.launch {
            while (true) {
                delay(REPROBE_MS)
                reprobe()
            }
        }
    }

    /** Stops the browse and leaves the rows on their lease to fade out. */
    fun stop() {
        _scanning.value = false
        browseJob?.cancel()
        browseJob = null
        val listener = browseListener ?: return
        browseListener = null
        val manager = nsd ?: return
        runCatching { manager.stopServiceDiscovery(listener) }
            .onFailure { log.w("browse stop failed: ${it.javaClass.simpleName} ${it.message}") }
        log.i("browse stopped")
    }

    /** One resolveService call may run at a time, so the queue feeds it. */
    private fun pump() {
        if (resolving) return
        val next = queue.poll() ?: return
        resolving = true
        val generation = ++resolveGeneration
        // NSD sometimes never answers a resolve at all; without a watchdog
        // one lost callback would jam the queue behind it forever.
        scope.launch {
            delay(RESOLVE_TIMEOUT_MS)
            if (resolveGeneration == generation && resolving) {
                log.w("resolve of '${next.serviceName}' never answered, moving on")
                resolving = false
                pump()
            }
        }
        val manager = nsd ?: run {
            resolving = false
            return
        }
        try {
            manager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    if (resolveGeneration != generation) return
                    resolveGeneration++
                    log.w("resolve of '${info.serviceName}' failed, code $errorCode")
                    done()
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    if (resolveGeneration != generation) return
                    resolveGeneration++
                    val host = info.host?.hostAddress.orEmpty()
                    val port = info.port
                    if (host.isBlank() || port <= 0) {
                        done()
                        return
                    }
                    scope.launch {
                        probe(info.serviceName, host, port, cPathOf(info))
                        done()
                    }
                }

                private fun done() {
                    resolving = false
                    pump()
                }
            })
        } catch (failure: Exception) {
            // The platform only allows one resolve at a time and throws when
            // a stale one is still around; the queue simply moves on.
            log.w("resolve of '${next.serviceName}' could not start: " +
                    "${failure.javaClass.simpleName} ${failure.message}")
            resolveGeneration++
            resolving = false
            pump()
        }
    }

    /** Asks one endpoint who it is and files the answer as a row. */
    private suspend fun probe(serviceName: String, host: String, port: Int, path: String) {
        val endpoint = "$host:$port"
        if (!probed.add(endpoint)) {
            log.v("probe of $endpoint already ran, skipping")
            return
        }
        val found = ZeroconfClient.getInfo(host, port, path) ?: run {
            log.i("'$serviceName' at $endpoint answered no getInfo")
            return
        }
        idsByName[serviceName] = found.deviceId
        _devices.update { map ->
            val next = map.toMutableMap()
            next[found.deviceId] = found
            next
        }
        log.i("'$serviceName' at $endpoint is '${found.name}' (${found.kind}) " +
                "id=${found.deviceId.take(12)} token=${found.tokenType.ifBlank { "default" }}"
        )
    }

    /** Re-reads every live row so leases and names stay true while browsing. */
    private suspend fun reprobe() {
        val now = SystemClock.elapsedRealtime()
        val live = _devices.value.values.filter { now - it.seenAtMs < LEASE_MS }
        if (live.isEmpty()) return
        log.v("reprobing ${live.size} lan devices")
        val fresh = LinkedHashMap<String, LanDevice>()
        live.forEach { device ->
            ZeroconfClient.getInfo(device)?.let { fresh[device.deviceId] = it }
        }
        if (fresh != _devices.value) _devices.value = fresh
    }

    private fun cPathOf(info: NsdServiceInfo): String {
        val raw = runCatching { info.attributes?.get("CPath") }.getOrNull()
        val path = raw?.toString(Charsets.UTF_8)?.trim().orEmpty()
        return path.ifBlank { "/" }
    }
}
