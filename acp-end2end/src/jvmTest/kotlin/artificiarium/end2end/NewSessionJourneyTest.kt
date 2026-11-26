package artificiarium.end2end

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class NewSessionJourneyTest {
    @Test
    fun aDirectoryUnderTheClientsWorkingDirectoryReachesTheAgentUnderItsProjectDirectory() = journey {
        startDaemon()
        val editor = startClient("acp")
        val source = sourceDir.toString()

        editor.send(
            """{"jsonrpc":"2.0","id":1,"method":"session/new","params":""" +
                """{"cwd":${JsonPrimitive("$source/some/project")},"mcpServers":[]}}""",
        )

        val answer = Json.parseToJsonElement(editor.line()).jsonObject
        val received = answer.getValue("result").jsonObject.getValue("_meta").jsonObject["cwd"]
        val hash = MessageDigest.getInstance("SHA-256").digest(source.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(12)
        assertEquals(JsonPrimitive("$projectsRoot/${sourceDir.fileName}-$hash/some/project"), received)
    }
}
