package artificiarium.session

import artificiarium.shared.io.FdSink
import artificiarium.shared.io.FdSource
import artificiarium.shared.utils.OsLogger
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.help
import com.github.ajalt.clikt.parameters.arguments.multiple

private const val EX_OSERR = 71

fun main(args: Array<String>) {
    val confine = if (Platform.isDebugBinary) ::leaveUnconfined else ::confineWithSeatbelt
    AcpSession(confine).main(args)
}

class AcpSession(
    private val confine: (profile: String, parameters: Map<String, String>) -> Unit,
) : CliktCommand(name = "acp-session") {
    private val command: String by argument()
        .help("Full path of the agent executable. It is not looked up on PATH")

    private val agentArguments: List<String> by argument()
        .help("Arguments for the agent. Put -- before them if they start with a dash")
        .multiple()

    override fun run() {
        val exitCode = runSession(command, agentArguments, confine, ::spawnAgent)
        if (exitCode != 0) throw ProgramResult(exitCode)
    }
}

private val logger = OsLogger("acp-session", "session")

private fun confineWithSeatbelt(profile: String, parameters: Map<String, String>) {
    applyProfile(profile, parameters)
    logger.notice("sandbox profile applied")
}

@Suppress("UNUSED_PARAMETER")
private fun leaveUnconfined(profile: String, parameters: Map<String, String>) {
    logger.error("WARNING: this is a debug build of acp-session: NO sandbox profile is applied, the agent runs unconfined")
}

internal fun runSession(
    command: String,
    agentArguments: List<String>,
    confine: (profile: String, parameters: Map<String, String>) -> Unit,
    startAgent: (command: String, arguments: List<String>) -> AgentProcess,
): Int {
    val agentLogger = OsLogger("acp-session", "agent-stderr")
    try {
        confine(profileFor(command), sandboxParameters())
    } catch (e: SandboxFailure) {
        logger.error("cannot apply the sandbox profile, $command is not started: ${e.message}")
        return EX_OSERR
    }
    val agent = try {
        startAgent(command, agentArguments)
    } catch (e: SpawnFailure) {
        logger.error("cannot start $command: ${e.message}")
        return EX_OSERR
    }
    logger.notice("started pid=${agent.pid} $command")
    runRelay(
        clientIn = FdSource(STDIN),
        clientOut = FdSink(STDOUT),
        agentIn = FdSink(agent.stdin),
        agentOut = FdSource(agent.stdout),
        agentErr = FdSource(agent.stderr),
        onAgentErrorLine = { agentLogger.notice(it) },
        onProblem = { logger.error(it) },
    )
    logger.notice("the agent's output ended, pid=${agent.pid}")
    return 0
}

private const val STDIN = 0
private const val STDOUT = 1
