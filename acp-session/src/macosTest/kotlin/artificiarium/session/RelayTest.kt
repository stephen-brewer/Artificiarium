package artificiarium.session

import artificiarium.shared.io.FdSink
import artificiarium.shared.io.FdSource
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.Buffer
import kotlinx.io.buffered
import kotlinx.io.readByteArray
import platform.posix.close
import platform.posix.pipe
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class RelayTest {
    private class Pipe(val readEnd: Int, val writeEnd: Int)

    private fun openPipe(): Pipe = memScoped {
        val ends = allocArray<IntVar>(2)
        check(pipe(ends) == 0) { "pipe failed" }
        Pipe(ends[0], ends[1])
    }

    private fun writeAndClose(fd: Int, bytes: ByteArray) {
        val sink = FdSink(fd)
        try {
            val buffer = Buffer()
            buffer.write(bytes)
            sink.write(buffer, buffer.size)
        } finally {
            sink.close()
        }
    }

    private fun readToEnd(fd: Int): ByteArray = FdSource(fd).buffered().use { it.readByteArray() }

    private class Relayed(val toAgent: ByteArray, val toClient: ByteArray, val errorLines: List<String>)

    private fun relay(
        fromClient: ByteArray = ByteArray(0),
        fromAgent: ByteArray = ByteArray(0),
        agentErrors: String = "",
        errorLines: Int = 0,
    ): Relayed = runBlocking {
        val clientIn = openPipe()
        val clientOut = openPipe()
        val agentIn = openPipe()
        val agentOut = openPipe()
        val agentErr = openPipe()
        val lines = Channel<String>(Channel.UNLIMITED)
        val inputs = listOf(FdSource(clientIn.readEnd), FdSource(agentOut.readEnd), FdSource(agentErr.readEnd))

        launch(Dispatchers.IO) { writeAndClose(clientIn.writeEnd, fromClient) }
        launch(Dispatchers.IO) { writeAndClose(agentOut.writeEnd, fromAgent) }
        launch(Dispatchers.IO) { writeAndClose(agentErr.writeEnd, agentErrors.encodeToByteArray()) }
        val toAgent = async(Dispatchers.IO) { readToEnd(agentIn.readEnd) }
        val toClient = async(Dispatchers.IO) { readToEnd(clientOut.readEnd) }
        launch(Dispatchers.IO) {
            runRelay(
                clientIn = inputs[0],
                clientOut = FdSink(clientOut.writeEnd),
                agentIn = FdSink(agentIn.writeEnd),
                agentOut = inputs[1],
                agentErr = inputs[2],
                onAgentErrorLine = { lines.trySend(it) },
                onProblem = {},
            )
        }
        val relayed = withTimeout(20.seconds) { Relayed(toAgent.await(), toClient.await(), List(errorLines) { lines.receive() }) }
        inputs.forEach { it.close() }
        relayed
    }

    private class Cut(val problem: String, val arrived: ByteArray)

    private fun relayWithAReaderGone(fromClient: String, fromAgent: String, clientGone: Boolean): Cut {
        val clientIn = openPipe()
        val clientOut = openPipe()
        val agentIn = openPipe()
        val agentOut = openPipe()
        val agentErr = openPipe()
        val problems = Channel<String>(Channel.UNLIMITED)
        val gone = if (clientGone) clientOut else agentIn
        val stayed = if (clientGone) agentIn else clientOut
        check(close(gone.readEnd) == 0) { "close failed" }
        writeAndClose(clientIn.writeEnd, fromClient.encodeToByteArray())
        writeAndClose(agentOut.writeEnd, fromAgent.encodeToByteArray())
        writeAndClose(agentErr.writeEnd, ByteArray(0))
        val inputs = listOf(FdSource(clientIn.readEnd), FdSource(agentOut.readEnd), FdSource(agentErr.readEnd))

        runRelay(
            clientIn = inputs[0],
            clientOut = FdSink(clientOut.writeEnd),
            agentIn = FdSink(agentIn.writeEnd),
            agentOut = inputs[1],
            agentErr = inputs[2],
            onAgentErrorLine = {},
            onProblem = { problems.trySend(it) },
        )
        val problem = runBlocking { withTimeout(20.seconds) { problems.receive() } }
        val arrived = readToEnd(stayed.readEnd)
        inputs.forEach { it.close() }
        return Cut(problem, arrived)
    }

    private val megabyte = ByteArray(1 shl 20) { (it % 251).toByte() }

    @Test
    fun whatTheClientSendsReachesTheAgent() {
        assertEquals("to the agent", relay(fromClient = "to the agent".encodeToByteArray()).toAgent.decodeToString())
    }

    @Test
    fun whatTheAgentWritesReachesTheClient() {
        assertEquals("to the client", relay(fromAgent = "to the client".encodeToByteArray()).toClient.decodeToString())
    }

    @Test
    fun whenTheClientsInputEndsTheAgentsInputEnds() {
        assertEquals(0, relay().toAgent.size)
    }

    @Test
    fun theAgentsErrorOutputIsHandedOverLineByLine() {
        assertEquals(listOf("first", "second"), relay(agentErrors = "first\nsecond\n", errorLines = 2).errorLines)
    }

    @Test
    fun theAgentsErrorOutputIsKeptOffTheClientsConnection() {
        val relayed = relay(fromAgent = "output".encodeToByteArray(), agentErrors = "an error\n", errorLines = 1)
        assertEquals("output", relayed.toClient.decodeToString())
    }

    @Test
    fun aMegabyteFromTheAgentReachesTheClientWhole() {
        assertContentEquals(megabyte, relay(fromAgent = megabyte).toClient)
    }

    @Test
    fun aMegabyteFromTheClientReachesTheAgentWhole() {
        assertContentEquals(megabyte, relay(fromClient = megabyte).toAgent)
    }

    @Test
    fun whenTheClientHasGoneAndTheAgentStillWritesTheRelayReturnsAndReportsIt() {
        val cut = relayWithAReaderGone(fromClient = "", fromAgent = "output", clientGone = true)
        assertTrue(cut.problem.startsWith("agent to client stopped:"), cut.problem)
    }

    @Test
    fun whenTheAgentHasClosedItsInputTheLoopFromTheClientStopsAloneAndTheAgentsOutputStillArrives() {
        val cut = relayWithAReaderGone(fromClient = "request", fromAgent = "answer", clientGone = false)
        assertTrue(cut.problem.startsWith("client to agent stopped:"), cut.problem)
        assertEquals("answer", cut.arrived.decodeToString())
    }
}
