package com.p2ptransfer.discovery

import com.p2ptransfer.core.ConnectionInfo
import com.p2ptransfer.core.Peer
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Platform-agnostic interface for P2P peer discovery and connection.
 *
 * Android: implemented via Wi-Fi Direct (WifiP2pManager)
 * iOS: implemented via Multipeer Connectivity Framework
 */
interface DiscoveryManager {

    /** Currently discovered peers. */
    val peers: StateFlow<List<Peer>>

    /** Connection state changes. */
    val connectionState: StateFlow<ConnectionState>

    /** Emits ConnectionInfo once a P2P link is established. */
    val connectionInfo: SharedFlow<ConnectionInfo>

    /** Start advertising this device so others can find it. */
    suspend fun startAdvertising(displayName: String)

    /** Stop advertising. */
    fun stopAdvertising()

    /** Begin scanning for nearby peers. */
    suspend fun startDiscovery()

    /** Stop scanning. */
    fun stopDiscovery()

    /** Request a connection to a specific peer. */
    suspend fun connectToPeer(peer: Peer): Result<ConnectionInfo>

    /** Disconnect from the current peer group. */
    fun disconnect()

    /** Release all resources. */
    fun release()
}

enum class ConnectionState {
    IDLE, DISCOVERING, ADVERTISING, CONNECTING, CONNECTED, DISCONNECTED, FAILED
}
