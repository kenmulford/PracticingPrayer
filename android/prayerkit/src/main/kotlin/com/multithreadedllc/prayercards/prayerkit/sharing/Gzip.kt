package com.multithreadedllc.prayercards.prayerkit.sharing

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater

internal class GzipError : Exception("The compressed data is not valid")

internal object Gzip {
    private const val CHUNK_SIZE = 64 * 1024

    /**
     * 1 MB. The 1.7.2 share path caps only the link length (`DeepLinkService.MaxUrlLength`, 1800),
     * so this bound is native-side.
     */
    const val maxShareBytes = 1_048_576

    fun crc32(data: ByteArray): Long = CRC32().apply { update(data) }.value

    fun compress(data: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { it.write(data) }
        return output.toByteArray()
    }

    /** Throws as soon as the output passes [maxOutputBytes], and for an input longer than that. */
    fun decompress(data: ByteArray, maxOutputBytes: Int = maxShareBytes): ByteArray {
        if (data.size > maxOutputBytes) throw GzipError()
        val output = ByteArrayOutputStream()
        try {
            GZIPInputStream(data.inputStream()).use { input ->
                val chunk = ByteArray(CHUNK_SIZE)
                while (true) {
                    val produced = input.read(chunk)
                    if (produced < 0) break
                    if (produced > maxOutputBytes - output.size()) throw GzipError()
                    output.write(chunk, 0, produced)
                }
            }
        } catch (_: IOException) {
            throw GzipError()
        } catch (_: StackOverflowError) {
            // `GZIPInputStream` calls itself for each empty member that follows another.
            throw GzipError()
        }
        val inflated = output.toByteArray()
        // `GZIPInputStream` ignores what follows a member, so the last eight bytes of the input must
        // be the trailer of this output.
        val trailer = ByteBuffer.wrap(data, data.size - 8, 8).order(ByteOrder.LITTLE_ENDIAN)
        if (trailer.int != crc32(inflated).toInt() || trailer.int != inflated.size) throw GzipError()
        return inflated
    }

    fun rawDeflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        try {
            deflater.setInput(data)
            deflater.finish()
            val output = ByteArrayOutputStream()
            val chunk = ByteArray(CHUNK_SIZE)
            while (!deflater.finished()) {
                output.write(chunk, 0, deflater.deflate(chunk))
            }
            return output.toByteArray()
        } finally {
            deflater.end()
        }
    }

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
            // The stream of a cut-off input can end inside the dummy byte, whose zero bits read as
            // the end of a block.
            if (inflater.remaining == 0) throw GzipError()
            return output.toByteArray()
        } catch (_: DataFormatException) {
            throw GzipError()
        } finally {
            inflater.end()
        }
    }
}
