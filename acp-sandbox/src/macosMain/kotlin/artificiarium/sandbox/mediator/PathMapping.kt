package artificiarium.sandbox.mediator

import kotlinx.io.files.SystemPathSeparator

class PathMapping(clientRoot: String, agentRoot: String) {
    private val client: List<String> = absoluteSegments(clientRoot, "client root")
    private val agent: List<String> = absoluteSegments(agentRoot, "agent root")

    fun toAgent(path: String): String = replaceRoot(path, from = client, to = agent)

    fun toClient(path: String): String = replaceRoot(path, from = agent, to = client)

    override fun toString(): String = "${render(client)} -> ${render(agent)}"

    private companion object {
        val SEPARATOR = SystemPathSeparator

        fun isAbsolute(path: String): Boolean = path.startsWith(SEPARATOR)

        fun segments(path: String): List<String> = path.split(SEPARATOR).filter { it.isNotEmpty() }

        fun absoluteSegments(root: String, name: String): List<String> {
            require(isAbsolute(root)) { "The $name must be an absolute path: '$root'" }
            return segments(root)
        }

        fun render(segments: List<String>): String = SEPARATOR + segments.joinToString(SEPARATOR.toString())

        fun replaceRoot(path: String, from: List<String>, to: List<String>): String {
            if (!isAbsolute(path)) return path
            val parts = segments(path)
            if (parts.size < from.size || parts.subList(0, from.size) != from) return path
            return render(to + parts.subList(from.size, parts.size))
        }
    }
}
