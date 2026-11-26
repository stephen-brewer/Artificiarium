package artificiarium.sandbox.logging

import artificiarium.shared.utils.OsLogger

private const val SEGMENT_BYTES = 800
internal fun OsLogger.logBytes(what: String, fd: Int, bytes: ByteArray, length: Int) {
    var start = 0
    while (start < length) {
        val end = minOf(start + SEGMENT_BYTES, length)
        this.debug("fd=$fd $what $length bytes [$start,$end): ${bytes.decodeToString(start, end)}")
        start = end
    }
}
