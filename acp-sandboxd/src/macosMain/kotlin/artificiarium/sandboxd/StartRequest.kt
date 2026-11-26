package artificiarium.sandboxd

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.io.Buffer
import kotlinx.io.readLineStrict
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import platform.posix.EAGAIN
import platform.posix.EINTR
import platform.posix.MSG_PEEK
import platform.posix.errno
import platform.posix.read
import platform.posix.recv

const val MAX_REQUEST_BYTES = 64 * 1024

const val MAX_VERSION_BYTES = 128

private const val PEEK_CHUNK = 8 * 1024
private const val NEWLINE = '\n'.code.toByte()

sealed class RequestProgress {
    data object Incomplete : RequestProgress()
    data object Closed : RequestProgress()
    data object TooLong : RequestProgress()
    class Failed(val errno: Int) : RequestProgress()
    class Complete(val line: String) : RequestProgress()
}

class RequestReader(private val maxBytes: Int = MAX_REQUEST_BYTES) {
    private val pending = Buffer()
    private val scratch = ByteArray(minOf(PEEK_CHUNK, maxBytes))

    fun poll(fd: Int): RequestProgress {
        while (true) {
            val room = maxBytes - pending.size.toInt()
            if (room <= 0) return RequestProgress.TooLong
            val peeked = scratch.usePinned { recv(fd, it.addressOf(0), minOf(scratch.size, room).convert(), MSG_PEEK) }
            if (peeked < 0) {
                val code = errno
                if (code == EINTR) continue
                return if (code == EAGAIN) RequestProgress.Incomplete else RequestProgress.Failed(code)
            }
            if (peeked == 0L) return RequestProgress.Closed
            val newline = (0 until peeked.toInt()).firstOrNull { scratch[it] == NEWLINE }
            val take = if (newline != null) newline + 1 else peeked.toInt()
            var taken = 0
            while (taken < take) {
                val got = scratch.usePinned { read(fd, it.addressOf(taken), (take - taken).convert()) }
                if (got < 0) {
                    val code = errno
                    if (code == EINTR) continue
                    return RequestProgress.Failed(code)
                }
                if (got == 0L) return RequestProgress.Closed
                taken += got.toInt()
            }
            pending.write(scratch, 0, take)
            if (newline != null) return RequestProgress.Complete(pending.readLineStrict(maxBytes.toLong()))
        }
    }
}

sealed class ParsedStart {
    class Valid(val command: String, val args: List<String>, val source: SourceDir) : ParsedStart()
    class Invalid(val reason: String) : ParsedStart()
}

fun parseStartRequest(line: String): ParsedStart {
    val element = try {
        Json.parseToJsonElement(line)
    } catch (e: IllegalArgumentException) {
        return ParsedStart.Invalid("the request is not valid JSON")
    }
    val request = element as? JsonObject ?: return ParsedStart.Invalid("the request must be a JSON object")
    val unknown = request.keys - setOf("command", "sourceDir")
    if (unknown.isNotEmpty()) return ParsedStart.Invalid("the request has a key the daemon does not know: \"${unknown.first().take(64)}\"")
    val array = request["command"] as? JsonArray ?: return ParsedStart.Invalid("command must be a JSON array of strings")
    val items = array.map { item ->
        (item as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: return ParsedStart.Invalid("every element of command must be a string")
    }
    if (items.isEmpty()) return ParsedStart.Invalid("command is empty")
    if (!items[0].startsWith("/")) return ParsedStart.Invalid("the command must be an absolute path")
    val sourceText = (request["sourceDir"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: return ParsedStart.Invalid("sourceDir must be a string")
    if ((items + sourceText).any { '\u0000' in it }) return ParsedStart.Invalid("the request must not contain NUL")
    return when (val parsed = parseSourceDir(sourceText)) {
        is ParsedSourceDir.Invalid -> ParsedStart.Invalid(parsed.reason)
        is ParsedSourceDir.Valid -> ParsedStart.Valid(items[0], items.drop(1), parsed.source)
    }
}

fun startReply(code: Int): ByteArray = "$code\n".encodeToByteArray()
