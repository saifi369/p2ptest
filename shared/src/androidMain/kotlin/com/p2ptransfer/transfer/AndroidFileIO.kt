package com.p2ptransfer.transfer

import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File

/**
 * Android implementation using ContentResolver for content:// URIs
 * and standard File I/O for file:// paths.
 */
class AndroidFileIO(private val context: Context) : PlatformFileIO {

    override fun createOutputFile(fileName: String): String {
        val downloadsDir = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS
        )
        val receivedDir = File(downloadsDir, "P2PTransfer")
        receivedDir.mkdirs()
        val outFile = File(receivedDir, fileName)
        // Handle name collision
        if (outFile.exists()) {
            val baseName = outFile.nameWithoutExtension
            val ext = outFile.extension
            var counter = 1
            var candidate: File
            do {
                candidate = File(receivedDir, "${baseName}_${counter}.$ext")
                counter++
            } while (candidate.exists())
            return candidate.absolutePath
        }
        return outFile.absolutePath
    }

    override fun openInputStream(uri: String): PlatformInputStream {
        // Support both content:// and file:// URIs
        val parsedUri = Uri.parse(uri)
        val stream = if (parsedUri.scheme == "content") {
            context.contentResolver.openInputStream(parsedUri)
                ?: throw IllegalArgumentException("Cannot open content URI: $uri")
        } else {
            File(uri).inputStream()
        }

        return object : PlatformInputStream {
            override fun read(buffer: ByteArray): Int = stream.read(buffer)
            override fun close() = stream.close()
        }
    }

    override fun openOutputStream(path: String): PlatformOutputStream {
        val stream = File(path).outputStream()
        return object : PlatformOutputStream {
            override fun write(buffer: ByteArray, offset: Int, length: Int) =
                stream.write(buffer, offset, length)

            override fun flush() = stream.flush()
            override fun close() = stream.close()
        }
    }
}
