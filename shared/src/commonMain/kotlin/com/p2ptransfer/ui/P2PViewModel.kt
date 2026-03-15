package com.p2ptransfer.ui

import com.p2ptransfer.core.ConnectionInfo
import com.p2ptransfer.core.Peer
import com.p2ptransfer.core.TransferProgress
import com.p2ptransfer.discovery.ConnectionState
import com.p2ptransfer.discovery.DiscoveryManager
import com.p2ptransfer.transfer.FileTransferEngine
import io.github.aakira.napier.Napier
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class P2PViewModel : KoinComponent {

    private val discoveryManager: DiscoveryManager by inject()
    private val transferEngine: FileTransferEngine by inject()
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    val peers: StateFlow<List<Peer>> = discoveryManager.peers
    val connectionState: StateFlow<ConnectionState> = discoveryManager.connectionState
    val transferProgress: StateFlow<TransferProgress?> = transferEngine.progress

    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private var lastConnectionInfo: ConnectionInfo? = null

    init {
        // Listen for connection info to know when we can start the file server
        scope.launch {
            discoveryManager.connectionInfo.collect { info ->
                lastConnectionInfo = info
                Napier.i("Connection established: $info")

                // If we're the group owner (advertiser/host), start the TCP server
                if (info.isGroupOwner) {
                    transferEngine.startServer(info.port)
                }
            }
        }
    }

    fun toggleAdvertising() {
        scope.launch {
            if (_isAdvertising.value) {
                discoveryManager.stopAdvertising()
                transferEngine.stop()
                _isAdvertising.value = false
            } else {
                discoveryManager.startAdvertising("P2P-Device")
                _isAdvertising.value = true
                _isDiscovering.value = false
            }
        }
    }

    fun toggleDiscovery() {
        scope.launch {
            if (_isDiscovering.value) {
                discoveryManager.stopDiscovery()
                _isDiscovering.value = false
            } else {
                discoveryManager.startDiscovery()
                _isDiscovering.value = true
                _isAdvertising.value = false
            }
        }
    }

    fun onPeerSelected(peer: Peer) {
        scope.launch {
            if (!peer.isConnected) {
                discoveryManager.connectToPeer(peer)
            }
            // File picker + send would be triggered here.
            // The actual file selection is platform-specific (Android ActivityResult / iOS PHPicker).
            // After selection, call: transferEngine.sendFiles(lastConnectionInfo!!, files)
        }
    }

    fun cleanup() {
        transferEngine.release()
        discoveryManager.release()
        scope.cancel()
    }
}
