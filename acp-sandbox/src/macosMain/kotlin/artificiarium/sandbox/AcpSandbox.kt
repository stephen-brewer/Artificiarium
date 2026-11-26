package artificiarium.sandbox

import artificiarium.io.arrived
import artificiarium.io.sending
import artificiarium.sandbox.cli.DEFAULT_SOCKET_PATH
import artificiarium.sandbox.cli.isExecutableFile
import artificiarium.sandbox.cli.isSocket
import artificiarium.sandbox.cli.resolvedWorkingDirectory
import artificiarium.shared.io.ConnectionTarget
import artificiarium.shared.io.FdSink
import artificiarium.shared.io.FdSource
import artificiarium.shared.utils.OsLogger
import artificiarium.sandbox.mediator.Mediator
import artificiarium.sandbox.mediator.PathMapping
import artificiarium.sandbox.mediator.ReWriter
import artificiarium.sandbox.supervisor.ExecuteResult
import artificiarium.sandbox.supervisor.SupervisorException
import artificiarium.sandbox.supervisor.connectSupervisor
import com.github.ajalt.clikt.core.BadParameterValue
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.arguments.multiple
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.io.IOException
import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.readLine
import kotlinx.io.writeString
import platform.posix.EPROTO
import platform.posix.STDIN_FILENO
import platform.posix.STDOUT_FILENO

private val logger = OsLogger("acp-sbx", "client")

private const val CLIENT_FAILURE = 1

class AcpSandbox : CliktCommand(name = "acp-sbx") {
    val socket: String by option(metavar = "<path>")
        .default(DEFAULT_SOCKET_PATH)
        .help("Path of the daemon's control socket")

    private val command: String by argument()
        .help("Full path of the agent executable. It is not looked up on PATH")

    private val args: List<String> by argument()
        .help("Arguments for the agent. Put -- before them if they start with a dash")
        .multiple()

    override fun run() = runClient(socket, command, args)
}

private fun runClient(socket: String, command: String, args: List<String>) {
    if (!isExecutableFile(command)) {
        throw BadParameterValue("$command: not an executable file")
    }
    if (!isSocket(socket)) {
        throw BadParameterValue("$socket: not a socket")
    }
    val sourceDir = try {
        resolvedWorkingDirectory()
    } catch (e: IOException) {
        fail(CLIENT_FAILURE, "cannot resolve the working directory: ${e.message}")
    }
    logger.notice("starting $command with ${args.size} argument(s) through $socket")

    try {
        when (val result = connectSupervisor(socket).executeCommand(listOf(command) + args, sourceDir)) {
            is ExecuteResult.Failure ->
                fail(result.errno, refusalMessage(command, result.errno))
            is ExecuteResult.Success -> result.channel.use { agent ->
                val paths = PathMapping(sourceDir, result.agentRoot)
                logger.notice("mapping paths $paths")
                val clientIn = FdSource(STDIN_FILENO, ConnectionTarget.PARENT, onBytes = arrived(STDIN_FILENO)).buffered()
                val clientOut = FdSink(STDOUT_FILENO, ConnectionTarget.PARENT, onBytes = sending(STDOUT_FILENO)).buffered()
                val mediator = Mediator(
                    parentScope = CoroutineScope(Dispatchers.IO),
                    ioDispatcher = Dispatchers.IO,
                    client = Mediator.Connection(clientIn.lines("client"), clientOut.lineWriter()),
                    agent = Mediator.Connection(agent.source.lines("agent"), agent.sink.lineWriter()),
                    rewriter = ReWriter(paths),
                )
                mediator.start()
                runBlocking { mediator.awaitClosed() }
            }
        }
    } catch (e: SupervisorException) {
        fail(CLIENT_FAILURE, e.message.orEmpty())
    } catch (e: IOException) {
        fail(CLIENT_FAILURE, "talking to the agent: ${e.message}")
    }
}

private fun fail(code: Int, message: String): Nothing {
    logger.error(message)
    throw ProgramResult(code)
}

private fun Source.lines(name: String): Flow<String> = flow {
    while (true) {
        val line = try {
            readLine()
        } catch (e: IllegalStateException) {
            logger.notice("$name input is closed: ${e.message}")
            break
        } catch (e: IOException) {
            logger.notice("$name input can no longer be read: ${e.message}")
            break
        }
        if (line == null) {
            logger.notice("$name input has ended")
            break
        }
        emit(line)
    }
}

private fun Sink.lineWriter(): suspend (String) -> Unit = { line ->
    writeString(line)
    writeString("\n")
    flush()
}

internal fun refusalMessage(command: String, errno: Int): String =
    if (errno == EPROTO) {
        "acp-sandboxd refused to start $command: errno $errno (EPROTO): a build version differs from the daemon's. " +
            "acp-sbx, acp-sandboxd and acp-session must all come from one install: reinstall them from one package, run " +
            "acp-sandboxd-setup, and see the acp-sandboxd log (subsystem acp-sandboxd) for which one differs"
    } else {
        "acp-sandboxd refused to start $command: errno $errno"
    }
