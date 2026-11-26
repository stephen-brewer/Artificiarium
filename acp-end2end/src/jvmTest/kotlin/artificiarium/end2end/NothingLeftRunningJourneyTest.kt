package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals

class NothingLeftRunningJourneyTest {
    @Test
    fun whenTheEditorClosesItsEndTheClientTheSessionAndTheAgentAllEnd() = journey {
        val daemon = startDaemon()
        val editor = startClient("acp")
        editor.send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":1}}""")
        editor.line()
        val sessionAndAgent = daemon.descendants()
        assertEquals(2, sessionAndAgent.size)

        editor.closeInput()

        assertEquals(0, editor.exitCode())
        waitUntilGone(sessionAndAgent)
    }
}
