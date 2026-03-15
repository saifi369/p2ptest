package com.p2ptransfer.discovery

import com.p2ptransfer.core.ConnectionInfo
import com.p2ptransfer.core.DEFAULT_TRANSFER_PORT
import com.p2ptransfer.core.Peer
import com.p2ptransfer.core.Platform
import io.github.aakira.napier.Napier
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.*
import platform.MultipeerConnectivity.*
import platform.Foundation.NSData
import platform.darwin.NSObject

/**
 * iOS actual — uses Multipeer Connectivity Framework.
 *
 * Mapping to KMP models:
 *   MCPeerID              -> Peer.id (peerID.displayName used as both id and displayName)
 *   MCNearbyServiceAdvertiser -> startAdvertising()
 *   MCNearbyServiceBrowser    -> startDiscovery()
 *   MCSession                 -> the transport layer for handshake; after connection
 *                               we switch to raw TCP sockets via Ktor for file streaming.
 *
 * Architecture note:
 *   Multipeer Connectivity can stream data natively, but for cross-platform compatibility
 *   with Android Wi-Fi Direct, we use MC only for discovery & handshake, then establish
 *   a Ktor TCP socket for the actual file transfer. This ensures the same FileTransferEngine
 *   code works on both platforms.
 */
class IosDiscoveryManager : DiscoveryManager {

    companion object {
        private const val TAG = "IosDiscovery"
    }

    private val serviceType = "p2ptransfer" // Bonjour service type (max 15 chars, no underscores)

    private var localPeerID: MCPeerID? = null
    private var session: MCSession? = null
    private var advertiser: MCNearbyServiceAdvertiser? = null
    private var browser: MCNearbyServiceBrowser? = null

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    override val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

    private val _connectionState = MutableStateFlow(ConnectionState.IDLE)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _connectionInfo = MutableSharedFlow<ConnectionInfo>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val connectionInfo: SharedFlow<ConnectionInfo> = _connectionInfo.asSharedFlow()

    // Discovered MCPeerIDs keyed by displayName for connection lookup
    private val discoveredPeerIDs = mutableMapOf<String, MCPeerID>()

    // ── Session Delegate ───────────────────────────────────────────────

    private val sessionDelegate = object : NSObject(), MCSessionDelegateProtocol {

        @Suppress("UNUSED_PARAMETER")
        override fun session(session: MCSession, peer: MCPeerID, didChangeState: MCSessionState) {
            // Use .value to compare the ObjC enum as a Long
            val state = didChangeState.value
            if (state == 2L) { // MCSessionStateConnected
                Napier.i("Peer connected: ${peer.displayName}", tag = TAG)
                _connectionState.value = ConnectionState.CONNECTED

                _connectionInfo.tryEmit(
                    ConnectionInfo(
                        groupOwnerAddress = "127.0.0.1",
                        isGroupOwner = advertiser != null,
                        port = DEFAULT_TRANSFER_PORT
                    )
                )

                _peers.value = _peers.value.map {
                    if (it.id == peer.displayName) it.copy(isConnected = true) else it
                }
            } else if (state == 0L) { // MCSessionStateNotConnected
                Napier.i("Peer disconnected: ${peer.displayName}", tag = TAG)
                _connectionState.value = ConnectionState.DISCONNECTED
                _peers.value = _peers.value.map {
                    if (it.id == peer.displayName) it.copy(isConnected = false) else it
                }
            } else if (state == 1L) { // MCSessionStateConnecting
                _connectionState.value = ConnectionState.CONNECTING
            }
        }

        override fun session(session: MCSession, didReceiveData: NSData, fromPeer: MCPeerID) {
            // File transfer handled via Ktor TCP sockets, not MC data channel
        }

        override fun session(
            session: MCSession,
            didReceiveStream: platform.Foundation.NSInputStream,
            withName: String,
            fromPeer: MCPeerID
        ) {
            // Not used — we use Ktor TCP for streaming
        }

        override fun session(
            session: MCSession,
            didStartReceivingResourceWithName: String,
            fromPeer: MCPeerID,
            withProgress: platform.Foundation.NSProgress
        ) {}

        override fun session(
            session: MCSession,
            didFinishReceivingResourceWithName: String,
            fromPeer: MCPeerID,
            atURL: platform.Foundation.NSURL?,
            withError: platform.Foundation.NSError?
        ) {}
    }

    // ── Advertiser Delegate ────────────────────────────────────────────

    private val advertiserDelegate = object : NSObject(), MCNearbyServiceAdvertiserDelegateProtocol {
        override fun advertiser(
            advertiser: MCNearbyServiceAdvertiser,
            didReceiveInvitationFromPeer: MCPeerID,
            withContext: NSData?,
            invitationHandler: (Boolean, MCSession?) -> Unit
        ) {
            Napier.i("Invitation from: ${didReceiveInvitationFromPeer.displayName}", tag = TAG)
            // Auto-accept invitations
            invitationHandler(true, session)
        }

        override fun advertiser(
            advertiser: MCNearbyServiceAdvertiser,
            didNotStartAdvertisingPeer: platform.Foundation.NSError
        ) {
            Napier.e("Advertising failed: ${didNotStartAdvertisingPeer.localizedDescription}", tag = TAG)
            _connectionState.value = ConnectionState.FAILED
        }
    }

    // ── Browser Delegate ───────────────────────────────────────────────

    private val browserDelegate = object : NSObject(), MCNearbyServiceBrowserDelegateProtocol {
        override fun browser(
            browser: MCNearbyServiceBrowser,
            foundPeer: MCPeerID,
            withDiscoveryInfo: Map<Any?, *>?
        ) {
            Napier.i("Found peer: ${foundPeer.displayName}", tag = TAG)
            discoveredPeerIDs[foundPeer.displayName] = foundPeer
            val newPeer = Peer(
                id = foundPeer.displayName,
                displayName = foundPeer.displayName,
                platform = Platform.IOS
            )
            _peers.value = (_peers.value.filter { it.id != newPeer.id } + newPeer)
        }

        override fun browser(browser: MCNearbyServiceBrowser, lostPeer: MCPeerID) {
            Napier.i("Lost peer: ${lostPeer.displayName}", tag = TAG)
            discoveredPeerIDs.remove(lostPeer.displayName)
            _peers.value = _peers.value.filter { it.id != lostPeer.displayName }
        }

        override fun browser(
            browser: MCNearbyServiceBrowser,
            didNotStartBrowsingForPeers: platform.Foundation.NSError
        ) {
            Napier.e("Browsing failed: ${didNotStartBrowsingForPeers.localizedDescription}", tag = TAG)
            _connectionState.value = ConnectionState.FAILED
        }
    }

    // ── DiscoveryManager impl ──────────────────────────────────────────

    private fun ensureSession(displayName: String) {
        if (session == null) {
            localPeerID = MCPeerID(displayName = displayName)
            session = MCSession(
                peer = localPeerID!!,
                securityIdentity = null,
                encryptionPreference = 0 // MCEncryptionOptional
            )
            session?.delegate = sessionDelegate
        }
    }

    override suspend fun startAdvertising(displayName: String) {
        ensureSession(displayName)
        _connectionState.value = ConnectionState.ADVERTISING

        advertiser = MCNearbyServiceAdvertiser(
            peer = localPeerID!!,
            discoveryInfo = null,
            serviceType = serviceType
        )
        advertiser?.delegate = advertiserDelegate
        advertiser?.startAdvertisingPeer()
        Napier.i("Started advertising as: $displayName", tag = TAG)
    }

    override fun stopAdvertising() {
        advertiser?.stopAdvertisingPeer()
        advertiser = null
        _connectionState.value = ConnectionState.IDLE
    }

    override suspend fun startDiscovery() {
        ensureSession("Browser-${platform.Foundation.NSProcessInfo.processInfo.hostName}")
        _connectionState.value = ConnectionState.DISCOVERING

        browser = MCNearbyServiceBrowser(
            peer = localPeerID!!,
            serviceType = serviceType
        )
        browser?.delegate = browserDelegate
        browser?.startBrowsingForPeers()
        Napier.i("Started browsing for peers", tag = TAG)
    }

    override fun stopDiscovery() {
        browser?.stopBrowsingForPeers()
        browser = null
        _connectionState.value = ConnectionState.IDLE
    }

    override suspend fun connectToPeer(peer: Peer): Result<ConnectionInfo> {
        val mcPeerID = discoveredPeerIDs[peer.id]
            ?: return Result.failure(Exception("Peer not found: ${peer.id}"))

        _connectionState.value = ConnectionState.CONNECTING

        // Invite the peer to join our session
        browser?.invitePeer(mcPeerID, toSession = session!!, withContext = null, timeout = 30.0)

        // Connection result arrives via sessionDelegate → connectionInfo flow
        return Result.success(
            ConnectionInfo(
                groupOwnerAddress = "",
                isGroupOwner = false,
                port = DEFAULT_TRANSFER_PORT
            )
        )
    }

    override fun disconnect() {
        session?.disconnect()
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    override fun release() {
        stopAdvertising()
        stopDiscovery()
        disconnect()
        session = null
        localPeerID = null
        discoveredPeerIDs.clear()
    }
}
