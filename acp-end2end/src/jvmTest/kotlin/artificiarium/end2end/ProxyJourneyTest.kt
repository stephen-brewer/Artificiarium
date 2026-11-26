package artificiarium.end2end

import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class ProxyJourneyTest {
    @Test
    fun theAgentsEnvironmentPointsAtTheDaemonsProxy() = journey {
        startDaemon()
        val editor = startClient("acp", "HTTPS_PROXY")

        editor.send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":1}}""")

        val result = Json.parseToJsonElement(editor.line()).jsonObject.getValue("result").jsonObject
        val environment = result.getValue("_meta").jsonObject.getValue("environment").jsonObject
        assertEquals(JsonPrimitive("http://127.0.0.1:$proxyPort"), environment["HTTPS_PROXY"])
    }

    @Test
    fun theProxyRefusesAHostThatIsNotAllowed() = journey {
        startDaemon()

        Socket("127.0.0.1", proxyPort).use { connection ->
            connection.soTimeout = 10_000
            connection.getOutputStream().write("CONNECT example.com:443 HTTP/1.1\r\nHost: example.com:443\r\n\r\n".toByteArray())
            connection.getOutputStream().flush()
            val statusLine = connection.getInputStream().bufferedReader().readLine()

            assertEquals("403", statusLine.split(" ")[1])
        }
    }
}
