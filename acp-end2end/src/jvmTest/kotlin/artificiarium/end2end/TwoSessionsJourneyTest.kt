package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class TwoSessionsJourneyTest {
    @Test
    fun twoEditorsAtOnceEachGetTheAnswerToTheirOwnRequest() = journey {
        startDaemon()
        val first = startClient("acp")
        val second = startClient("acp")

        first.send(newSession(id = 1, directory = "/t/first"))
        second.send(newSession(id = 2, directory = "/t/second"))

        assertEquals(JsonPrimitive("/t/second"), directoryIn(second.line()))
        assertEquals(JsonPrimitive("/t/first"), directoryIn(first.line()))
    }

    private fun newSession(id: Int, directory: String) =
        """{"jsonrpc":"2.0","id":$id,"method":"session/new","params":{"cwd":"$directory","mcpServers":[]}}"""

    private fun directoryIn(line: String) =
        Json.parseToJsonElement(line).jsonObject.getValue("result").jsonObject.getValue("_meta").jsonObject["cwd"]
}
