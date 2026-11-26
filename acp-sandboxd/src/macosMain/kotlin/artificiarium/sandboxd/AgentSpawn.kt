package artificiarium.sandboxd

import artificiarium.sandboxd.posix.POSIX_SPAWN_CLOEXEC_DEFAULT
import artificiarium.sandboxd.posix.POSIX_SPAWN_START_SUSPENDED
import artificiarium.sandboxd.posix.posix_spawn
import artificiarium.sandboxd.posix.posix_spawn_file_actions_adddup2
import artificiarium.sandboxd.posix.posix_spawn_file_actions_addopen
import artificiarium.sandboxd.posix.posix_spawn_file_actions_destroy
import artificiarium.sandboxd.posix.posix_spawn_file_actions_init
import artificiarium.sandboxd.posix.posix_spawn_file_actions_tVar
import artificiarium.sandboxd.posix.posix_spawnattr_destroy
import artificiarium.sandboxd.posix.posix_spawnattr_init
import artificiarium.sandboxd.posix.posix_spawnattr_setflags
import artificiarium.sandboxd.posix.posix_spawnattr_tVar
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.EBADF
import platform.posix.EINVAL
import platform.posix.O_WRONLY
import platform.posix.strerror

private class SpawnFailure(val code: Int, message: String) : Exception(message)

internal fun errnoText(code: Int): String = strerror(code)?.toKString() ?: "errno $code"

private fun check(returned: Int, what: String) {
    if (returned != 0) throw SpawnFailure(returned, "$what: ${errnoText(returned)}")
}

private fun MemScope.cStringArray(items: List<String>): CPointer<CPointerVar<ByteVar>> {
    val array = allocArray<CPointerVar<ByteVar>>(items.size + 1)
    items.forEachIndexed { index, item -> array[index] = item.cstr.getPointer(this) }
    array[items.size] = null
    return array
}

sealed class SocketSpawn {
    class Started(val pid: Int) : SocketSpawn()
    class Failed(val code: Int, val message: String) : SocketSpawn()
}

fun spawnAgentOnSocket(
    socketFd: Int,
    command: String,
    args: List<String>,
    env: Map<String, String>,
    startSuspended: Boolean = false,
): SocketSpawn {
    val envp = env.map { (name, value) -> "$name=$value" }
    if ((listOf(command) + args + envp).any { '\u0000' in it }) {
        return SocketSpawn.Failed(EINVAL, "command, arguments and environment must not contain NUL")
    }
    if (socketFd <= 2) return SocketSpawn.Failed(EBADF, "the socket descriptor must not be a standard descriptor")
    return try {
        SocketSpawn.Started(memScoped { spawnChildOnSocket(socketFd, command, listOf(command) + args, envp, startSuspended) })
    } catch (e: SpawnFailure) {
        SocketSpawn.Failed(e.code, e.message ?: "spawn failed")
    }
}

private fun MemScope.spawnChildOnSocket(
    socketFd: Int,
    command: String,
    argv: List<String>,
    envp: List<String>,
    startSuspended: Boolean,
): Int {
    val actions = alloc<posix_spawn_file_actions_tVar>()
    val attr = alloc<posix_spawnattr_tVar>()
    check(posix_spawn_file_actions_init(actions.ptr), "posix_spawn_file_actions_init")
    try {
        check(posix_spawnattr_init(attr.ptr), "posix_spawnattr_init")
        try {
            check(posix_spawn_file_actions_adddup2(actions.ptr, socketFd, 0), "posix_spawn_file_actions_adddup2 (stdin)")
            check(posix_spawn_file_actions_adddup2(actions.ptr, socketFd, 1), "posix_spawn_file_actions_adddup2 (stdout)")
            check(posix_spawn_file_actions_addopen(actions.ptr, 2, "/dev/null", O_WRONLY, 0.convert()), "posix_spawn_file_actions_addopen (stderr)")
            val flags = POSIX_SPAWN_CLOEXEC_DEFAULT or (if (startSuspended) POSIX_SPAWN_START_SUSPENDED else 0)
            check(posix_spawnattr_setflags(attr.ptr, flags.toShort()), "posix_spawnattr_setflags")
            val pid = alloc<IntVar>()
            check(posix_spawn(pid.ptr, command, actions.ptr, attr.ptr, cStringArray(argv), cStringArray(envp)), "posix_spawn")
            return pid.value
        } finally {
            posix_spawnattr_destroy(attr.ptr)
        }
    } finally {
        posix_spawn_file_actions_destroy(actions.ptr)
    }
}
