package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CallerNotAllowedJourneyTest {
    @Test
    fun aCallerTheDaemonDoesNotAllowGetsNoAgentAndTheClientExitsWithAFailure() = journey {
        startDaemon(configWith(allowedGroup = "acp-e2e-no-such-group"))
        val editor = startClient("acp")

        assertEquals(1, editor.exitCode())
        assertTrue(editor.errors().isNotBlank(), "the client wrote nothing to stderr")
        assertEquals("", editor.output())
    }
}
