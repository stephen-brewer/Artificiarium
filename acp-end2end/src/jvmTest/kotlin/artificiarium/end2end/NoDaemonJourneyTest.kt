package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NoDaemonJourneyTest {
    @Test
    fun withoutADaemonTheClientSaysSoAndExitsWithAFailure() = journey {
        val editor = startClient("acp")

        assertEquals(1, editor.exitCode())
        assertTrue(editor.errors().isNotBlank(), "the client wrote nothing to stderr")
        assertEquals("", editor.output())
    }
}
