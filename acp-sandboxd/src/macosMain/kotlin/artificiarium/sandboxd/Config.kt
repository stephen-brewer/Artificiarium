package artificiarium.sandboxd

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class ConfigException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class Config(
    val allowedGroup: String,
    val acpSessionPath: String,
    val projectsRoot: String,
    val env: Map<String, String>,
    val allowedSites: List<String> = emptyList(),
    val proxyPort: Int,
)

@Serializable
private data class RawConfig(
    val allowedGroup: String,
    val acpSessionPath: String,
    val projectsRoot: String,
    val env: Map<String, String> = emptyMap(),
    val allowedSites: List<String> = emptyList(),
    val proxyPort: Int,
)

private val configJson = Json {
    allowComments = true
    allowTrailingComma = true
    ignoreUnknownKeys = false
}

fun parseConfig(text: String): Config {
    val raw = try {
        configJson.decodeFromString(RawConfig.serializer(), text)
    } catch (e: IllegalArgumentException) {
        throw ConfigException("invalid config: ${e.message}", e)
    }
    if (raw.allowedGroup.isBlank()) throw ConfigException("invalid config: allowedGroup must not be blank")
    if (raw.acpSessionPath.isBlank()) throw ConfigException("invalid config: acpSessionPath must not be blank")
    if (!raw.acpSessionPath.startsWith("/")) {
        throw ConfigException("invalid config: acpSessionPath must be an absolute path: ${raw.acpSessionPath}")
    }
    if ('\u0000' in raw.acpSessionPath) throw ConfigException("invalid config: acpSessionPath must not contain NUL")
    if (raw.projectsRoot.isBlank()) throw ConfigException("invalid config: projectsRoot must not be blank")
    if (!raw.projectsRoot.startsWith("/")) {
        throw ConfigException("invalid config: projectsRoot must be an absolute path: ${raw.projectsRoot}")
    }
    if ('\u0000' in raw.projectsRoot) throw ConfigException("invalid config: projectsRoot must not contain NUL")
    if (".." in raw.projectsRoot.split('/')) throw ConfigException("invalid config: projectsRoot must not contain a .. segment: ${raw.projectsRoot}")
    val sites = raw.allowedSites.map {
        hostNameOrNull(it) ?: throw ConfigException("invalid config: allowedSites entry is not a host name: \"${it.take(64)}\"")
    }
    if (raw.proxyPort !in 1..65535) throw ConfigException("invalid config: proxyPort must be 1 to 65535: ${raw.proxyPort}")
    return Config(raw.allowedGroup, raw.acpSessionPath, raw.projectsRoot, raw.env, sites, raw.proxyPort)
}

internal fun hostNameOrNull(entry: String): String? {
    if (entry.isEmpty() || entry.length > 253) return null
    val valid = entry.split('.').all { label ->
        label.length in 1..63 &&
            !label.startsWith('-') &&
            !label.endsWith('-') &&
            label.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
    }
    return if (valid) entry.lowercase() else null
}
