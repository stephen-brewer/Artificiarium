package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class DaemonStoppedJourneyTest {
    @Test
    fun aSessionThatIsRunningCarriesOnAfterTheDaemonIsStopped() = journey {
        val daemon = startDaemon()
        val editor = startClient("acp")
        editor.send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":1}}""")
        editor.line()

        daemon.stop()
        editor.send("""{"jsonrpc":"2.0","id":2,"method":"initialize","params":{"protocolVersion":1}}""")

        assertEquals(JsonPrimitive(2), Json.parseToJsonElement(editor.line()).jsonObject["id"])
    }
}
