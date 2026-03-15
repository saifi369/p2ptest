@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.p2ptransfer.transfer

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.*
import platform.posix.memcpy

/**
 * iOS implementation using Foundation's NSFileManager / NSFileHandle.
 */
class IosFileIO : PlatformFileIO {

    override fun createOutputFile(fileName: String): String {
        val fileManager = NSFileManager.defaultManager
        val documentsUrl = fileManager.URLsForDirectory(
            NSDocumentDirectory,
            inDomains = NSUserDomainMask
        ).first() as NSURL

        val receivedDir = documentsUrl.URLByAppendingPathComponent("P2PTransfer")!!
        fileManager.createDirectoryAtURL(
            receivedDir,
            withIntermediateDirectories = true,
            attributes = null,
            error = null
        )

        var outUrl = receivedDir.URLByAppendingPathComponent(fileName)!!
        if (fileManager.fileExistsAtPath(outUrl.path!!)) {
            val ext = (fileName as NSString).pathExtension
            val baseName = (fileName as NSString).stringByDeletingPathExtension
            var counter = 1
            do {
                val candidateName = "${baseName}_${counter}.$ext"
                outUrl = receivedDir.URLByAppendingPathComponent(candidateName)!!
                counter++
            } while (fileManager.fileExistsAtPath(outUrl.path!!))
        }

        fileManager.createFileAtPath(outUrl.path!!, contents = null, attributes = null)
        return outUrl.path!!
    }

    override fun openInputStream(uri: String): PlatformInputStream {
        val handle = NSFileHandle.fileHandleForReadingAtPath(uri)
            ?: throw IllegalArgumentException("Cannot open file for reading: $uri")

        return object : PlatformInputStream {
            override fun read(buffer: ByteArray): Int {
                val data = handle.readDataOfLength(buffer.size.toULong())
                if (data.length.toInt() == 0) return -1
                buffer.usePinned { pinned ->
                    memcpy(pinned.addressOf(0), data.bytes, data.length)
                }
                return data.length.toInt()
            }

            override fun close() {
                handle.closeFile()
            }
        }
    }

    override fun openOutputStream(path: String): PlatformOutputStream {
        val handle = NSFileHandle.fileHandleForWritingAtPath(path)
            ?: throw IllegalArgumentException("Cannot open file for writing: $path")

        return object : PlatformOutputStream {
            override fun write(buffer: ByteArray, offset: Int, length: Int) {
                buffer.usePinned { pinned ->
                    val data = NSData.create(
                        bytes = pinned.addressOf(offset),
                        length = length.toULong()
                    )
                    handle.writeData(data)
                }
            }

            override fun flush() {
                handle.synchronizeFile()
            }

            override fun close() {
                handle.closeFile()
            }
        }
    }
}
