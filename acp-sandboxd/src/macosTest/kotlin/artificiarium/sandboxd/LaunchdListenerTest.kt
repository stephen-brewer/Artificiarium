package artificiarium.sandboxd

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import platform.posix.F_GETFD
import platform.posix.fcntl
import platform.posix.pipe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LaunchdListenerTest {
    private val underLaunchd = Options(socketPath = null, configPath = null)

    @Test
    fun launchdIsAskedForTheSocketsNamedListener() {
        val asked = mutableListOf<String>()
        acquireListener(underLaunchd, log = {}) { name ->
            asked += name
            LaunchdSockets.Handed(listOf(57))
        }
        assertEquals(listOf("Listener"), asked)
    }

    @Test
    fun theOneDescriptorLaunchdHandsOverIsTheListeningSocket() {
        assertEquals(57, acquireListener(underLaunchd, log = {}) { LaunchdSockets.Handed(listOf(57)) })
    }

    @Test
    fun aRefusalFromLaunchdIsAnErrorThatCarriesItsCode() {
        val failure = assertFailsWith<ListenerException> { acquireListener(underLaunchd, log = {}) { LaunchdSockets.Refused(3) } }
        assertEquals(3, failure.code)
    }

    @Test
    fun noDescriptorFromLaunchdIsAnError() {
        assertFailsWith<ListenerException> { acquireListener(underLaunchd, log = {}) { LaunchdSockets.Handed(emptyList()) } }
    }

    @Test
    fun twoDescriptorsFromLaunchdAreAnError() {
        val (first, second) = twoDescriptors()
        assertFailsWith<ListenerException> { acquireListener(underLaunchd, log = {}) { LaunchdSockets.Handed(listOf(first, second)) } }
    }

    @Test
    fun descriptorsTheDaemonWillNotUseAreClosed() {
        val (first, second) = twoDescriptors()
        runCatching { acquireListener(underLaunchd, log = {}) { LaunchdSockets.Handed(listOf(first, second)) } }
        assertEquals(listOf(-1, -1), listOf(fcntl(first, F_GETFD), fcntl(second, F_GETFD)))
    }

    private fun twoDescriptors(): Pair<Int, Int> = memScoped {
        val ends = allocArray<IntVar>(2)
        check(pipe(ends) == 0) { "pipe failed" }
        ends[0] to ends[1]
    }
}
