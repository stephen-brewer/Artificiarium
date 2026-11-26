package artificiarium.sandbox.supervisor

import artificiarium.sandbox.agent.AgentChannel

sealed interface ExecuteResult {
    class Success(val channel: AgentChannel, val agentRoot: String) : ExecuteResult
    data class Failure(val errno: Int) : ExecuteResult
}
