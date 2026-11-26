package artificiarium.sandboxd

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.usePinned
import platform.posix.AF_UNIX
import platform.posix.F_SETFL
import platform.posix.O_NONBLOCK
import platform.posix.SOCK_STREAM
import platform.posix.close
import platform.posix.fcntl
import platform.posix.read
import platform.posix.socketpair
import platform.posix.write
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class RequestReaderTest {
    private class Sockets(val daemonEnd: Int, val clientEnd: Int) {
        private var clientOpen = true

        fun send(text: String) {
            val bytes = text.encodeToByteArray()
            val written = bytes.usePinned { write(clientEnd, it.addressOf(0), bytes.size.convert()) }
            check(written == bytes.size.toLong()) { "short write" }
        }

        fun clientLeaves() {
            close(clientEnd)
            clientOpen = false
        }

        fun waiting(): String {
            val bytes = ByteArray(64)
            val count = bytes.usePinned { read(daemonEnd, it.addressOf(0), bytes.size.convert()) }
            return if (count <= 0) "" else bytes.decodeToString(0, count.toInt())
        }

        fun closeAll() {
            close(daemonEnd)
            if (clientOpen) close(clientEnd)
        }
    }

    private fun withSockets(test: Sockets.() -> Unit) {
        val sockets = memScoped {
            val fds = allocArray<IntVar>(2)
            check(socketpair(AF_UNIX, SOCK_STREAM, 0, fds) == 0) { "socketpair failed" }
            Sockets(fds[0], fds[1])
        }
        check(fcntl(sockets.daemonEnd, F_SETFL, O_NONBLOCK) == 0) { "fcntl failed" }
        try {
            sockets.test()
        } finally {
            sockets.closeAll()
        }
    }

    @Test
    fun aWholeLineIsCompleteAndComesWithoutItsNewline() = withSockets {
        send("[\"/t/agent\"]\n")
        assertEquals("[\"/t/agent\"]", assertIs<RequestProgress.Complete>(RequestReader().poll(daemonEnd)).line)
    }

    @Test
    fun beforeAnyByteArrivesTheLineIsIncomplete() = withSockets {
        assertIs<RequestProgress.Incomplete>(RequestReader().poll(daemonEnd))
    }

    @Test
    fun aLineWithoutItsNewlineYetIsIncomplete() = withSockets {
        send("[\"/t/ag")
        assertIs<RequestProgress.Incomplete>(RequestReader().poll(daemonEnd))
    }

    @Test
    fun aLineThatArrivesInTwoWritesIsCompleteAfterTheSecond() = withSockets {
        val reader = RequestReader()
        send("[\"/t/ag")
        reader.poll(daemonEnd)
        send("ent\"]\n")
        assertEquals("[\"/t/agent\"]", assertIs<RequestProgress.Complete>(reader.poll(daemonEnd)).line)
    }

    @Test
    fun bytesThatFollowTheNewlineInTheSameWriteAreLeftInTheSocket() = withSockets {
        send("[\"/t/agent\"]\nfor the agent")
        RequestReader().poll(daemonEnd)
        assertEquals("for the agent", waiting())
    }

    @Test
    fun aClientThatLeavesBeforeTheNewlineIsClosed() = withSockets {
        send("[\"/t/ag")
        clientLeaves()
        assertIs<RequestProgress.Closed>(RequestReader().poll(daemonEnd))
    }

    @Test
    fun aClientThatLeavesWithoutSendingAnythingIsClosed() = withSockets {
        clientLeaves()
        assertIs<RequestProgress.Closed>(RequestReader().poll(daemonEnd))
    }

    @Test
    fun aLineOfExactlyTheLimitWithItsNewlineIsComplete() = withSockets {
        send("1234567\n")
        assertEquals("1234567", assertIs<RequestProgress.Complete>(RequestReader(maxBytes = 8).poll(daemonEnd)).line)
    }

    @Test
    fun aLineOneByteLongerThanTheLimitIsTooLong() = withSockets {
        send("12345678\n")
        assertIs<RequestProgress.TooLong>(RequestReader(maxBytes = 8).poll(daemonEnd))
    }
}
