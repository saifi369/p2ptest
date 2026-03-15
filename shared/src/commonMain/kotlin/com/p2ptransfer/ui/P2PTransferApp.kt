package com.p2ptransfer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.p2ptransfer.core.Peer
import com.p2ptransfer.core.TransferProgress
import com.p2ptransfer.core.TransferState
import com.p2ptransfer.discovery.ConnectionState

@Composable
fun P2PTransferApp(
    viewModel: P2PViewModel = remember { P2PViewModel() }
) {
    val peers by viewModel.peers.collectAsState()
    val connectionState by viewModel.connectionState.collectAsState()
    val transferProgress by viewModel.transferProgress.collectAsState()
    val isAdvertising by viewModel.isAdvertising.collectAsState()
    val isDiscovering by viewModel.isDiscovering.collectAsState()

    MaterialTheme(
        colorScheme = darkColorScheme()
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // ── Header ─────────────────────────────────────────
                Text(
                    text = "P2P Transfer",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(Modifier.height(4.dp))

                ConnectionStatusBadge(connectionState)

                Spacer(Modifier.height(16.dp))

                // ── Controls ───────────────────────────────────────
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.toggleAdvertising() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isAdvertising)
                                MaterialTheme.colorScheme.error
                            else
                                MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Text(if (isAdvertising) "Stop Hosting" else "Host (Receive)")
                    }

                    Button(
                        onClick = { viewModel.toggleDiscovery() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isDiscovering)
                                MaterialTheme.colorScheme.error
                            else
                                MaterialTheme.colorScheme.secondary
                        )
                    ) {
                        Text(if (isDiscovering) "Stop Scan" else "Scan (Send)")
                    }
                }

                Spacer(Modifier.height(16.dp))

                // ── Transfer Progress ──────────────────────────────
                transferProgress?.let { progress ->
                    TransferProgressCard(progress)
                    Spacer(Modifier.height(16.dp))
                }

                // ── Peer List ──────────────────────────────────────
                Text(
                    text = "Nearby Devices (${peers.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Spacer(Modifier.height(8.dp))

                if (peers.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isDiscovering) "Scanning for devices..."
                            else "Tap \"Scan\" to find nearby devices",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(peers, key = { it.id }) { peer ->
                            PeerCard(
                                peer = peer,
                                onClick = { viewModel.onPeerSelected(peer) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusBadge(state: ConnectionState) {
    val (label, color) = when (state) {
        ConnectionState.IDLE -> "Idle" to MaterialTheme.colorScheme.outline
        ConnectionState.DISCOVERING -> "Scanning" to MaterialTheme.colorScheme.tertiary
        ConnectionState.ADVERTISING -> "Hosting" to MaterialTheme.colorScheme.secondary
        ConnectionState.CONNECTING -> "Connecting..." to MaterialTheme.colorScheme.tertiary
        ConnectionState.CONNECTED -> "Connected" to MaterialTheme.colorScheme.primary
        ConnectionState.DISCONNECTED -> "Disconnected" to MaterialTheme.colorScheme.error
        ConnectionState.FAILED -> "Failed" to MaterialTheme.colorScheme.error
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = color
        )
    }
}

@Composable
private fun PeerCard(peer: Peer, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (peer.isConnected)
                MaterialTheme.colorScheme.primaryContainer
            else
                MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = peer.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "${peer.platform.name} • ${if (peer.isConnected) "Connected" else "Available"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (peer.isConnected) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

@Composable
private fun TransferProgressCard(progress: TransferProgress) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = progress.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = when (progress.state) {
                        TransferState.QUEUED -> "Queued"
                        TransferState.CONNECTING -> "Connecting"
                        TransferState.TRANSFERRING -> "${(progress.progressFraction * 100).toInt()}%"
                        TransferState.COMPLETED -> "Done"
                        TransferState.FAILED -> "Failed"
                        TransferState.CANCELLED -> "Cancelled"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when (progress.state) {
                        TransferState.COMPLETED -> MaterialTheme.colorScheme.primary
                        TransferState.FAILED -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Spacer(Modifier.height(8.dp))

            LinearProgressIndicator(
                progress = { progress.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = when (progress.state) {
                    TransferState.COMPLETED -> MaterialTheme.colorScheme.primary
                    TransferState.FAILED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.tertiary
                }
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = formatBytes(progress.bytesTransferred) + " / " + formatBytes(progress.totalBytes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatBytes(bytes: Long): String {
    val kb = 1024.0
    val mb = kb * 1024
    val gb = mb * 1024
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < mb -> "${(bytes / kb * 10).toLong() / 10.0} KB"
        bytes < gb -> "${(bytes / mb * 10).toLong() / 10.0} MB"
        else -> "${(bytes / gb * 100).toLong() / 100.0} GB"
    }
}
