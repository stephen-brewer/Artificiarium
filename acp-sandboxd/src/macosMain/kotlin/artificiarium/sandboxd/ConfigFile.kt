package artificiarium.sandboxd

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.EINTR
import platform.posix.O_CLOEXEC
import platform.posix.O_RDONLY
import platform.posix.close
import platform.posix.errno
import platform.posix.fstat
import platform.posix.geteuid
import platform.posix.open
import platform.posix.read
import platform.posix.stat
import platform.posix.strerror

const val CONFIG_PATH = "/usr/local/etc/acp-sandboxd.jsonc"

private const val MAX_CONFIG_BYTES = 1 shl 20

private const val S_IFMT_MASK = 0xF000
private const val S_IFREG_BITS = 0x8000
private const val GROUP_OTHER_WRITE = 0x12

fun isTrustedConfigFile(uid: UInt, mode: Int, named: Boolean, daemonUid: UInt): Boolean {
    val trustedOwner = uid == 0u || (named && uid == daemonUid)
    return trustedOwner && (mode and S_IFMT_MASK) == S_IFREG_BITS && (mode and GROUP_OTHER_WRITE) == 0
}

fun readConfigFile(namedPath: String?, daemonUid: UInt = geteuid()): String {
    val named = namedPath != null
    val owners = if (named && daemonUid != 0u) "root or by the daemon's user (uid $daemonUid)" else "root"
    return readTrustedFile(namedPath ?: CONFIG_PATH, owners) { uid, mode -> isTrustedConfigFile(uid, mode, named, daemonUid) }
}

internal fun readTrustedFile(path: String, owners: String, isTrusted: (uid: UInt, mode: Int) -> Boolean): String {
    val fd = open(path, O_RDONLY or O_CLOEXEC)
    if (fd < 0) throw ConfigException("cannot open $path: ${errnoMessage()}")
    try {
        val size = memScoped {
            val st = alloc<stat>()
            if (fstat(fd, st.ptr) != 0) throw ConfigException("cannot stat $path: ${errnoMessage()}")
            if (!isTrusted(st.st_uid, st.st_mode.toInt())) {
                throw ConfigException("$path must be a regular file owned by $owners and not writable by group or others")
            }
            if (st.st_size > MAX_CONFIG_BYTES) throw ConfigException("$path is larger than $MAX_CONFIG_BYTES bytes")
            st.st_size.toInt()
        }
        if (size == 0) throw ConfigException("$path is empty")
        val bytes = ByteArray(size)
        var offset = 0
        bytes.usePinned { pinned ->
            while (offset < size) {
                val n = read(fd, pinned.addressOf(offset), (size - offset).convert())
                if (n < 0) {
                    if (errno == EINTR) continue
                    throw ConfigException("cannot read $path: ${errnoMessage()}")
                }
                if (n == 0L) break
                offset += n.toInt()
            }
        }
        if (offset != size) throw ConfigException("$path changed while it was being read")
        return try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (e: CharacterCodingException) {
            throw ConfigException("$path is not valid UTF-8", e)
        }
    } finally {
        close(fd)
    }
}

private fun errnoMessage(): String = strerror(errno)?.toKString() ?: "errno $errno"
