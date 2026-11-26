package artificiarium.sandboxd

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.value
import platform.darwin.*
import platform.posix.*

class ListenerException(message: String, val code: Int = 0) : Exception(message)

sealed class LaunchdSockets {
    class Refused(val code: Int) : LaunchdSockets()
    class Handed(val descriptors: List<Int>) : LaunchdSockets()
}

fun acquireListener(
    options: Options,
    log: (String) -> Unit,
    askLaunchd: (name: String) -> LaunchdSockets = ::askLaunchdForSockets,
): Int {
    val path = options.socketPath ?: return launchdListener("Listener", askLaunchd)
    log("WARNING: development mode: listening on $path (mode 0600) instead of the socket launchd provides")
    return listenOnPath(path)
}

private fun launchdListener(name: String, askLaunchd: (String) -> LaunchdSockets): Int =
    when (val answer = askLaunchd(name)) {
        is LaunchdSockets.Refused ->
            throw ListenerException("launch_activate_socket(\"$name\"): ${errnoText(answer.code)}", answer.code)
        is LaunchdSockets.Handed -> {
            if (answer.descriptors.size != 1) {
                answer.descriptors.forEach { close(it) }
                throw ListenerException("launch_activate_socket(\"$name\") returned ${answer.descriptors.size} descriptors, expected 1")
            }
            answer.descriptors[0]
        }
    }

fun askLaunchdForSockets(name: String): LaunchdSockets = memScoped {
    val fds = alloc<CPointerVar<IntVar>>()
    val count = alloc<ULongVar>()
    val code = launch_activate_socket(name, fds.ptr, count.ptr)
    if (code != 0) return@memScoped LaunchdSockets.Refused(code)
    val array = fds.value ?: return@memScoped LaunchdSockets.Handed(emptyList())
    try {
        LaunchdSockets.Handed(List(count.value.toInt()) { array[it] })
    } finally {
        free(array)
    }
}

private const val SOCKADDR_UN_SIZE = 106
private const val SOCKET_FILE_TYPE_MASK = 0xF000
private const val SOCKET_FILE_TYPE = 0xC000

fun listenOnPath(path: String): Int {
    val bytes = path.encodeToByteArray()
    if (bytes.size >= 104) throw ListenerException("socket path is too long (limit 103 bytes): $path")
    if (bytes.any { it == 0.toByte() }) throw ListenerException("socket path contains NUL")
    removeLeftoverSocket(path)
    val fd = socket(AF_UNIX, SOCK_STREAM, 0)
    if (fd < 0) throw ListenerException("socket: ${errnoText(errno)}", errno)
    val oldMask = umask(0x7Fu.convert())
    try {
        memScoped {
            val address = unixAddress(bytes)
            if (bind(fd, address.reinterpret<sockaddr>(), SOCKADDR_UN_SIZE.convert()) != 0) {
                val code = errno
                close(fd)
                throw ListenerException("bind $path: ${errnoText(code)}", code)
            }
        }
    } finally {
        umask(oldMask)
    }
    if (listen(fd, 64) != 0) {
        val code = errno
        close(fd)
        unlink(path)
        throw ListenerException("listen $path: ${errnoText(code)}", code)
    }
    return fd
}

private fun MemScope.unixAddress(path: ByteArray): CPointer<ByteVar> {
    val address = allocArray<ByteVar>(SOCKADDR_UN_SIZE)
    memset(address, 0, SOCKADDR_UN_SIZE.convert())
    address[0] = SOCKADDR_UN_SIZE.toByte()
    address[1] = AF_UNIX.toByte()
    path.forEachIndexed { index, byte -> address[2 + index] = byte }
    return address
}

private fun removeLeftoverSocket(path: String) {
    memScoped {
        val info = alloc<stat>()
        if (lstat(path, info.ptr) != 0) {
            val code = errno
            if (code == ENOENT) return@memScoped
            throw ListenerException("cannot stat $path: ${errnoText(code)}", code)
        }
        if ((info.st_mode.toInt() and SOCKET_FILE_TYPE_MASK) != SOCKET_FILE_TYPE) {
            throw ListenerException("$path exists and is not a socket; not removing it")
        }
        if (unlink(path) != 0) {
            val code = errno
            throw ListenerException("cannot remove the old socket $path: ${errnoText(code)}", code)
        }
    }
}
