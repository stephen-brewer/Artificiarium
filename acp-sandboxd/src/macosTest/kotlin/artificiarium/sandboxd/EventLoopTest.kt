package artificiarium.sandboxd

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.AF_UNIX
import platform.posix.F_GETFD
import platform.posix.F_SETFL
import platform.posix.O_NONBLOCK
import platform.posix.SOCK_STREAM
import platform.posix.close
import platform.posix.dup
import platform.posix.fcntl
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.mkdtemp
import platform.posix.read
import platform.posix.rmdir
import platform.posix.socketpair
import platform.posix.unlink
import platform.posix.write
import kotlin.test.Test
import kotlin.test.assertEquals

class EventLoopTest {
    private class Start(val command: String, val args: List<String>, val env: Map<String, String>, val suspended: Boolean)

    private class World(
        private val loop: EventLoop,
        val starts: List<Start>,
        val keptBySession: List<Int>,
    ) {
        private val clients = mutableListOf<Int>()

        val waitingConnections: Int get() = loop.connectionCount

        fun connect(): Int {
            val (daemonEnd, clientEnd) = memScoped {
                val fds = allocArray<IntVar>(2)
                check(socketpair(AF_UNIX, SOCK_STREAM, 0, fds) == 0) { "socketpair failed" }
                fds[0] to fds[1]
            }
            check(fcntl(clientEnd, F_SETFL, O_NONBLOCK) == 0) { "fcntl failed" }
            clients += clientEnd
            loop.adopt(daemonEnd)
            return clientEnd
        }

        fun send(client: Int, text: String) {
            val bytes = text.encodeToByteArray()
            val written = bytes.usePinned { write(client, it.addressOf(0), bytes.size.convert()) }
            check(written == bytes.size.toLong()) { "short write" }
            settle()
        }

        fun leave(client: Int) {
            close(client)
            clients -= client
            settle()
        }

        fun shutDown() {
            loop.shutdown()
            settle()
        }

        fun settle() {
            while (loop.runOnce(20) > 0) Unit
        }

        fun received(client: Int): String = readAll(client)

        fun readAll(fd: Int): String {
            val text = StringBuilder()
            val bytes = ByteArray(256)
            while (true) {
                val count = bytes.usePinned { read(fd, it.addressOf(0), bytes.size.convert()) }
                if (count > 0) text.append(bytes.decodeToString(0, count.toInt()))
                if (count == 0L) return text.append("<closed>").toString()
                if (count < 0) return text.toString()
            }
        }

        fun readOnce(fd: Int): String {
            val bytes = ByteArray(256)
            val count = bytes.usePinned { read(fd, it.addressOf(0), bytes.size.convert()) }
            return if (count <= 0) "" else bytes.decodeToString(0, count.toInt())
        }

        fun closeClients() {
            clients.forEach { close(it) }
            clients.clear()
        }
    }

    private fun openDescriptors(): Int = (0 until 256).count { fcntl(it, F_GETFD) != -1 }

    private fun withLoop(
        callerIsMember: Boolean = true,
        sessionVersion: EmbeddedVersion = EmbeddedVersion.Found("1.2.3"),
        startResult: () -> SocketSpawn = { SocketSpawn.Started(getpid()) },
        sessionKeepsTheSocket: Boolean = false,
        test: World.() -> Unit,
    ) {
        val base = (getenv("TMPDIR")?.toKString() ?: "/tmp").trimEnd('/')
        val directory = memScoped { mkdtemp("$base/acp-loop-XXXXXX".cstr.getPointer(this))?.toKString() }
            ?: error("mkdtemp failed under $base")
        val socketPath = "$directory/s"
        val listenFd = listenOnPath(socketPath)
        val starts = mutableListOf<Start>()
        val kept = mutableListOf<Int>()
        val loop = EventLoop(
            listenFd = listenFd,
            config = Config(
                allowedGroup = "agents",
                acpSessionPath = "/t/acp-session",
                projectsRoot = "/t/projects",
                env = mapOf("LANG" to "C"),
                allowedSites = emptyList(),
                proxyPort = 8080,
            ),
            gate = CallerGate("agents", groupLookup = { 700u }, membership = { _, _ -> callerIsMember }),
            version = "1.2.3",
            sessionVersion = { sessionVersion },
            startSession = { socketFd, command, args, env, suspended ->
                starts += Start(command, args, env, suspended)
                if (sessionKeepsTheSocket) kept += dup(socketFd)
                startResult()
            },
            log = {},
        )
        val world = World(loop, starts, kept)
        try {
            world.test()
        } finally {
            world.closeClients()
            kept.forEach { close(it) }
            loop.close()
            close(listenFd)
            unlink(socketPath)
            rmdir(directory)
        }
    }

    private val start = "{\"command\":[\"/t/agent\",\"serve\"],\"sourceDir\":\"/w/app\"}\n"

    private val request = "1.2.3\n$start"

    private val source = (parseSourceDir("/w/app") as ParsedSourceDir.Valid).source

    private val accepted = "0\n{\"agentRoot\":\"${agentRoot("/t/projects", source)}\"}\n<closed>"

    @Test
    fun aRequestWithTheDaemonsVersionIsAnsweredWithZeroAndTheAgentRoot() = withLoop {
        val client = connect()
        send(client, request)
        assertEquals(accepted, received(client))
    }

    @Test
    fun theSessionExecutableIsStartedWithTheAgentCommandAndItsArguments() = withLoop {
        send(connect(), request)
        assertEquals(listOf("/t/acp-session" to listOf("/t/agent", "--", "serve")), starts.map { it.command to it.args })
    }

    @Test
    fun theSessionGetsTheEnvironmentOfTheConfig() = withLoop {
        send(connect(), request)
        assertEquals(listOf(mapOf("LANG" to "C")), starts.map { it.env })
    }

    @Test
    fun theSessionIsStartedSuspended() = withLoop {
        send(connect(), request)
        assertEquals(listOf(true), starts.map { it.suspended })
    }

    @Test
    fun onceItHasAnsweredTheLoopHoldsTheConnectionNoLonger() = withLoop {
        send(connect(), request)
        assertEquals(0, waitingConnections)
    }

    @Test
    fun theVersionAndTheCommandMayArriveInSeparateWrites() = withLoop {
        val client = connect()
        send(client, "1.2.3\n")
        send(client, start)
        assertEquals(accepted, received(client))
    }

    @Test
    fun nothingIsStartedBeforeTheCommandLineIsComplete() = withLoop {
        send(connect(), "1.2.3\n{\"command\":[\"/t/ag")
        assertEquals(0, starts.size)
    }

    @Test
    fun bytesThatFollowTheRequestInTheSameWriteAreLeftForTheSession() = withLoop(sessionKeepsTheSocket = true) {
        send(connect(), request + "for the agent")
        assertEquals("for the agent", readOnce(keptBySession.single()))
    }

    @Test
    fun aClientWithAnotherVersionIsRefusedWithEproto() = withLoop {
        val client = connect()
        send(client, "9.9.9\n$start")
        assertEquals("100\n<closed>", received(client))
    }

    @Test
    fun aClientWithAnotherVersionStartsNothing() = withLoop {
        send(connect(), "9.9.9\n$start")
        assertEquals(0, starts.size)
    }

    @Test
    fun aSessionExecutableWithAnotherVersionIsRefusedWithEproto() = withLoop(sessionVersion = EmbeddedVersion.Found("9.9.9")) {
        val client = connect()
        send(client, request)
        assertEquals("100\n<closed>", received(client))
    }

    @Test
    fun aSessionExecutableWithAnotherVersionIsNotStarted() = withLoop(sessionVersion = EmbeddedVersion.Found("9.9.9")) {
        send(connect(), request)
        assertEquals(0, starts.size)
    }

    @Test
    fun aSessionExecutableWhoseVersionCannotBeReadIsRefusedWithEproto() =
        withLoop(sessionVersion = EmbeddedVersion.Missing("unreadable in this test")) {
            val client = connect()
            send(client, request)
            assertEquals("100\n<closed>", received(client))
        }

    @Test
    fun aCommandThatIsNotAnAbsolutePathIsRefusedWithEinval() = withLoop {
        val client = connect()
        send(client, "1.2.3\n{\"command\":[\"agent\"],\"sourceDir\":\"/w/app\"}\n")
        assertEquals("22\n<closed>", received(client))
    }

    @Test
    fun aSourceDirThatIsNotAnAbsolutePathIsRefusedWithEinval() = withLoop {
        val client = connect()
        send(client, "1.2.3\n{\"command\":[\"/t/agent\"],\"sourceDir\":\"w/app\"}\n")
        assertEquals("22\n<closed>", received(client))
    }

    @Test
    fun aVersionLineLongerThanItsLimitIsRefusedWithEinval() = withLoop {
        val client = connect()
        send(client, "1".repeat(129))
        assertEquals("22\n<closed>", received(client))
    }

    @Test
    fun aSessionThatCannotBeStartedIsAnsweredWithTheErrnoOfTheAttempt() =
        withLoop(startResult = { SocketSpawn.Failed(13, "refused by this test") }) {
            val client = connect()
            send(client, request)
            assertEquals("13\n<closed>", received(client))
        }

    @Test
    fun aCallerTheGateDoesNotAllowIsClosedWithoutAnAnswer() = withLoop(callerIsMember = false) {
        val client = connect()
        settle()
        assertEquals("<closed>", received(client))
    }

    @Test
    fun aClientThatLeavesBeforeItsRequestIsCompleteIsForgotten() = withLoop {
        val client = connect()
        send(client, "1.2.3\n[\"/t/ag")
        leave(client)
        assertEquals(0, waitingConnections)
    }

    @Test
    fun twoClientsAreAnsweredIndependently() = withLoop {
        val first = connect()
        val second = connect()
        send(first, "9.9.9\n")
        send(second, request)
        assertEquals("100\n<closed>" to accepted, received(first) to received(second))
    }

    @Test
    fun shutdownClosesAClientThatIsStillSendingItsRequest() = withLoop {
        val client = connect()
        send(client, "1.2.3\n")
        shutDown()
        assertEquals("<closed>", received(client))
    }

    @Test
    fun afterShutdownANewClientIsClosedWithoutAnAnswer() = withLoop {
        shutDown()
        val client = connect()
        settle()
        assertEquals("<closed>", received(client))
    }

    @Test
    fun afterAGrantedRequestNoDescriptorIsLeftOpen() = withLoop {
        val before = openDescriptors()
        val client = connect()
        send(client, request)
        leave(client)
        assertEquals(before, openDescriptors())
    }

    @Test
    fun afterARefusedRequestNoDescriptorIsLeftOpen() = withLoop {
        val before = openDescriptors()
        val client = connect()
        send(client, "9.9.9\n")
        leave(client)
        assertEquals(before, openDescriptors())
    }

    @Test
    fun afterAClientLeavesEarlyNoDescriptorIsLeftOpen() = withLoop {
        val before = openDescriptors()
        val client = connect()
        send(client, "1.2")
        leave(client)
        assertEquals(before, openDescriptors())
    }
}
