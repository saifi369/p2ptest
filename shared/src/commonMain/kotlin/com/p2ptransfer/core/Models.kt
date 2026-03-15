package com.p2ptransfer.core

import kotlinx.coroutines.flow.StateFlow

/**
 * Represents a discovered peer device.
 */
data class Peer(
    val id: String,
    val displayName: String,
    val platform: Platform,
    val isConnected: Boolean = false
)

enum class Platform { ANDROID, IOS, UNKNOWN }

/**
 * Represents a file to be transferred.
 */
data class TransferFile(
    val name: String,
    val size: Long,
    val mimeType: String,
    val uri: String // Platform-specific URI
)

/**
 * Transfer progress state.
 */
data class TransferProgress(
    val fileId: String,
    val fileName: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val state: TransferState
) {
    val progressFraction: Float
        get() = if (totalBytes > 0) bytesTransferred.toFloat() / totalBytes else 0f
}

enum class TransferState {
    QUEUED, CONNECTING, TRANSFERRING, COMPLETED, FAILED, CANCELLED
}

/**
 * Connection info returned after a successful P2P handshake.
 */
data class ConnectionInfo(
    val groupOwnerAddress: String,
    val isGroupOwner: Boolean,
    val port: Int = DEFAULT_TRANSFER_PORT
)

const val DEFAULT_TRANSFER_PORT = 8988
const val SERVICE_TYPE = "_p2ptransfer._tcp"
