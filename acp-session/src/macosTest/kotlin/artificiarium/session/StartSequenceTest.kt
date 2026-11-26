package artificiarium.session

import kotlin.test.Test
import kotlin.test.assertEquals

class StartSequenceTest {
    private val command = "/t/agent"
    private val arguments = listOf("--flag")

    private fun noAgent(): Nothing = throw SpawnFailure(0, "this test starts no agent")

    @Test
    fun confinementIsAppliedBeforeTheAgentIsStarted() {
        val events = mutableListOf<String>()
        runSession(
            command,
            arguments,
            confine = { _, _ -> events += "confine" },
            startAgent = { _, _ ->
                events += "start agent"
                noAgent()
            },
        )
        assertEquals(listOf("confine", "start agent"), events)
    }

    @Test
    fun whenConfinementFailsNoAgentIsStarted() {
        val started = mutableListOf<String>()
        runSession(
            command,
            arguments,
            confine = { _, _ -> throw SandboxFailure("refused by this test") },
            startAgent = { command, _ ->
                started += command
                noAgent()
            },
        )
        assertEquals(emptyList(), started)
    }

    @Test
    fun whenConfinementFailsTheExitCodeIsOsError() {
        val exitCode = runSession(
            command,
            arguments,
            confine = { _, _ -> throw SandboxFailure("refused by this test") },
            startAgent = { _, _ -> noAgent() },
        )
        assertEquals(71, exitCode)
    }

    @Test
    fun whenTheAgentCannotBeStartedTheExitCodeIsOsError() {
        val exitCode = runSession(
            command,
            arguments,
            confine = { _, _ -> },
            startAgent = { _, _ -> throw SpawnFailure(8, "refused by this test") },
        )
        assertEquals(71, exitCode)
    }
}
