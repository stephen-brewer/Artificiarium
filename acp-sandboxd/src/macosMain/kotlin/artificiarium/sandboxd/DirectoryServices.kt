package artificiarium.sandboxd

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.darwin.*
import platform.posix.*

private const val UUID_BYTES = 16

fun lookupGid(name: String): UInt? = getgrnam(name)?.pointed?.gr_gid

fun directoryIsMember(uid: UInt, gid: UInt): Boolean? {
    return memScoped {
        val user = allocArray<UByteVar>(UUID_BYTES)
        val group = allocArray<UByteVar>(UUID_BYTES)
        if (mbr_uid_to_uuid(uid, user) != 0) return@memScoped null
        if (mbr_gid_to_uuid(gid, group) != 0) return@memScoped null
        val isMember = alloc<IntVar>()
        if (mbr_check_membership(user, group, isMember.ptr) != 0) return@memScoped null
        isMember.value != 0
    }
}
