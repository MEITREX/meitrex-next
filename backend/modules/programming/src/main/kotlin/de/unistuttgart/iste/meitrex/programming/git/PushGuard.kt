package de.unistuttgart.iste.meitrex.programming.git

import org.eclipse.jgit.lib.AnyObjectId
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectChecker
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.storage.pack.PackConfig
import org.eclipse.jgit.transport.ReceivePack
import org.eclipse.jgit.transport.ServiceMayNotContinueException
import org.eclipse.jgit.transport.UploadPack
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.zip.DataFormatException
import java.util.zip.Inflater

private const val MIB = 1024L * 1024
/** These protect the process from a pack that is made to break it. Honest pushes stay far below. What a push may need otherwise is in `ProgrammingProperties.Git`. */
private const val MAX_OBJECTS = 200_000L
private const val MAX_DIRECTORY = 2 * MIB
private const val MAX_UNPACKED = 2048 * MIB
private const val MEMORY_PER_OBJECT = 200L
private const val MAX_FETCH_REQUEST = 4 * MIB
private const val WAIT_SECONDS = 60L
private val PACK_MAGIC = "PACK".toByteArray(Charsets.US_ASCII)

/** Memory that all pushes together may use. An object that does not fit would end the process for everybody. */
private val sharedMemory = Semaphore((Runtime.getRuntime().maxMemory() / 4 / 1024).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), true)

/** What JGit needs in memory for one push. */
private class PushMemory(private val limit: Long) {
    private var bytes = 0L
    private var permits = 0

    fun take(more: Long) {
        bytes += more
        if (bytes > limit) throw IOException("The push is too large. Push fewer commits at a time, without large generated files.")
        val missing = (bytes / 1024).toInt() - permits
        if (missing <= 0) return
        if (!sharedMemory.tryAcquire(missing, WAIT_SECONDS, TimeUnit.SECONDS)) throw IOException("Too many large pushes are running. Try again in a minute.")
        permits += missing
    }

    fun release() = sharedMemory.release(permits)
}

/** JGit believes what a pack says about itself and keeps much of it in memory. This refuses such packs before that happens. */
class GuardedReceivePack(repository: Repository, memoryMb: Int) : ReceivePack(repository) {
    private val memory = PushMemory(memoryMb * MIB)

    init {
        // the nightly garbage collection does it with less memory
        repository.config.setBoolean("receive", null, "autogc", false)
        // refuses malformed objects and other spellings of ".git"
        isCheckReceivedObjects = true
        setObjectChecker(object : ObjectChecker() {
            override fun check(id: AnyObjectId?, objType: Int, raw: ByteArray) {
                // directories inside each other are in memory together when they are walked
                if (objType != Constants.OBJ_BLOB) memory.take(checkedDirectorySize(raw.size.toLong()))
                super.check(id, objType, raw)
            }
        }.setSafeForMacOS(true))
    }

    override fun receive(input: InputStream, output: OutputStream, messages: OutputStream?) =
        guarded { super.receive(PackGuard(input, memory), output, messages) }

    override fun receiveWithExceptionPropagation(input: InputStream, output: OutputStream, messages: OutputStream?) =
        guarded { super.receiveWithExceptionPropagation(PackGuard(input, memory), output, messages) }

    private fun guarded(receive: () -> Unit) = try {
        receive()
    } finally {
        memory.release()
    }
}

/** The list of commits that a client already has is kept in memory, so it gets a limit. */
class GuardedUploadPack(repository: Repository) : UploadPack(repository) {
    init {
        // files are sent as they are stored; the nightly garbage collection makes them small
        setPackConfig(PackConfig(repository).apply {
            isDeltaCompress = false
            threads = 1
        })
    }

    override fun uploadWithExceptionPropagation(input: InputStream, output: OutputStream, messages: OutputStream?) {
        var left = MAX_FETCH_REQUEST
        super.uploadWithExceptionPropagation(object : FilterInputStream(input) {
            override fun read(): Int = super.read().also { if (it >= 0) count(1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { count(it) }

            private fun count(read: Int) {
                left -= read.coerceAtLeast(0)
                if (left < 0) throw ServiceMayNotContinueException("The request is too large. Clone the repository again.")
            }
        }, output, messages)
    }
}

private fun checkedDirectorySize(size: Long): Long {
    if (size > MAX_DIRECTORY) throw IOException("A directory has too many files, or a commit message is too long.")
    return size
}

/**
 * Reads along while JGit reads a push: first the branches to change, then the pack. What has to be refused is refused
 * before JGit gets the bytes. A pack whose last bytes JGit has seen therefore keeps all limits.
 */
private class PackGuard(input: InputStream, private val memory: PushMemory) : FilterInputStream(input) {
    private var line = ByteArray(0)
    private var linePosition = 0
    private var pack: PackScan? = null

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (linePosition == line.size && pack == null) nextLine()
        if (linePosition < line.size) {
            val count = minOf(len, line.size - linePosition)
            line.copyInto(b, off, linePosition, linePosition + count)
            linePosition += count
            return count
        }
        val scan = pack ?: return -1
        return super.read(b, off, len).also { if (it > 0) scan.accept(b, off, it) }
    }

    override fun available() = 0
    override fun markSupported() = false
    override fun skip(n: Long): Long = readNBytes(minOf(n, 8192L).toInt()).size.toLong()

    /**
     * A push is pkt-lines (the commands, then optionally the push options), each flush packet `0000` ending a section,
     * and then the pack. The pack always begins with the literal magic `PACK`, which is never a valid pkt-line length
     * (`P` and `K` are not hexadecimal), so JGit's `PackParser` starts exactly there. Keying on the magic — not on the
     * first flush — means an extra section such as negotiated push options cannot push the pack past this guard.
     */
    private fun nextLine() {
        val header = `in`.readNBytes(4)
        if (header.size < 4) {
            line = header
            linePosition = 0
            return
        }
        if (header.contentEquals(PACK_MAGIC)) {
            pack = PackScan(memory).also { it.accept(header, 0, 4) }
            line = header
            linePosition = 0
            return
        }
        val length = String(header, Charsets.ISO_8859_1).toIntOrNull(16) ?: 0
        line = header + `in`.readNBytes((length - 4).coerceAtLeast(0))
        linePosition = 0
    }
}

/**
 * Follows the pack format, https://git-scm.com/docs/pack-format, without keeping any content. JGit keeps an object in memory
 * while other objects are made of it. Which ones at the same time depends on their order, so all of them are counted.
 */
private class PackScan(private val memory: PushMemory) {
    private enum class Part { HEADER, TYPE, SIZE, NEAR_BASE, FAR_BASE, CONTENT, END }

    private class Base(var size: Long, var deltas: Int = 0)

    private var part = Part.HEADER
    private var position = 0L
    private val head = ByteArray(20)
    private var headLength = 0
    private var objectsLeft = 0L
    private var unpacked = 0L
    private var largest = 0L
    private val objects = HashMap<Long, Base>()
    private val farBases = HashMap<String, Base>()

    // the object that is being read
    private var start = 0L
    private var type = 0
    private var size = 0L
    private var shift = 0
    private var distance = 0L
    private val inflater = Inflater()
    private val content = ByteArray(8192)
    private val deltaHead = ByteArray(20)
    private var inflated = 0L

    private val isDelta get() = type == Constants.OBJ_OFS_DELTA || type == Constants.OBJ_REF_DELTA

    fun accept(bytes: ByteArray, offset: Int, length: Int) {
        var at = offset
        val end = offset + length
        while (at < end && part != Part.END) {
            val used = if (part == Part.CONTENT) content(bytes, at, end - at) else 1.also { header(bytes[at]) }
            at += used
            position += used
            if (part == Part.CONTENT && inflater.finished()) endObject()
        }
    }

    private fun header(byte: Byte) {
        val value = byte.toInt() and 0xff
        when (part) {
            Part.HEADER -> if (collect(byte, 12)) {
                objectsLeft = (8..11).fold(0L) { sum, i -> sum * 256 + (head[i].toInt() and 0xff) }
                if (objectsLeft > MAX_OBJECTS) throw IOException("The push has more than $MAX_OBJECTS objects. Push fewer commits at a time.")
                memory.take(objectsLeft * MEMORY_PER_OBJECT)
                part = if (objectsLeft == 0L) Part.END else Part.TYPE
            }
            Part.TYPE -> {
                start = position
                type = value shr 4 and 7
                size = (value and 15).toLong()
                shift = 4
                distance = -1
                if (value < 128) sizeIsKnown() else part = Part.SIZE
            }
            Part.SIZE -> {
                if (shift > 32) throw damaged()
                size += (value and 127).toLong() shl shift
                shift += 7
                if (value < 128) sizeIsKnown()
            }
            Part.NEAR_BASE -> {
                distance = (distance + 1 shl 7) + (value and 127)
                if (distance > position) throw damaged()
                if (value < 128) part = Part.CONTENT
            }
            Part.FAR_BASE -> if (collect(byte, 20)) part = Part.CONTENT
            Part.CONTENT, Part.END -> error("not a header")
        }
    }

    /** Returns true with the last of [count] bytes. */
    private fun collect(byte: Byte, count: Int): Boolean {
        head[headLength++] = byte
        return (headLength == count).also { if (it) headLength = 0 }
    }

    private fun sizeIsKnown() {
        inflated = 0
        inflater.reset()
        part = when (type) {
            Constants.OBJ_BLOB -> Part.CONTENT
            Constants.OBJ_COMMIT, Constants.OBJ_TREE, Constants.OBJ_TAG -> Part.CONTENT.also { checkedDirectorySize(size) }
            Constants.OBJ_OFS_DELTA -> Part.NEAR_BASE
            Constants.OBJ_REF_DELTA -> Part.FAR_BASE
            else -> throw damaged()
        }
    }

    private fun content(bytes: ByteArray, offset: Int, length: Int): Int {
        inflater.setInput(bytes, offset, length)
        try {
            while (!inflater.finished()) {
                val count = inflater.inflate(content)
                if (count == 0 && !inflater.finished()) if (inflater.needsInput()) break else throw damaged()
                for (i in inflated until minOf(inflated + count, deltaHead.size.toLong())) deltaHead[i.toInt()] = content[(i - inflated).toInt()]
                inflated += count
                unpack(count.toLong())
                if (inflated > size) throw damaged()
            }
        } catch (_: DataFormatException) {
            throw damaged()
        }
        return length - inflater.remaining
    }

    private fun endObject() {
        if (inflated != size) throw damaged()
        var fullSize = size
        if (isDelta) {
            // a delta starts with the sizes of its base and of its result
            val sizes = deltaHead.iterator()
            val baseSize = sizes.number()
            fullSize = sizes.number()
            unpack(fullSize)
            val base = if (type == Constants.OBJ_OFS_DELTA) objects[start - distance] ?: throw damaged() else farBases.getOrPut(head.toHexString()) { Base(0) }
            val before = kept(base)
            base.size = maxOf(base.size, baseSize)
            base.deltas++
            memory.take(kept(base) - before)
            largest = maxOf(largest, base.size + size + fullSize)
        }
        objects[start] = Base(fullSize)
        objectsLeft--
        part = if (objectsLeft == 0L) Part.END else Part.TYPE
        if (part == Part.END) {
            inflater.end()
            memory.take(largest)
        }
    }

    /** JGit drops an object with its last delta. One that is named by its hash may have other deltas that name its position. */
    private fun kept(base: Base): Long = if (base.deltas > (if (type == Constants.OBJ_REF_DELTA) 0 else 1)) base.size else 0

    private fun ByteIterator.number(): Long {
        var number = 0L
        for (shift in 0..35 step 7) {
            val value = nextByte().toInt() and 0xff
            number += (value and 127).toLong() shl shift
            if (value < 128) return number
        }
        throw damaged()
    }

    private fun unpack(bytes: Long) {
        unpacked += bytes
        if (unpacked > MAX_UNPACKED) throw IOException("The files of this push are too large when they are unpacked. Push fewer commits at a time.")
    }

    private fun damaged() = IOException("The pushed data is damaged. Try again.")
}
