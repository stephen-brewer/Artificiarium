package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class InitializeJourneyTest {
    @Test
    fun initializeReachesTheAgentAndItsAnswerComesBack() = journey {
        startDaemon()
        val editor = startClient("acp")

        editor.send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":1}}""")

        val answer = Json.parseToJsonElement(editor.line()).jsonObject
        assertEquals(JsonPrimitive(1), answer["id"])
        assertEquals(JsonPrimitive(1), answer.getValue("result").jsonObject["protocolVersion"])
    }
}
