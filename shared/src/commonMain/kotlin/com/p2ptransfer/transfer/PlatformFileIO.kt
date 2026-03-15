package com.p2ptransfer.transfer

/**
 * Platform abstraction for file I/O.
 * Android uses ContentResolver / File APIs.
 * iOS uses Foundation FileManager.
 */
interface PlatformFileIO {

    /** Create an output file in the platform's downloads/received folder. Returns the path. */
    fun createOutputFile(fileName: String): String

    /** Open a read stream from a platform URI (content:// on Android, file path on iOS). */
    fun openInputStream(uri: String): PlatformInputStream

    /** Open a write stream to a file path. */
    fun openOutputStream(path: String): PlatformOutputStream
}

/**
 * Minimal stream interfaces that map to java.io.InputStream / NSInputStream.
 */
interface PlatformInputStream : Closeable {
    fun read(buffer: ByteArray): Int
}

interface PlatformOutputStream : Closeable {
    fun write(buffer: ByteArray, offset: Int, length: Int)
    fun flush()
}

interface Closeable {
    fun close()
}

/** Extension to make `use` blocks work. */
inline fun <T : Closeable, R> T.use(block: (T) -> R): R {
    try {
        return block(this)
    } finally {
        close()
    }
}
