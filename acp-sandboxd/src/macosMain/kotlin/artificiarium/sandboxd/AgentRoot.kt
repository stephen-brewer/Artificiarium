package artificiarium.sandboxd

import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.usePinned
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH

private const val HASH_CHARACTERS = 12

class SourceDir internal constructor(val path: String, val name: String)

sealed class ParsedSourceDir {
    class Valid(val source: SourceDir) : ParsedSourceDir()
    class Invalid(val reason: String) : ParsedSourceDir()
}

fun parseSourceDir(text: String): ParsedSourceDir {
    if (!text.startsWith("/")) return ParsedSourceDir.Invalid("sourceDir must be an absolute path")
    val segments = text.split('/').filter { it.isNotEmpty() }
    if (segments.isEmpty()) return ParsedSourceDir.Invalid("sourceDir must not be the file system root")
    val name = segments.last()
    if (name == "." || name == "..") return ParsedSourceDir.Invalid("sourceDir must not end in . or ..")
    return ParsedSourceDir.Valid(SourceDir("/" + segments.joinToString("/"), name))
}

fun agentRoot(projectsRoot: String, source: SourceDir): String =
    "${projectsRoot.trimEnd('/')}/${source.name}-${sha256Hex(source.path).take(HASH_CHARACTERS)}"

fun startAccepted(agentRoot: String): ByteArray =
    "0\n${JsonObject(mapOf("agentRoot" to JsonPrimitive(agentRoot)))}\n".encodeToByteArray()

internal fun sha256Hex(text: String): String = memScoped {
    val bytes = text.encodeToByteArray()
    val digest = allocArray<UByteVar>(CC_SHA256_DIGEST_LENGTH)
    if (bytes.isEmpty()) {
        CC_SHA256(null, 0u, digest)
    } else {
        bytes.usePinned { CC_SHA256(it.addressOf(0), bytes.size.convert(), digest) }
    }
    (0 until CC_SHA256_DIGEST_LENGTH).joinToString("") { digest[it].toString(16).padStart(2, '0') }
}
