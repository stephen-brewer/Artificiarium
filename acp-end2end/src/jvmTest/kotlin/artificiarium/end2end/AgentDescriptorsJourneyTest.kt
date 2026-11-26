package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class AgentDescriptorsJourneyTest {
    @Test
    fun theAgentIsStartedWithOnlyItsThreeStandardDescriptorsOpen() = journey {
        startDaemon()
        val editor = startClient("acp", "--open-descriptors")

        editor.send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":1}}""")

        val result = Json.parseToJsonElement(editor.line()).jsonObject.getValue("result").jsonObject
        assertEquals(
            JsonArray(listOf(JsonPrimitive(0), JsonPrimitive(1), JsonPrimitive(2))),
            result.getValue("_meta").jsonObject["openDescriptors"],
        )
    }
}
