package artificiarium.io

import artificiarium.sandbox.logging.logBytes
import artificiarium.shared.utils.OsLogger

private val ioLogger = OsLogger("acp-sbx", "io")

internal fun arrived(fd: Int): (bytes: ByteArray, count: Int) -> Unit = { bytes, count ->
    ioLogger.logBytes("arrived", fd, bytes, count)
}

internal fun sending(fd: Int): (bytes: ByteArray, count: Int) -> Unit = { bytes, count ->
    ioLogger.logBytes("sending", fd, bytes, count)
}
