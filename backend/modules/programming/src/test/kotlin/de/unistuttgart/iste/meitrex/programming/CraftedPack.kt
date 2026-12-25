package de.unistuttgart.iste.meitrex.programming

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** Writes packs that no git client would write. */
class CraftedPack(private val announced: Int? = null) {
    private val objects = ByteArrayOutputStream()
    private var count = 0

    /** Adds an object and returns its position. */
    fun add(type: Int, content: ByteArray, base: ByteArray = ByteArray(0)): Int {
        val position = 12 + objects.size()
        var rest = content.size shr 4
        var byte = (type shl 4) or (content.size and 15)
        while (rest > 0) {
            objects.write(byte or 128)
            byte = rest and 127
            rest = rest shr 7
        }
        objects.write(byte)
        objects.write(base)
        DeflaterOutputStream(objects, Deflater(Deflater.BEST_SPEED)).apply { write(content) }.finish()
        count++
        return position
    }

    /** Adds an object that repeats the content at [base], which has [size] bytes. */
    fun addCopy(base: Int, size: Int, number: Int, times: Int = 1): Int {
        var distance = 12 + objects.size() - base
        val bytes = ArrayDeque(listOf((distance and 127).toByte()))
        while (true) {
            distance = distance shr 7
            if (distance == 0) break
            distance--
            bytes.addFirst((distance and 127 or 128).toByte())
        }
        return add(6, copy(size, number, times), bytes.toByteArray())
    }

    fun copy(size: Int, number: Int, times: Int = 1): ByteArray = ByteArrayOutputStream().apply {
        for (length in listOf(size, 4 + times * (size - 4))) {
            var rest = length
            while (rest > 127) {
                write(rest and 127 or 128)
                rest = rest shr 7
            }
            write(rest)
        }
        write(byteArrayOf(4, *ByteBuffer.allocate(4).putInt(number).array())) // four new bytes, so that every object is another one
        repeat(times) {
            var left = size - 4
            while (left > 0) {
                val part = minOf(left, 0xffffff)
                write(byteArrayOf((0x80 or 0x70).toByte(), part.toByte(), (part shr 8).toByte(), (part shr 16).toByte()))
                left -= part
            }
        }
    }.toByteArray()

    fun bytes(): ByteArray {
        val pack = "PACK".toByteArray() + ByteBuffer.allocate(8).putInt(2).putInt(announced ?: count).array() + objects.toByteArray()
        return pack + MessageDigest.getInstance("SHA-1").digest(pack)
    }
}
