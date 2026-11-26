package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals

class AgentEndsJourneyTest {
    @Test
    fun whenTheAgentEndsTheClientExitsWhileTheEditorStillHasItsEndOpen() = journey {
        startDaemon()
        val editor = startClient("exit", "0")

        assertEquals(0, editor.exitCode())
        assertEquals("", editor.output())
    }
}
