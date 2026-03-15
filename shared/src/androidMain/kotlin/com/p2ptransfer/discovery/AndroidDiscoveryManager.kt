package com.p2ptransfer.discovery

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.*
import android.os.Build
import com.p2ptransfer.core.ConnectionInfo
import com.p2ptransfer.core.Peer
import com.p2ptransfer.core.Platform
import io.github.aakira.napier.Napier
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Android actual — uses Wi-Fi Direct (WifiP2pManager) for peer discovery & connection.
 *
 * Lifecycle:
 *   1. Register BroadcastReceiver for Wi-Fi P2P intents
 *   2. startAdvertising → createGroup (makes this device the Group Owner)
 *   3. startDiscovery → discoverPeers
 *   4. connectToPeer → WifiP2pConfig → connect
 *   5. On WIFI_P2P_CONNECTION_CHANGED_ACTION → requestConnectionInfo
 */
class AndroidDiscoveryManager(
    private val context: Context
) : DiscoveryManager {

    companion object {
        private const val TAG = "AndroidDiscovery"
    }

    private val wifiP2pManager: WifiP2pManager =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager
    private val channel: WifiP2pManager.Channel =
        wifiP2pManager.initialize(context, context.mainLooper, null)

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    override val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

    private val _connectionState = MutableStateFlow(ConnectionState.IDLE)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _connectionInfo = MutableSharedFlow<ConnectionInfo>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val connectionInfo: SharedFlow<ConnectionInfo> = _connectionInfo.asSharedFlow()

    private var receiver: BroadcastReceiver? = null

    // ── BroadcastReceiver ──────────────────────────────────────────────

    private fun registerReceiver() {
        if (receiver != null) return

        val intentFilter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }

        receiver = object : BroadcastReceiver() {
            @SuppressLint("MissingPermission")
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                        val state = intent.getIntExtra(
                            WifiP2pManager.EXTRA_WIFI_STATE,
                            WifiP2pManager.WIFI_P2P_STATE_DISABLED
                        )
                        if (state != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                            Napier.w("Wi-Fi P2P is not enabled", tag = TAG)
                            _connectionState.value = ConnectionState.FAILED
                        }
                    }

                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        wifiP2pManager.requestPeers(channel) { peerList ->
                            _peers.value = peerList.deviceList.map { device ->
                                Peer(
                                    id = device.deviceAddress,
                                    displayName = device.deviceName.ifBlank { device.deviceAddress },
                                    platform = Platform.ANDROID,
                                    isConnected = device.status == WifiP2pDevice.CONNECTED
                                )
                            }
                            Napier.d("Peers updated: ${_peers.value.size}", tag = TAG)
                        }
                    }

                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        wifiP2pManager.requestConnectionInfo(channel) { info ->
                            if (info?.groupFormed == true && info.groupOwnerAddress != null) {
                                val connInfo = ConnectionInfo(
                                    groupOwnerAddress = info.groupOwnerAddress!!.hostAddress ?: "",
                                    isGroupOwner = info.isGroupOwner
                                )
                                _connectionState.value = ConnectionState.CONNECTED
                                _connectionInfo.tryEmit(connInfo)
                                Napier.i(
                                    "Connected: GO=${info.isGroupOwner}, addr=${connInfo.groupOwnerAddress}",
                                    tag = TAG
                                )
                            } else {
                                _connectionState.value = ConnectionState.DISCONNECTED
                            }
                        }
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, intentFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, intentFilter)
        }
    }

    // ── DiscoveryManager impl ──────────────────────────────────────────

    @SuppressLint("MissingPermission")
    override suspend fun startAdvertising(displayName: String) {
        registerReceiver()
        _connectionState.value = ConnectionState.ADVERTISING
        // createGroup makes this device the Group Owner → acts as an "advertiser"
        wifiP2pManager.createGroup(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                Napier.i("Group created (advertising as GO)", tag = TAG)
            }

            override fun onFailure(reason: Int) {
                Napier.e("createGroup failed: reason=$reason", tag = TAG)
                _connectionState.value = ConnectionState.FAILED
            }
        })
    }

    override fun stopAdvertising() {
        wifiP2pManager.removeGroup(channel, null)
        _connectionState.value = ConnectionState.IDLE
    }

    @SuppressLint("MissingPermission")
    override suspend fun startDiscovery() {
        registerReceiver()
        _connectionState.value = ConnectionState.DISCOVERING
        wifiP2pManager.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                Napier.i("Peer discovery started", tag = TAG)
            }

            override fun onFailure(reason: Int) {
                Napier.e("discoverPeers failed: reason=$reason", tag = TAG)
                _connectionState.value = ConnectionState.FAILED
            }
        })
    }

    override fun stopDiscovery() {
        wifiP2pManager.stopPeerDiscovery(channel, null)
        _connectionState.value = ConnectionState.IDLE
    }

    @SuppressLint("MissingPermission")
    override suspend fun connectToPeer(peer: Peer): Result<ConnectionInfo> =
        suspendCancellableCoroutine { cont ->
            val config = WifiP2pConfig().apply {
                deviceAddress = peer.id
            }
            _connectionState.value = ConnectionState.CONNECTING
            wifiP2pManager.connect(channel, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    Napier.i("Connection initiated to ${peer.displayName}", tag = TAG)
                    // Actual connection info arrives via BroadcastReceiver →
                    // the caller should collect connectionInfo flow.
                    // We resolve with a placeholder; real info comes from the flow.
                    cont.resume(
                        Result.success(
                            ConnectionInfo(
                                groupOwnerAddress = "",
                                isGroupOwner = false
                            )
                        )
                    )
                }

                override fun onFailure(reason: Int) {
                    _connectionState.value = ConnectionState.FAILED
                    cont.resume(Result.failure(Exception("Wi-Fi Direct connect failed: $reason")))
                }
            })
        }

    override fun disconnect() {
        wifiP2pManager.removeGroup(channel, null)
        wifiP2pManager.cancelConnect(channel, null)
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    override fun release() {
        disconnect()
        receiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        receiver = null
    }
}
