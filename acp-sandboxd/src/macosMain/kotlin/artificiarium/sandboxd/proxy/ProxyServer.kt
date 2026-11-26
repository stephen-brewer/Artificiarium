package artificiarium.sandboxd.proxy

import io.ktor.http.HttpStatusCode
import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.InetSocketAddress
import io.ktor.network.sockets.ServerSocket
import io.ktor.network.sockets.Socket
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.openReadChannel
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.charsets.TooLongLineException
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readLineStrict
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.writeStringUtf8
import kotlin.concurrent.Volatile
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.EOFException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal const val MAX_CONNECTIONS = 64

private val HEAD_TIMEOUT = 10.seconds
private val DIAL_TIMEOUT = 10.seconds
private val IDLE_TIMEOUT = 300.seconds
private val ACCEPT_RETRY = 100.milliseconds
private const val MAX_LINE_BYTES = 4096L
private const val MAX_HEADER_LINES = 64
private const val BUFFER_BYTES = 8192
private const val LOG_TARGET_CHARS = 100

fun startProxy(port: Int, allowedHosts: List<String>, log: (String) -> Unit) {
    startProxyOn(port, allowedHosts, log)
}

internal class RunningProxy(
    val port: Int,
    private val scope: CoroutineScope,
    private val server: ServerSocket,
    private val selector: SelectorManager,
) : AutoCloseable {
    override fun close() {
        scope.cancel()
        server.close()
        selector.close()
    }
}

internal fun startProxyOn(
    port: Int,
    allowedHosts: List<String>,
    log: (String) -> Unit,
    dial: suspend (selector: SelectorManager, host: String, port: Int) -> Socket = { selector, host, targetPort ->
        aSocket(selector).tcp().connect(host, targetPort)
    },
): RunningProxy {
    val allowed = allowedHosts.map { it.lowercase() }.toSet()
    log("proxy: allowed hosts: ${allowed.joinToString().ifEmpty { "none, so every request is refused" }}")
    val selector = SelectorManager(Dispatchers.IO)
    val server = runBlocking { aSocket(selector).tcp().bind("127.0.0.1", port) { reuseAddress = true } }
    val boundPort = (server.localAddress as InetSocketAddress).port
    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + CoroutineExceptionHandler { _, e -> log("proxy: unexpected error: ${e.message}") })
    scope.launch { Proxy(selector, allowed, log, dial).acceptLoop(server) }
    log("proxy: listening on 127.0.0.1:$boundPort")
    return RunningProxy(boundPort, scope, server, selector)
}

private sealed interface Head {
    data object Closed : Head

    data class Rejected(val status: HttpStatusCode) : Head

    data class Request(val method: String, val target: String) : Head
}

private class Activity {
    @Volatile
    private var last: ComparableTimeMark = TimeSource.Monotonic.markNow()

    fun touch() {
        last = TimeSource.Monotonic.markNow()
    }

    fun idle(): Duration = last.elapsedNow()
}

private class Proxy(
    private val selector: SelectorManager,
    private val allowed: Set<String>,
    private val log: (String) -> Unit,
    private val dial: suspend (selector: SelectorManager, host: String, port: Int) -> Socket,
) {
    private val slots = Semaphore(MAX_CONNECTIONS)

    suspend fun acceptLoop(server: ServerSocket) = supervisorScope {
        while (true) {
            val client = try {
                server.accept()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("proxy: accept failed: ${e.message}")
                delay(ACCEPT_RETRY)
                continue
            }
            val admitted = slots.tryAcquire()
            launch { handle(client, admitted) }
        }
    }

    private suspend fun handle(client: Socket, admitted: Boolean) {
        try {
            if (admitted) {
                serve(client)
            } else {
                log("proxy: busy, refused a connection")
                client.openWriteChannel(autoFlush = true).respond(HttpStatusCode.ServiceUnavailable)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("proxy: connection failed: ${e.message}")
        } finally {
            if (admitted) slots.release()
            client.close()
        }
    }

    private suspend fun serve(client: Socket) {
        val input = client.openReadChannel()
        val output = client.openWriteChannel(autoFlush = true)
        when (val head = withTimeoutOrNull(HEAD_TIMEOUT) { readHead(input) }) {
            null -> output.respond(HttpStatusCode.RequestTimeout)
            Head.Closed -> Unit
            is Head.Rejected -> output.respond(head.status)
            is Head.Request -> {
                val shown = head.target.take(LOG_TARGET_CHARS)
                when (val verdict = checkRequest(head.method, head.target, allowed)) {
                    is RequestVerdict.Deny -> {
                        log("proxy: deny ${head.method} $shown (${verdict.reason})")
                        output.respond(HttpStatusCode.Forbidden)
                    }
                    is RequestVerdict.Allow -> tunnel(verdict.host, verdict.port, input, output)
                }
            }
        }
    }

    private suspend fun readHead(input: ByteReadChannel): Head {
        try {
            val line = input.readLineStrict(MAX_LINE_BYTES) ?: return Head.Closed
            val parts = line.split(' ')
            if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) return Head.Rejected(HttpStatusCode.BadRequest)
            var headers = 0
            while (true) {
                val header = input.readLineStrict(MAX_LINE_BYTES) ?: return Head.Closed
                if (header.isEmpty()) return Head.Request(parts[0], parts[1])
                if (++headers > MAX_HEADER_LINES) return Head.Rejected(HttpStatusCode.RequestHeaderFieldTooLarge)
            }
        } catch (_: TooLongLineException) {
            return Head.Rejected(HttpStatusCode.RequestHeaderFieldTooLarge)
        } catch (_: EOFException) {
            return Head.Closed
        }
    }

    private suspend fun tunnel(host: String, port: Int, input: ByteReadChannel, output: ByteWriteChannel) {
        val upstream = try {
            withTimeoutOrNull(DIAL_TIMEOUT) { dial(selector, host, port) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("proxy: cannot connect to $host:$port: ${e.message}")
            output.respond(HttpStatusCode.BadGateway)
            return
        }
        if (upstream == null) {
            log("proxy: connecting to $host:$port took too long")
            output.respond(HttpStatusCode.GatewayTimeout)
            return
        }
        try {
            output.writeStringUtf8("HTTP/1.1 200 Connection established\r\n\r\n")
            output.flush()
            log("proxy: tunnel open $host:$port")
            relay(input, output, upstream.openReadChannel(), upstream.openWriteChannel(autoFlush = true))
        } finally {
            upstream.close()
            log("proxy: tunnel closed $host:$port")
        }
    }

    private suspend fun relay(clientIn: ByteReadChannel, clientOut: ByteWriteChannel, upstreamIn: ByteReadChannel, upstreamOut: ByteWriteChannel) =
        coroutineScope {
            val activity = Activity()
            val finished = CompletableDeferred<Unit>()
            launch {
                copy(clientIn, upstreamOut, activity)
                finished.complete(Unit)
            }
            launch {
                copy(upstreamIn, clientOut, activity)
                finished.complete(Unit)
            }
            finished.await()
            coroutineContext.cancelChildren()
        }

    private suspend fun copy(from: ByteReadChannel, to: ByteWriteChannel, activity: Activity) {
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            val read = withTimeoutOrNull(IDLE_TIMEOUT) { from.readAvailable(buffer) }
            if (read == null) {
                if (activity.idle() >= IDLE_TIMEOUT) return
                continue
            }
            if (read < 0) return
            to.writeFully(buffer, 0, read)
            activity.touch()
        }
    }
}

private suspend fun ByteWriteChannel.respond(status: HttpStatusCode) {
    writeStringUtf8("HTTP/1.1 ${status.value} ${status.description}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
    flush()
}
