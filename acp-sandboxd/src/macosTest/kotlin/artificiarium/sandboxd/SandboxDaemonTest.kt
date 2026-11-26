package artificiarium.sandboxd

import com.github.ajalt.clikt.core.PrintHelpMessage
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.parse
import kotlin.test.Test
import kotlin.test.assertFailsWith

class SandboxDaemonTest {
    @Test
    fun anUnknownArgumentIsAUsageError() {
        assertFailsWith<UsageError> { SandboxDaemon().parse(arrayOf("--nonsense")) }
    }

    @Test
    fun aFlagGivenTwiceIsAUsageError() {
        assertFailsWith<UsageError> { SandboxDaemon().parse(arrayOf("--socket", "a", "--socket", "b")) }
    }

    @Test
    fun anEmptyPathIsAUsageError() {
        assertFailsWith<UsageError> { SandboxDaemon().parse(arrayOf("--socket", "")) }
    }

    @Test
    fun helpIsTheHelpPage() {
        assertFailsWith<PrintHelpMessage> { SandboxDaemon().parse(arrayOf("--help")) }
    }
}
