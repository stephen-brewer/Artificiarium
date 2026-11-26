package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals

class SessionMissingJourneyTest {
    @Test
    fun whenTheSessionExecutableInTheConfigDoesNotExistTheClientExitsWithTheDaemonsRefusal() = journey {
        startDaemon(configWith(sessionPath = file("no-such-session").toString()))
        val editor = startClient("acp")

        assertEquals(100, editor.exitCode())
        assertEquals("", editor.output())
    }
}
