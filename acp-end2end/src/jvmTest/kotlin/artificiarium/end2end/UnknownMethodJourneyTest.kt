package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class UnknownMethodJourneyTest {
    @Test
    fun aRequestWithAMethodTheClientDoesNotKnowIsAnsweredByTheClientItself() = journey {
        startDaemon()
        val editor = startClient("acp")

        editor.send("""{"jsonrpc":"2.0","id":7,"method":"no/such-method","params":{}}""")

        val answer = Json.parseToJsonElement(editor.line()).jsonObject
        assertEquals(JsonPrimitive(7), answer["id"])
        assertEquals(JsonPrimitive(-32601), answer.getValue("error").jsonObject["code"])
    }
}
