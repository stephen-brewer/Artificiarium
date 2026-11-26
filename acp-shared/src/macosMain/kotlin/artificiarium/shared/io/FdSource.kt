package artificiarium.shared.io

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.io.Buffer
import kotlinx.io.RawSource
import platform.posix.close
import platform.posix.read

class FdSource(
    private val fd: Int,
    private val connectionTarget: ConnectionTarget = ConnectionTarget.CHILD,
    private val onBytes: ((bytes: ByteArray, count: Int) -> Unit)? = null,
) : RawSource {
    private val chunk = ByteArray(CHUNK_SIZE)
    private var closed = false

    override fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
        require(byteCount >= 0) { "byteCount: $byteCount < 0" }
        check(!closed) { "closed" }
        if (byteCount == 0L) return 0L
        val count = chunk.usePinned { pinned ->
            val result = read(fd, pinned.addressOf(0), minOf(byteCount, chunk.size.toLong()).convert())
            if (result < 0) throw posixFailure("read", fd)
            result
        }
        if (count == 0L) return -1L
        onBytes?.invoke(chunk, count.toInt())
        sink.write(chunk, 0, count.toInt())
        return count
    }

    override fun close() {
        if (closed) return
        val result = if (connectionTarget == ConnectionTarget.CHILD) close(fd) else 0
        closed = true
        if (result != 0) throw posixFailure("close", fd)
    }
}
