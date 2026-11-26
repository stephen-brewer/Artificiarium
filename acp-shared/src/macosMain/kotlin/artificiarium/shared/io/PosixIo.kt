package artificiarium.shared.io

import kotlinx.cinterop.toKString
import kotlinx.io.IOException
import platform.posix.errno
import platform.posix.strerror

internal fun posixFailure(operation: String, fd: Int): IOException =
    IOException("$operation(fd=$fd) failed: ${strerror(errno)?.toKString()}")

internal const val CHUNK_SIZE = 8192
