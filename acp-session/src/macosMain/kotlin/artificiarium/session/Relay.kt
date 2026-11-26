package artificiarium.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.io.Buffer
import kotlinx.io.RawSink
import kotlinx.io.RawSource
import kotlinx.io.buffered
import kotlinx.io.readLine

private const val CHUNK_SIZE = 8192L

internal fun copyUntilEnd(source: RawSource, sink: RawSink) {
    val buffer = Buffer()
    try {
        while (true) {
            val count = source.readAtMostTo(buffer, CHUNK_SIZE)
            if (count < 0) break
            sink.write(buffer, count)
            sink.flush()
        }
    } finally {
        sink.close()
    }
}

internal fun copyLines(source: RawSource, onLine: (String) -> Unit) {
    val lines = source.buffered()
    while (true) onLine(lines.readLine() ?: break)
}

internal fun runRelay(
    clientIn: RawSource,
    clientOut: RawSink,
    agentIn: RawSink,
    agentOut: RawSource,
    agentErr: RawSource,
    onAgentErrorLine: (String) -> Unit,
    onProblem: (String) -> Unit,
) {
    fun guarded(what: String, work: () -> Unit) {
        try {
            work()
        } catch (e: Exception) {
            onProblem("$what stopped: ${e.message}")
        }
    }
    runBlocking {
        val loops = CoroutineScope(Dispatchers.IO)
        loops.launch { guarded("client to agent") { copyUntilEnd(clientIn, agentIn) } }
        loops.launch { guarded("agent stderr") { copyLines(agentErr, onAgentErrorLine) } }
        loops.launch { guarded("agent to client") { copyUntilEnd(agentOut, clientOut) } }.join()
    }
}
