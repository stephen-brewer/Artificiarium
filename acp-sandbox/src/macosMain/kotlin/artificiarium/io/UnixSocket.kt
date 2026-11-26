package artificiarium.io

import artificiarium.shared.io.ConnectionTarget
import artificiarium.shared.io.FdSink
import artificiarium.shared.io.FdSource

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.io.IOException
import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.buffered
import platform.posix.AF_UNIX
import platform.posix.SOCK_STREAM
import platform.posix.errno
import platform.posix.memset
import platform.posix.sockaddr
import platform.posix.socket
import platform.posix.strerror
import platform.posix.close as posixClose
import platform.posix.connect as posixConnect

private const val SOCKADDR_UN_SIZE = 106
private const val SOCKADDR_UN_PATH_LIMIT = 104

class UnixSocket private constructor(private val fd: Int) : AutoCloseable {
    val source: Source = FdSource(fd, ConnectionTarget.PARENT, onBytes = arrived(fd)).buffered()
    val sink: Sink = FdSink(fd, ConnectionTarget.PARENT, onBytes = sending(fd)).buffered()
    private var closed = false

    override fun close() {
        if (closed) return
        closed = true
        if (posixClose(fd) != 0) throw posixFailure("close", fd)
    }

    companion object {
        fun connect(path: String): UnixSocket {
            val bytes = path.encodeToByteArray()
            if (bytes.size >= SOCKADDR_UN_PATH_LIMIT) {
                throw IOException("socket path is too long (limit ${SOCKADDR_UN_PATH_LIMIT - 1} bytes): $path")
            }
            if (bytes.any { it == 0.toByte() }) throw IOException("socket path contains NUL")
            val fd = socket(AF_UNIX, SOCK_STREAM, 0)
            if (fd < 0) throw IOException("socket: ${errnoText(errno)}")
            val failed = memScoped {
                val address = unixAddress(bytes)
                if (posixConnect(fd, address.reinterpret<sockaddr>(), SOCKADDR_UN_SIZE.convert()) == 0) null else errno
            }
            if (failed != null) {
                posixClose(fd)
                throw IOException("connect $path: ${errnoText(failed)}")
            }
            return UnixSocket(fd)
        }
    }
}

private fun MemScope.unixAddress(path: ByteArray): CPointer<ByteVar> {
    val address = allocArray<ByteVar>(SOCKADDR_UN_SIZE)
    memset(address, 0, SOCKADDR_UN_SIZE.convert())
    address[0] = SOCKADDR_UN_SIZE.toByte()
    address[1] = AF_UNIX.toByte()
    path.forEachIndexed { index, byte -> address[2 + index] = byte }
    return address
}

private fun errnoText(code: Int): String = strerror(code)?.toKString() ?: "errno $code"
