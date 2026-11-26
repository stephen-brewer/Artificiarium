package artificiarium.sandbox.supervisor

import artificiarium.io.UnixSocket
import artificiarium.sandbox.agent.AgentChannel
import kotlinx.io.IOException
import kotlinx.io.readLineStrict
import kotlinx.io.writeString

private const val CLOSED_WITHOUT_ANSWER =
    "acp-sandboxd closed the connection without accepting the request. Its log says why: " +
        "log show --last 5m --predicate 'subsystem == \"acp-sandboxd\"'"

class SupervisorConnection internal constructor(private val socket: UnixSocket) : AutoCloseable {
    private val source = socket.source
    private val sink = socket.sink

    fun executeCommand(command: List<String>, sourceDir: String): ExecuteResult {
        val version = binaryVersion()
            ?: throw SupervisorException("this executable has no embedded build version")
        try {
            sink.writeString(encodeStartRequest(version, command, sourceDir))
            sink.flush()
        } catch (e: IOException) {
            throw SupervisorException("$CLOSED_WITHOUT_ANSWER (writing the request: ${e.message})")
        }
        val silent = try {
            source.exhausted()
        } catch (e: IOException) {
            throw SupervisorException("reading the reply from acp-sandboxd: ${e.message}")
        }
        if (silent) {
            throw SupervisorException(CLOSED_WITHOUT_ANSWER)
        }
        val line = try {
            source.readLineStrict(MAX_REPLY_BYTES)
        } catch (e: IOException) {
            throw SupervisorException("acp-sandboxd sent no valid reply line")
        }
        val reply = parseStartReply(line)
            ?: throw SupervisorException("acp-sandboxd sent a reply that is not a number")
        if (reply != 0) {
            try {
                close()
            } catch (_: IOException) {
            }
            return ExecuteResult.Failure(reply)
        }
        val rootLine = try {
            source.readLineStrict(MAX_AGENT_ROOT_BYTES)
        } catch (e: IOException) {
            throw SupervisorException("acp-sandboxd accepted the request but sent no agent root")
        }
        return when (val parsed = parseAgentRoot(rootLine)) {
            is ParsedAgentRoot.Invalid -> throw SupervisorException("acp-sandboxd sent no usable agent root: ${parsed.reason}")
            is ParsedAgentRoot.Valid -> ExecuteResult.Success(AgentChannel(source, sink, this), parsed.agentRoot)
        }
    }

    override fun close() {
        socket.close()
    }
}

fun connectSupervisor(path: String): SupervisorConnection {
    val socket = try {
        UnixSocket.connect(path)
    } catch (e: IOException) {
        throw SupervisorException("cannot reach acp-sandboxd: ${e.message}")
    }
    return SupervisorConnection(socket)
}
