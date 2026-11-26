package artificiarium.sandbox.cli

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.io.IOException
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.S_IFSOCK
import platform.posix.X_OK
import platform.posix.access
import platform.posix.errno
import platform.posix.free
import platform.posix.realpath
import platform.posix.stat
import platform.posix.strerror

fun resolvedWorkingDirectory(): String {
    val real = realpath(".", null)
    if (real == null) {
        val code = errno
        throw IOException("realpath .: ${strerror(code)?.toKString() ?: "errno $code"}")
    }
    try {
        return real.toKString()
    } finally {
        free(real)
    }
}

fun isExecutableFile(path: String): Boolean = memScoped {
    val info = alloc<stat>()
    stat(path, info.ptr) == 0 &&
        (info.st_mode.toInt() and S_IFMT) == S_IFREG &&
        access(path, X_OK) == 0
}

fun isSocket(path: String): Boolean = memScoped {
    val info = alloc<stat>()
    stat(path, info.ptr) == 0 && (info.st_mode.toInt() and S_IFMT) == S_IFSOCK
}
