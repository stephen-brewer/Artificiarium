package artificiarium.end2end.fakeagent

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import platform.posix.EINTR
import platform.posix.F_GETFD
import platform.posix.STDERR_FILENO
import platform.posix.STDOUT_FILENO
import platform.posix.errno
import platform.posix.exit
import platform.posix.fcntl
import platform.posix.getenv
import platform.posix.write

private const val USAGE = 64
private const val BAD_INPUT = 65

private const val OPEN_DESCRIPTORS = "--open-descriptors"

fun main(args: Array<String>) {
    when {
        args.isNotEmpty() && args[0] == "acp" -> serveAcp(reported = args.drop(1))
        args.size == 2 && args[0] == "exit" && args[1].toIntOrNull() != null -> exit(args[1].toInt())
        else -> {
            writeAll(STDERR_FILENO, "usage: acp-fake-agent acp [NAME...] | exit CODE\n")
            exit(USAGE)
        }
    }
}

private fun serveAcp(reported: List<String>) {
    while (true) {
        val line = readlnOrNull() ?: break
        val reply = try {
            replyTo(line, reported)
        } catch (e: SerializationException) {
            writeAll(STDERR_FILENO, "acp-fake-agent: not JSON: ${e.message}\n")
            exit(BAD_INPUT)
            return
        }
        if (reply != null) writeAll(STDOUT_FILENO, reply.toString() + "\n")
    }
}

internal fun replyTo(line: String, reported: List<String>): JsonObject? {
    val message = Json.parseToJsonElement(line) as? JsonObject ?: throw SerializationException("not a JSON object")
    val id = message["id"] ?: return null
    val method = (message["method"] as? JsonPrimitive)?.content ?: return null
    val params = message["params"] as? JsonObject
    return when (method) {
        "initialize" -> success(
            id,
            buildJsonObject {
                put("protocolVersion", 1)
                val names = reported.filter { it != OPEN_DESCRIPTORS }
                if (reported.isNotEmpty()) {
                    putJsonObject("_meta") {
                        if (names.isNotEmpty()) {
                            putJsonObject("environment") { names.forEach { name -> put(name, getenv(name)?.toKString()) } }
                        }
                        if (OPEN_DESCRIPTORS in reported) {
                            putJsonArray("openDescriptors") { (0 until 256).filter { fcntl(it, F_GETFD) != -1 }.forEach { add(it) } }
                        }
                    }
                }
            },
        )
        "session/new" -> success(
            id,
            buildJsonObject {
                put("sessionId", "fake-session")
                putJsonObject("_meta") { put("cwd", params?.get("cwd") ?: JsonNull) }
            },
        )
        else -> buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            putJsonObject("error") {
                put("code", -32000)
                put("message", "acp-fake-agent has no script for this method")
            }
        }
    }
}

private fun success(id: JsonElement, result: JsonObject): JsonObject = buildJsonObject {
    put("jsonrpc", "2.0")
    put("id", id)
    put("result", result)
}

private fun writeAll(fd: Int, text: String) {
    val bytes = text.encodeToByteArray()
    if (bytes.isEmpty()) return
    var offset = 0
    bytes.usePinned { pinned ->
        while (offset < bytes.size) {
            val written = write(fd, pinned.addressOf(offset), (bytes.size - offset).convert())
            if (written < 0) {
                if (errno == EINTR) continue
                exit(BAD_INPUT)
            }
            offset += written.toInt()
        }
    }
}
