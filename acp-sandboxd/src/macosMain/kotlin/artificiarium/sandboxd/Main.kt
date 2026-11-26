package artificiarium.sandboxd

import artificiarium.sandboxd.proxy.proxyEnvironment
import artificiarium.sandboxd.proxy.startProxy
import artificiarium.shared.utils.OsLogger
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.PrintHelpMessage
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.parse
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import platform.posix.SIGCHLD
import platform.posix.SIG_IGN
import platform.posix.exit
import platform.posix.signal

private const val EX_USAGE = 64
private const val EX_SOFTWARE = 70
private const val EX_OSERR = 71
private const val EX_CONFIG = 78

private val logger = OsLogger("acp-sandboxd", "daemon")

fun main(args: Array<String>) {
    exit(SandboxDaemon().runLogged(args))
}

class SandboxDaemon : CliktCommand(name = "acp-sandboxd") {
    private val socketPaths: List<String> by option("--socket", metavar = "<path>")
        .help("Development run: bind this socket path instead of asking launchd for one")
        .multiple()

    private val configPaths: List<String> by option("--config", metavar = "<path>")
        .help("Read this config file instead of the installed one")
        .multiple()

    fun runLogged(args: Array<String>): Int =
        try {
            parse(args)
            0
        } catch (e: UsageError) {
            logger.error(getFormattedHelp(e) ?: "bad command line", stderr = true)
            EX_USAGE
        } catch (e: PrintHelpMessage) {
            echoFormattedHelp(e)
            0
        } catch (e: Throwable) {
            logger.error("uncaught ${e::class.simpleName}: ${e.message}", stderr = true)
            EX_SOFTWARE
        }

    override fun run() {
        exit(runDaemon(Options(path("--socket", socketPaths), path("--config", configPaths))))
    }

    private fun path(option: String, values: List<String>): String? = when {
        values.isEmpty() -> null
        values.size > 1 -> throw UsageError("$option was given twice")
        values[0].isEmpty() -> throw UsageError("$option needs a path")
        else -> values[0]
    }
}

internal fun runDaemon(options: Options): Int {
    logger.echoToStderr = options.socketPath != null
    val log: (String) -> Unit = { logger.notice(it) }
    val version = binaryVersion()
    if (version == null) {
        logger.error("cannot read the build version embedded in this executable (no Info.plist section)")
        return EX_SOFTWARE
    }
    log("version: $version")
    val config = try {
        parseConfig(readConfigFile(options.configPath))
    } catch (e: ConfigException) {
        logger.error("config error: ${e.message}")
        return EX_CONFIG
    }
    val listenFd = try {
        acquireListener(options, log)
    } catch (e: ListenerException) {
        logger.error("no listening socket: ${e.message}")
        return EX_OSERR
    }
    try {
        startProxy(config.proxyPort, config.allowedSites, log)
    } catch (e: Exception) {
        logger.error("no proxy listener on 127.0.0.1:${config.proxyPort}: ${e.message}")
        return EX_OSERR
    }
    signal(SIGCHLD, SIG_IGN)
    val gate = CallerGate(config.allowedGroup, ::lookupGid, ::directoryIsMember)
    val sessionConfig = config.copy(env = config.env + proxyEnvironment(config.proxyPort))
    val loop = EventLoop(listenFd, sessionConfig, gate, version, log = log)
    log("started: version=$version group=${config.allowedGroup}")
    while (true) loop.runOnce(500)
}
