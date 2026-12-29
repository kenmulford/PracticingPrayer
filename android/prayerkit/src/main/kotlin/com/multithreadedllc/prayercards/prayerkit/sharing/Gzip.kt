package com.multithreadedllc.prayercards.prayerkit.sharing

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

internal class GzipError : Exception("The compressed data is not valid")

internal object Gzip {
    private const val CHUNK_SIZE = 64 * 1024

    fun crc32(data: ByteArray): Long = CRC32().apply { update(data) }.value

    /**
     * Inflates raw DEFLATE in chunks and throws as soon as the output passes [maxOutputBytes], so a
     * hostile archive or link cannot grow memory past the cap. Truncated or corrupt input throws too.
     */
    fun rawInflate(data: ByteArray, maxOutputBytes: Int): ByteArray {
        val inflater = Inflater(true)
        try {
            // Without a zlib header, `Inflater` needs one dummy byte past the stream.
            inflater.setInput(data.copyOf(data.size + 1))
            val output = ByteArrayOutputStream()
            val chunk = ByteArray(CHUNK_SIZE)
            while (!inflater.finished()) {
                val produced = inflater.inflate(chunk)
                if (produced > maxOutputBytes - output.size()) throw GzipError()
                output.write(chunk, 0, produced)
                // Nothing more can come, so without this a stream that ends early loops for ever.
                if (produced == 0 && !inflater.finished() && (inflater.needsInput() || inflater.needsDictionary())) {
                    throw GzipError()
                }
            }
            return output.toByteArray()
        } catch (_: DataFormatException) {
            throw GzipError()
        } finally {
            inflater.end()
        }
    }
}
