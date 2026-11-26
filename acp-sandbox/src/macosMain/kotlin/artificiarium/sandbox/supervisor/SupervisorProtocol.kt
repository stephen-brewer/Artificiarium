package artificiarium.sandbox.supervisor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val MAX_REPLY_BYTES = 16L

internal const val MAX_AGENT_ROOT_BYTES = 8L * 1024

internal fun encodeStartRequest(version: String, command: List<String>, sourceDir: String): String {
    val request = JsonObject(
        mapOf(
            "command" to JsonArray(command.map { JsonPrimitive(it) }),
            "sourceDir" to JsonPrimitive(sourceDir),
        ),
    )
    return "$version\n$request\n"
}

internal sealed class ParsedAgentRoot {
    class Valid(val agentRoot: String) : ParsedAgentRoot()
    class Invalid(val reason: String) : ParsedAgentRoot()
}

internal fun parseAgentRoot(line: String): ParsedAgentRoot {
    val element = try {
        Json.parseToJsonElement(line)
    } catch (e: IllegalArgumentException) {
        return ParsedAgentRoot.Invalid("the line is not valid JSON")
    }
    val reply = element as? JsonObject ?: return ParsedAgentRoot.Invalid("the line is not a JSON object")
    val root = (reply["agentRoot"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: return ParsedAgentRoot.Invalid("agentRoot is missing or is not a string")
    if (!root.startsWith("/")) return ParsedAgentRoot.Invalid("agentRoot is not an absolute path")
    return ParsedAgentRoot.Valid(root)
}

internal fun parseStartReply(line: String): Int? = line.toIntOrNull()?.takeIf { it >= 0 }
