package artificiarium.end2end

import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit

private const val DEADLINE_SECONDS = 30L
private const val POLL_MILLISECONDS = 10L

private const val SOCKET = "daemon.sock"

fun journey(steps: World.() -> Unit) {
    val world = World()
    try {
        world.steps()
    } catch (failure: Throwable) {
        throw AssertionError("${failure.message}\n\n${world.report()}", failure)
    } finally {
        world.close()
    }
}

class World {
    private val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS)
    private val directory: Path = Files.createTempDirectory("acp-e2e")
    private val started = mutableListOf<Started>()

    val proxyPort: Int = ServerSocket(0).use { it.localPort }

    val sourceDir: Path = directory.toRealPath()

    val projectsRoot: Path = sourceDir.resolve("projects")

    fun configWith(
        proxyPort: Int = this.proxyPort,
        sessionPath: String = executable("session"),
        allowedGroup: String = "everyone",
    ): Path {
        val config = directory.resolve("daemon.jsonc")
        Files.writeString(
            config,
            """{ "allowedGroup": ${quoted(allowedGroup)}, "acpSessionPath": ${quoted(sessionPath)}, """ +
                """"projectsRoot": ${quoted(projectsRoot.toString())}, "proxyPort": $proxyPort }""",
        )
        Files.setPosixFilePermissions(config, PosixFilePermissions.fromString("rw-------"))
        return config
    }

    fun file(name: String): Path = directory.resolve(name)

    fun waitUntilGone(processes: List<ProcessHandle>) {
        waitFor("${processes.map { it.pid() }} to end") { processes.none { it.isAlive } }
    }

    fun startDaemonProcess(config: Path, vararg more: String): Started =
        start("daemon", executable("daemon"), "--socket", SOCKET, "--config", config.toString(), *more)

    fun startDaemon(config: Path = configWith()): Started {
        val daemon = startDaemonProcess(config)
        waitFor("the daemon to say it has started") {
            if (!daemon.process.isAlive) throw AssertionError("the daemon exited with ${daemon.process.exitValue()} before it served")
            "started: version=" in daemon.errors()
        }
        return daemon
    }

    fun startClient(vararg agentArguments: String): Started =
        start("client", executable("client"), "--socket", SOCKET, "--", executable("fakeAgent"), *agentArguments)

    private fun start(name: String, vararg command: String): Started {
        val index = started.size
        val output = directory.resolve("$index-$name.stdout")
        val errors = directory.resolve("$index-$name.stderr")
        val process = ProcessBuilder(*command)
            .directory(directory.toFile())
            .redirectOutput(output.toFile())
            .redirectError(errors.toFile())
            .start()
        return Started(name, command.toList(), process, output, errors).also { started += it }
    }

    private fun waitFor(what: String, happened: () -> Boolean) {
        while (!happened()) {
            if (System.nanoTime() > deadline) throw AssertionError("the deadline of $DEADLINE_SECONDS s passed while waiting for $what")
            Thread.sleep(POLL_MILLISECONDS)
        }
    }

    fun report(): String = started.joinToString("\n") { it.report() }

    fun close() {
        for (one in started.asReversed()) {
            val descendants = one.process.descendants().toList()
            one.process.destroyForcibly()
            descendants.forEach { it.destroyForcibly() }
            one.process.waitFor()
        }
        directory.toFile().deleteRecursively()
    }

    inner class Started(
        private val name: String,
        private val command: List<String>,
        val process: Process,
        private val output: Path,
        private val errors: Path,
    ) {
        private var consumed = 0

        fun send(line: String) {
            process.outputStream.write((line + "\n").toByteArray())
            process.outputStream.flush()
        }

        fun line(): String {
            var found: String? = null
            waitFor("a line on the stdout of the $name") {
                val ended = !process.isAlive
                val bytes = Files.readAllBytes(output)
                val end = (consumed until bytes.size).firstOrNull { bytes[it] == '\n'.code.toByte() }
                if (end != null) {
                    found = String(bytes, consumed, end - consumed)
                    consumed = end + 1
                } else if (ended) {
                    throw AssertionError("the $name exited with ${process.exitValue()} without writing another line")
                }
                found != null
            }
            return found!!
        }

        fun exitCode(): Int {
            waitFor("the $name to exit") { !process.isAlive }
            return process.exitValue()
        }

        fun stop() {
            process.destroy()
            waitFor("the $name to stop") { !process.isAlive }
        }

        fun closeInput() {
            process.outputStream.close()
        }

        fun descendants(): List<ProcessHandle> = process.descendants().toList()

        fun output(): String = Files.readString(output)

        fun errors(): String = Files.readString(errors)

        fun report(): String {
            val state = if (process.isAlive) "still running" else "exited with ${process.exitValue()}"
            return "== $name: $state\n" +
                "command: ${command.joinToString(" ")}\n" +
                "-- stdout\n${output()}\n" +
                "-- stderr\n${errors()}"
        }
    }
}

private fun executable(name: String): String {
    val path = System.getProperty("acp.e2e.$name") ?: error("the system property acp.e2e.$name is not set: run the tests through Gradle")
    check(Files.isExecutable(Path.of(path))) { "$path is not an executable file" }
    return path
}

private fun quoted(text: String): String = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
