package artificiarium.shared.io

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.RawSink
import platform.posix.F_SETNOSIGPIPE
import platform.posix.close
import platform.posix.fcntl
import platform.posix.write

class FdSink(
    private val fd: Int,
    private val connectionTarget: ConnectionTarget = ConnectionTarget.CHILD,
    private val onBytes: ((bytes: ByteArray, count: Int) -> Unit)? = null,
) : RawSink {
    private val chunk = ByteArray(CHUNK_SIZE)
    private var closed = false

    init {
        if (fcntl(fd, F_SETNOSIGPIPE, 1) != 0) throw posixFailure("fcntl(F_SETNOSIGPIPE)", fd)
    }

    override fun write(source: Buffer, byteCount: Long) {
        require(byteCount >= 0) { "byteCount: $byteCount < 0" }
        require(source.size >= byteCount) { "size=${source.size} < byteCount=$byteCount" }
        check(!closed) { "closed" }
        var remaining = byteCount
        while (remaining > 0) {
            val count = source.readAtMostTo(chunk, 0, minOf(remaining, chunk.size.toLong()).toInt())
            onBytes?.invoke(chunk, count)
            writeFully(count)
            remaining -= count
        }
    }

    override fun flush() {
        check(!closed) { "closed" }
    }

    override fun close() {
        if (closed) return
        val result = if (connectionTarget == ConnectionTarget.CHILD) close(fd) else 0
        closed = true
        if (result != 0) throw posixFailure("close", fd)
    }

    private fun writeFully(length: Int) {
        chunk.usePinned { pinned ->
            var offset = 0
            while (offset < length) {
                val result = write(fd, pinned.addressOf(offset), (length - offset).convert())
                when {
                    result > 0 -> offset += result.toInt()
                    result == 0L -> throw IOException("write(fd=$fd) made no progress")
                    else -> throw posixFailure("write", fd)
                }
            }
        }
    }
}
