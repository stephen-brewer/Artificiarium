package artificiarium.sandboxd.proxy

import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.InetSocketAddress
import io.ktor.network.sockets.ServerSocket
import io.ktor.network.sockets.Socket
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.openReadChannel
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readLineStrict
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class ProxyServerTest {
    private class Connection(socket: Socket) {
        private val input: ByteReadChannel = socket.openReadChannel()
        private val output: ByteWriteChannel = socket.openWriteChannel(autoFlush = true)
        private val socket = socket

        suspend fun send(text: String) = output.writeStringUtf8(text)

        suspend fun line(): String? = input.readLineStrict(8192)

        suspend fun status(): String? = line()?.split(" ")?.getOrNull(1)

        suspend fun skipHead() {
            while (true) if (line().isNullOrEmpty()) return
        }

        fun close() = socket.close()
    }

    private class World(
        private val selector: SelectorManager,
        private val proxyPort: Int,
        private val target: ServerSocket,
        val dialled: List<Pair<String, Int>>,
    ) {
        suspend fun client(): Connection = Connection(aSocket(selector).tcp().connect("127.0.0.1", proxyPort))

        suspend fun targetSide(): Connection = Connection(target.accept())

        suspend fun tunnelled(): Connection {
            val client = client()
            client.send(CONNECT_ALLOWED)
            client.skipHead()
            return client
        }
    }

    private fun withProxy(targetCanBeReached: Boolean = true, test: suspend World.() -> Unit) = runBlocking {
        val selector = SelectorManager(Dispatchers.IO)
        val target = aSocket(selector).tcp().bind("127.0.0.1", 0)
        val targetPort = (target.localAddress as InetSocketAddress).port
        val dialled = mutableListOf<Pair<String, Int>>()
        val proxy = startProxyOn(port = 0, allowedHosts = listOf("api.example.com"), log = {}) { dialSelector, host, port ->
            dialled += host to port
            if (!targetCanBeReached) throw IOException("unreachable in this test")
            aSocket(dialSelector).tcp().connect("127.0.0.1", targetPort)
        }
        try {
            withTimeout(20.seconds) { World(selector, proxy.port, target, dialled).test() }
        } finally {
            proxy.close()
            target.close()
            selector.close()
        }
    }

    @Test
    fun aConnectToAnAllowedHostIsAnswered200() = withProxy {
        val client = client()
        client.send(CONNECT_ALLOWED)
        assertEquals("200", client.status())
    }

    @Test
    fun theProxyConnectsToTheHostAndPortOfTheRequest() = withProxy {
        tunnelled()
        assertEquals(listOf("api.example.com" to 443), dialled)
    }

    @Test
    fun whatTheClientSendsThroughTheTunnelReachesTheTarget() = withProxy {
        val client = tunnelled()
        client.send("to the target\n")
        assertEquals("to the target", targetSide().line())
    }

    @Test
    fun whatTheTargetSendsThroughTheTunnelReachesTheClient() = withProxy {
        val client = tunnelled()
        targetSide().send("to the client\n")
        assertEquals("to the client", client.line())
    }

    @Test
    fun whenTheClientClosesTheTargetsConnectionEnds() = withProxy {
        val client = tunnelled()
        val target = targetSide()
        client.close()
        assertNull(target.line())
    }

    @Test
    fun whenTheTargetClosesTheClientsConnectionEnds() = withProxy {
        val client = tunnelled()
        targetSide().close()
        assertNull(client.line())
    }

    @Test
    fun aConnectToAHostThatIsNotAllowedIsAnswered403() = withProxy {
        val client = client()
        client.send("CONNECT other.example.com:443 HTTP/1.1\r\nHost: other.example.com:443\r\n\r\n")
        assertEquals("403", client.status())
    }

    @Test
    fun aHostThatIsNotAllowedIsNeverConnectedTo() = withProxy {
        val client = client()
        client.send("CONNECT other.example.com:443 HTTP/1.1\r\nHost: other.example.com:443\r\n\r\n")
        client.status()
        assertEquals(emptyList(), dialled)
    }

    @Test
    fun aMethodOtherThanConnectIsAnswered403() = withProxy {
        val client = client()
        client.send("GET http://api.example.com/ HTTP/1.1\r\nHost: api.example.com\r\n\r\n")
        assertEquals("403", client.status())
    }

    @Test
    fun aFirstLineThatIsNotAnHttpRequestIsAnswered400() = withProxy {
        val client = client()
        client.send("hello there\r\n\r\n")
        assertEquals("400", client.status())
    }

    @Test
    fun aHeaderLineLongerThanTheLimitIsAnswered431() = withProxy {
        val client = client()
        client.send("CONNECT api.example.com:443 HTTP/1.1\r\nX-Padding: " + "a".repeat(5000) + "\r\n\r\n")
        assertEquals("431", client.status())
    }

    @Test
    fun anAllowedTargetThatCannotBeReachedIsAnswered502() = withProxy(targetCanBeReached = false) {
        val client = client()
        client.send(CONNECT_ALLOWED)
        assertEquals("502", client.status())
    }

    private companion object {
        const val CONNECT_ALLOWED = "CONNECT api.example.com:443 HTTP/1.1\r\nHost: api.example.com:443\r\n\r\n"
    }
}
