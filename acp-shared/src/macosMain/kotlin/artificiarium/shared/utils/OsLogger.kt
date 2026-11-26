package artificiarium.shared.utils

import artificiarium.shared.utils.posix.sbx_log
import artificiarium.shared.utils.posix.sbx_log_create
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.STDERR_FILENO
import platform.posix.gmtime_r
import platform.posix.strftime
import platform.posix.time
import platform.posix.time_tVar
import platform.posix.tm
import platform.posix.write

fun formatTimestamp(epochSeconds: Long): String = memScoped {
    val seconds = alloc<time_tVar>()
    seconds.value = epochSeconds
    val parts = alloc<tm>()
    gmtime_r(seconds.ptr, parts.ptr)
    val buffer = allocArray<ByteVar>(32)
    strftime(buffer, 32.convert(), "%Y-%m-%dT%H:%M:%SZ", parts.ptr)
    buffer.toKString()
}

fun logLine(subsystem: String, message: String, epochSeconds: Long): String =
    "$subsystem: ${formatTimestamp(epochSeconds)} ${sanitizeForLog(message)}\n"

class OsLogger(
    private val subsystem: String,
    category: String,
    var echoToStderr: Boolean = false
) : Logger {
    private val log = sbx_log_create(subsystem, category)

    override fun debug(message: String) = emit(LogLevel.DEBUG, message, false)

    override fun info(message: String) = emit(LogLevel.INFO, message, false)

    override fun notice(message: String) = emit(LogLevel.NOTICE, message, false)

    override fun error(message: String) = emit(LogLevel.ERROR, message, true)

    override fun fault(message: String) = emit(LogLevel.FAULT, message, true)

    fun debug(message: String, stderr: Boolean) = emit(LogLevel.DEBUG, message, stderr)
    fun info(message: String, stderr: Boolean) = emit(LogLevel.INFO, message, stderr)
    fun notice(message: String, stderr: Boolean) = emit(LogLevel.NOTICE, message, stderr)
    fun error(message: String, stderr: Boolean) = emit(LogLevel.ERROR, message, stderr)
    fun fault(message: String, stderr: Boolean) = emit(LogLevel.FAULT, message, stderr)

    private fun emit(level: Int, message: String, stderr: Boolean) {
        sbx_log(log, level, sanitizeForLog(message))
        if (stderr || echoToStderr) {
            val bytes = logLine(subsystem, message, time(null)).encodeToByteArray()
            bytes.usePinned { write(STDERR_FILENO, it.addressOf(0), bytes.size.convert()) }
        }
    }
}
