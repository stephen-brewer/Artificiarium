package artificiarium.session

import artificiarium.session.posix.POSIX_SPAWN_CLOEXEC_DEFAULT
import artificiarium.session.posix.posix_spawn
import artificiarium.session.posix.posix_spawn_file_actions_adddup2
import artificiarium.session.posix.posix_spawn_file_actions_destroy
import artificiarium.session.posix.posix_spawn_file_actions_init
import artificiarium.session.posix.posix_spawn_file_actions_tVar
import artificiarium.session.posix.posix_spawnattr_destroy
import artificiarium.session.posix.posix_spawnattr_init
import artificiarium.session.posix.posix_spawnattr_setflags
import artificiarium.session.posix.posix_spawnattr_tVar
import artificiarium.session.posix.session_environ
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.close
import platform.posix.errno
import platform.posix.pipe
import platform.posix.strerror

class SpawnFailure(val code: Int, message: String) : Exception(message)

class AgentProcess(val pid: Int, val stdin: Int, val stdout: Int, val stderr: Int)

private fun errnoText(code: Int): String = strerror(code)?.toKString() ?: "errno $code"

private fun check(returned: Int, what: String) {
    if (returned != 0) throw SpawnFailure(returned, "$what: ${errnoText(returned)}")
}

internal fun MemScope.cStringArray(items: List<String>): CPointer<CPointerVar<ByteVar>> {
    val array = allocArray<CPointerVar<ByteVar>>(items.size + 1)
    items.forEachIndexed { index, item -> array[index] = item.cstr.getPointer(this) }
    array[items.size] = null
    return array
}

private class Pipe(val read: Int, val write: Int)

private fun MemScope.openPipe(): Pipe {
    val ends = allocArray<IntVar>(2)
    if (pipe(ends) != 0) {
        val code = errno
        throw SpawnFailure(code, "pipe: ${errnoText(code)}")
    }
    return Pipe(ends[0], ends[1])
}

fun spawnAgent(command: String, args: List<String>): AgentProcess = memScoped {
    val opened = mutableListOf<Int>()
    try {
        val toAgent = openPipe().also { opened += listOf(it.read, it.write) }
        val fromAgent = openPipe().also { opened += listOf(it.read, it.write) }
        val errors = openPipe().also { opened += listOf(it.read, it.write) }
        val pid = spawnOnPipes(command, listOf(command) + args, toAgent.read, fromAgent.write, errors.write)
        close(toAgent.read)
        close(fromAgent.write)
        close(errors.write)
        AgentProcess(pid, toAgent.write, fromAgent.read, errors.read)
    } catch (e: SpawnFailure) {
        opened.forEach { close(it) }
        throw e
    }
}

private fun MemScope.spawnOnPipes(command: String, argv: List<String>, stdinFd: Int, stdoutFd: Int, stderrFd: Int): Int {
    val actions = alloc<posix_spawn_file_actions_tVar>()
    val attr = alloc<posix_spawnattr_tVar>()
    check(posix_spawn_file_actions_init(actions.ptr), "posix_spawn_file_actions_init")
    try {
        check(posix_spawnattr_init(attr.ptr), "posix_spawnattr_init")
        try {
            check(posix_spawn_file_actions_adddup2(actions.ptr, stdinFd, 0), "posix_spawn_file_actions_adddup2 (stdin)")
            check(posix_spawn_file_actions_adddup2(actions.ptr, stdoutFd, 1), "posix_spawn_file_actions_adddup2 (stdout)")
            check(posix_spawn_file_actions_adddup2(actions.ptr, stderrFd, 2), "posix_spawn_file_actions_adddup2 (stderr)")
            check(posix_spawnattr_setflags(attr.ptr, POSIX_SPAWN_CLOEXEC_DEFAULT.toShort()), "posix_spawnattr_setflags")
            val pid = alloc<IntVar>()
            check(posix_spawn(pid.ptr, command, actions.ptr, attr.ptr, cStringArray(argv), session_environ()), "posix_spawn")
            return pid.value
        } finally {
            posix_spawnattr_destroy(attr.ptr)
        }
    } finally {
        posix_spawn_file_actions_destroy(actions.ptr)
    }
}
