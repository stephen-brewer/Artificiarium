package artificiarium.session

import artificiarium.session.seatbelt.session_sandbox_apply
import artificiarium.session.seatbelt.session_sandbox_free_error
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix._CS_DARWIN_USER_TEMP_DIR
import platform.posix.confstr
import platform.posix.errno
import platform.posix.free
import platform.posix.getpwuid
import platform.posix.getuid
import platform.posix.realpath
import platform.posix.strerror

class SandboxFailure(message: String) : Exception(message)

internal const val DEFAULT_PROFILE = "default"

private const val PATH_BUFFER = 1024

@Suppress("UNUSED_PARAMETER")
internal fun profileFor(command: String): String = Profiles.byName.getValue(DEFAULT_PROFILE)

internal fun sandboxParameters(): Map<String, String> = mapOf(
    "HOME" to resolved(homeDirectory()),
    "TMPDIR" to resolved(userTempDirectory()),
)

internal fun applyProfile(profile: String, parameters: Map<String, String>): Unit = memScoped {
    val error = alloc<CPointerVar<ByteVar>>()
    error.value = null
    val returned = session_sandbox_apply(profile, cStringArray(parameters.flatMap { listOf(it.key, it.value) }), error.ptr)
    if (returned != 0) {
        val message = error.value?.toKString() ?: "sandbox_init_with_parameters returned $returned"
        session_sandbox_free_error(error.value)
        throw SandboxFailure(message)
    }
}

private fun homeDirectory(): String {
    val entry = getpwuid(getuid()) ?: throw SandboxFailure("no password entry for uid ${getuid()}")
    val home = entry.pointed.pw_dir?.toKString()
    if (home.isNullOrEmpty()) throw SandboxFailure("the password entry for uid ${getuid()} has no home directory")
    return home
}

private fun userTempDirectory(): String = memScoped {
    val buffer = allocArray<ByteVar>(PATH_BUFFER)
    val needed = confstr(_CS_DARWIN_USER_TEMP_DIR, buffer, PATH_BUFFER.convert()).toLong()
    if (needed <= 0L || needed > PATH_BUFFER) throw SandboxFailure("confstr(_CS_DARWIN_USER_TEMP_DIR) failed or does not fit $PATH_BUFFER bytes")
    buffer.toKString()
}

private fun resolved(path: String): String {
    if (!path.startsWith("/")) throw SandboxFailure("not an absolute path: $path")
    val real = realpath(path, null)
    if (real == null) {
        val code = errno
        throw SandboxFailure("realpath $path: ${strerror(code)?.toKString() ?: "errno $code"}")
    }
    try {
        return real.toKString()
    } finally {
        free(real)
    }
}
