package artificiarium.sandbox.agent

import kotlinx.io.Sink
import kotlinx.io.Source

class AgentChannel(
    val source: Source,
    val sink: Sink,
    private val onClose: AutoCloseable,
) : AutoCloseable {
    override fun close() = onClose.close()
}
