package com.p2ptransfer.transfer

import com.p2ptransfer.core.ConnectionInfo
import com.p2ptransfer.core.DEFAULT_TRANSFER_PORT
import com.p2ptransfer.core.TransferFile
import com.p2ptransfer.core.TransferProgress
import com.p2ptransfer.core.TransferState
import io.github.aakira.napier.Napier
import io.ktor.network.selector.*
import io.ktor.network.sockets.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ktor raw-socket engine that handles file byte-streaming over a P2P link.
 *
 * Architecture:
 *   - The Wi-Fi Direct Group Owner (or iOS advertiser) runs a TCP server.
 *   - The client connects and streams files as:
 *       [8 bytes: filename length][filename UTF-8][8 bytes: file size][raw bytes]
 *   - Multiple files can be pipelined on the same connection.
 */
class FileTransferEngine(
    private val fileIO: PlatformFileIO,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
) {

    private val _progress = MutableStateFlow<TransferProgress?>(null)
    val progress: StateFlow<TransferProgress?> = _progress.asStateFlow()

    private val _receivedFiles = MutableStateFlow<List<String>>(emptyList())
    val receivedFiles: StateFlow<List<String>> = _receivedFiles.asStateFlow()

    private var serverJob: Job? = null
    private var clientJob: Job? = null

    companion object {
        private const val TAG = "FileTransferEngine"
        private const val BUFFER_SIZE = 64 * 1024 // 64 KB — good balance for Wi-Fi Direct throughput
    }

    // ── Server side (Group Owner) ──────────────────────────────────────

    fun startServer(port: Int = DEFAULT_TRANSFER_PORT) {
        serverJob?.cancel()
        serverJob = scope.launch {
            val selectorManager = SelectorManager(Dispatchers.Default)
            val serverSocket = aSocket(selectorManager).tcp().bind("0.0.0.0", port)
            Napier.i("Server listening on port $port", tag = TAG)

            try {
                while (isActive) {
                    val clientSocket = serverSocket.accept()
                    launch { handleIncomingClient(clientSocket) }
                }
            } finally {
                serverSocket.close()
                selectorManager.close()
                Napier.i("Server stopped", tag = TAG)
            }
        }
    }

    private suspend fun handleIncomingClient(socket: Socket) {
        val readChannel = socket.openReadChannel()
        try {
            while (!readChannel.isClosedForRead) {
                // Read filename length (8 bytes, big-endian Long)
                val nameLength = readChannel.readLong()
                if (nameLength <= 0 || nameLength > 1024) break

                // Read filename
                val nameBytes = ByteArray(nameLength.toInt())
                readChannel.readFully(nameBytes, 0, nameBytes.size)
                val fileName = nameBytes.decodeToString()

                // Read file size
                val fileSize = readChannel.readLong()
                Napier.i("Receiving: $fileName ($fileSize bytes)", tag = TAG)

                _progress.value = TransferProgress(
                    fileId = fileName,
                    fileName = fileName,
                    bytesTransferred = 0,
                    totalBytes = fileSize,
                    state = TransferState.TRANSFERRING
                )

                // Stream bytes to platform file I/O
                val outputPath = fileIO.createOutputFile(fileName)
                var bytesReceived = 0L
                val buffer = ByteArray(BUFFER_SIZE)

                fileIO.openOutputStream(outputPath).use { outputStream ->
                    while (bytesReceived < fileSize) {
                        val toRead = minOf(BUFFER_SIZE.toLong(), fileSize - bytesReceived).toInt()
                        readChannel.readFully(buffer, 0, toRead)
                        outputStream.write(buffer, 0, toRead)
                        bytesReceived += toRead

                        _progress.value = _progress.value?.copy(
                            bytesTransferred = bytesReceived,
                            state = TransferState.TRANSFERRING
                        )
                    }
                }

                _progress.value = _progress.value?.copy(
                    bytesTransferred = fileSize,
                    state = TransferState.COMPLETED
                )
                _receivedFiles.value = _receivedFiles.value + outputPath

                Napier.i("Received complete: $fileName → $outputPath", tag = TAG)
            }
        } catch (e: Exception) {
            Napier.e("Receive error", e, tag = TAG)
            _progress.value = _progress.value?.copy(state = TransferState.FAILED)
        } finally {
            socket.close()
        }
    }

    // ── Client side (Connector) ────────────────────────────────────────

    fun sendFiles(
        connectionInfo: ConnectionInfo,
        files: List<TransferFile>
    ) {
        clientJob?.cancel()
        clientJob = scope.launch {
            val selectorManager = SelectorManager(Dispatchers.Default)
            try {
                val socket = aSocket(selectorManager).tcp()
                    .connect(connectionInfo.groupOwnerAddress, connectionInfo.port)
                val writeChannel = socket.openWriteChannel(autoFlush = false)

                for (file in files) {
                    sendSingleFile(writeChannel, file)
                }

                writeChannel.flush()
                socket.close()
            } catch (e: Exception) {
                Napier.e("Send error", e, tag = TAG)
                _progress.value = _progress.value?.copy(state = TransferState.FAILED)
            } finally {
                selectorManager.close()
            }
        }
    }

    private suspend fun sendSingleFile(writeChannel: ByteWriteChannel, file: TransferFile) {
        val nameBytes = file.name.encodeToByteArray()

        // Write header
        writeChannel.writeLong(nameBytes.size.toLong())
        writeChannel.writeFully(nameBytes, 0, nameBytes.size)
        writeChannel.writeLong(file.size)
        writeChannel.flush()

        Napier.i("Sending: ${file.name} (${file.size} bytes)", tag = TAG)

        _progress.value = TransferProgress(
            fileId = file.name,
            fileName = file.name,
            bytesTransferred = 0,
            totalBytes = file.size,
            state = TransferState.TRANSFERRING
        )

        // Stream the file
        var bytesSent = 0L
        val buffer = ByteArray(BUFFER_SIZE)

        fileIO.openInputStream(file.uri).use { inputStream ->
            while (bytesSent < file.size) {
                val read = inputStream.read(buffer)
                if (read == -1) break
                writeChannel.writeFully(buffer, 0, read)
                bytesSent += read

                _progress.value = _progress.value?.copy(
                    bytesTransferred = bytesSent,
                    state = TransferState.TRANSFERRING
                )
            }
        }

        writeChannel.flush()

        _progress.value = _progress.value?.copy(
            bytesTransferred = file.size,
            state = TransferState.COMPLETED
        )

        Napier.i("Sent complete: ${file.name}", tag = TAG)
    }

    // ── Lifecycle ──────────────────────────────────────────────────────

    fun stop() {
        serverJob?.cancel()
        clientJob?.cancel()
        _progress.value = _progress.value?.copy(state = TransferState.CANCELLED)
    }

    fun release() {
        stop()
        scope.cancel()
    }
}
