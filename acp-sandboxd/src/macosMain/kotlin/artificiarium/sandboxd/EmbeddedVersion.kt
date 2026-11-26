
package artificiarium.sandboxd

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import platform.posix.EINTR
import platform.posix.O_CLOEXEC
import platform.posix.O_RDONLY
import platform.posix.close
import platform.posix.errno
import platform.posix.fstat
import platform.posix.open
import platform.posix.pread
import platform.posix.stat

sealed class EmbeddedVersion {
    data class Found(val version: String) : EmbeddedVersion()
    data class Missing(val reason: String) : EmbeddedVersion()
}

internal class VersionUnreadable(message: String) : Exception(message)

private const val MH_MAGIC_64 = 0xfeedfacfL
private const val LC_SEGMENT_64 = 0x19L
private const val MACH_HEADER_SIZE = 32
private const val SEGMENT_HEADER_SIZE = 72
private const val SECTION_SIZE = 80
private const val MAX_LOAD_COMMANDS = 4096L

private const val MAX_HEAD_BYTES = 64 * 1024
private const val MAX_PLIST_BYTES = 64 * 1024L

private fun ByteArray.u32(at: Int): Long? {
    if (at < 0 || at + 4 > size) return null
    var value = 0L
    for (i in 3 downTo 0) value = (value shl 8) or (this[at + i].toLong() and 0xff)
    return value
}

private fun ByteArray.u64(at: Int): Long? {
    if (at < 0 || at + 8 > size) return null
    var value = 0L
    for (i in 7 downTo 0) value = (value shl 8) or (this[at + i].toLong() and 0xff)
    return value
}

private fun ByteArray.name16(at: Int): String? {
    if (at < 0 || at + 16 > size) return null
    var end = at
    while (end < at + 16 && this[end] != 0.toByte()) end++
    return decodeToString(at, end)
}

internal class PlistLocation(val offset: Long, val size: Long)

internal fun locateInfoPlist(head: ByteArray): PlistLocation {
    fun fail(why: String): Nothing = throw VersionUnreadable(why)
    val magic = head.u32(0) ?: fail("shorter than a Mach-O header")
    if (magic != MH_MAGIC_64) fail("not a thin 64-bit little-endian Mach-O file (magic 0x${magic.toString(16)})")
    val commands = head.u32(16) ?: fail("shorter than a Mach-O header")
    if (commands > MAX_LOAD_COMMANDS) fail("implausible number of load commands: $commands")
    var at = MACH_HEADER_SIZE
    for (command in 0 until commands.toInt()) {
        val cmd = head.u32(at) ?: fail("the load commands are cut off")
        val cmdsize = head.u32(at + 4) ?: fail("the load commands are cut off")
        if (cmdsize < 8 || at + cmdsize > head.size) fail("load command $command is malformed or cut off")
        if (cmd == LC_SEGMENT_64) {
            val sections = head.u32(at + 64) ?: fail("segment header cut off")
            var section = at + SEGMENT_HEADER_SIZE
            for (index in 0 until sections.toInt().coerceAtMost(1024)) {
                if (section + SECTION_SIZE > at + cmdsize) fail("segment lists more sections than it holds")
                if (head.name16(section) == "__info_plist" && head.name16(section + 16) == "__TEXT") {
                    val size = head.u64(section + 40) ?: fail("section header cut off")
                    val offset = head.u32(section + 48) ?: fail("section header cut off")
                    return PlistLocation(offset, size)
                }
                section += SECTION_SIZE
            }
        }
        at += cmdsize.toInt()
    }
    fail("no __TEXT,__info_plist section")
}

private val bundleVersion = Regex("""<key>\s*CFBundleVersion\s*</key>\s*<string>([^<]*)</string>""")

internal fun bundleVersionOf(plist: ByteArray): String {
    val text = plist.decodeToString()
    val version = bundleVersion.find(text)?.groupValues?.get(1)?.trim()
    if (version.isNullOrEmpty()) throw VersionUnreadable("the embedded plist has no CFBundleVersion")
    return version
}

fun readEmbeddedVersion(path: String): EmbeddedVersion =
    try {
        EmbeddedVersion.Found(readVersion(path))
    } catch (e: VersionUnreadable) {
        EmbeddedVersion.Missing(e.message ?: "unreadable")
    }

private fun readVersion(path: String): String {
    val fd = open(path, O_RDONLY or O_CLOEXEC)
    if (fd < 0) throw VersionUnreadable("cannot open $path: ${errnoText(errno)}")
    try {
        val fileSize = memScoped {
            val st = alloc<stat>()
            if (fstat(fd, st.ptr) != 0) throw VersionUnreadable("cannot stat $path: ${errnoText(errno)}")
            st.st_size
        }
        val head = readAt(fd, 0, minOf(fileSize, MAX_HEAD_BYTES.toLong()).toInt(), path)
        val location = locateInfoPlist(head)
        if (location.size !in 1..MAX_PLIST_BYTES) throw VersionUnreadable("the embedded plist has an implausible size: ${location.size}")
        if (location.offset + location.size > fileSize) throw VersionUnreadable("the embedded plist lies beyond the end of the file")
        return bundleVersionOf(readAt(fd, location.offset, location.size.toInt(), path))
    } finally {
        close(fd)
    }
}

private fun readAt(fd: Int, offset: Long, length: Int, path: String): ByteArray {
    val bytes = ByteArray(length)
    var done = 0
    while (done < length) {
        val n = bytes.usePinned { pread(fd, it.addressOf(done), (length - done).convert(), offset + done) }
        if (n < 0) {
            if (errno == EINTR) continue
            throw VersionUnreadable("cannot read $path: ${errnoText(errno)}")
        }
        if (n == 0L) throw VersionUnreadable("$path ends before the data its Mach-O header describes")
        done += n.toInt()
    }
    return bytes
}
