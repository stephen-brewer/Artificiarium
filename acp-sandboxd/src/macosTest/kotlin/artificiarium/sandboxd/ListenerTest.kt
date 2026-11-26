package artificiarium.sandboxd

import kotlinx.cinterop.alloc
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.posix.O_CREAT
import platform.posix.O_WRONLY
import platform.posix.close
import platform.posix.getenv
import platform.posix.mkdtemp
import platform.posix.open
import platform.posix.rmdir
import platform.posix.stat
import platform.posix.umask
import platform.posix.unlink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ListenerTest {
    private fun octal(text: String): Int = text.toInt(8)

    private fun modeOf(path: String): Int = memScoped {
        val info = alloc<stat>()
        check(stat(path, info.ptr) == 0) { "cannot stat $path" }
        info.st_mode.toInt()
    }

    private fun inOwnDirectory(test: (socketPath: String) -> Unit) {
        val base = (getenv("TMPDIR")?.toKString() ?: "/tmp").trimEnd('/')
        val directory = memScoped { mkdtemp("$base/acp-listener-XXXXXX".cstr.getPointer(this))?.toKString() }
            ?: error("mkdtemp failed under $base")
        val socketPath = "$directory/s"
        try {
            test(socketPath)
        } finally {
            unlink(socketPath)
            rmdir(directory)
        }
    }

    @Test
    fun theSocketFileCanBeReadAndWrittenByItsOwnerOnly() = inOwnDirectory { path ->
        val fd = listenOnPath(path)
        try {
            assertEquals(octal("600"), modeOf(path) and octal("777"))
        } finally {
            close(fd)
        }
    }

    @Test
    fun theUmaskOfTheProcessIsLeftAsItWas() = inOwnDirectory { path ->
        val before = umask(octal("027").toUShort())
        try {
            close(listenOnPath(path))
            val after = umask(before)
            assertEquals(octal("027"), after.toInt())
        } finally {
            umask(before)
        }
    }

    @Test
    fun aSocketFileLeftBehindIsReplaced() = inOwnDirectory { path ->
        close(listenOnPath(path))
        val fd = listenOnPath(path)
        try {
            assertEquals(octal("140000"), modeOf(path) and octal("170000"))
        } finally {
            close(fd)
        }
    }

    @Test
    fun aFileAtThePathThatIsNotASocketIsAnError() = inOwnDirectory { path ->
        close(open(path, O_CREAT or O_WRONLY, octal("600")))
        assertFailsWith<ListenerException> { listenOnPath(path) }
    }

    @Test
    fun aFileAtThePathThatIsNotASocketIsLeftInPlace() = inOwnDirectory { path ->
        close(open(path, O_CREAT or O_WRONLY, octal("600")))
        runCatching { listenOnPath(path) }
        assertEquals(octal("100000"), modeOf(path) and octal("170000"))
    }

    @Test
    fun aPathTooLongForASocketAddressIsAnError() {
        assertFailsWith<ListenerException> { listenOnPath("/" + "a".repeat(103)) }
    }

    @Test
    fun aPathWithANulCharacterIsAnError() {
        assertFailsWith<ListenerException> { listenOnPath("/t/so\u0000cket") }
    }
}
