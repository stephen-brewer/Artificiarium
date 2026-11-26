package artificiarium.sandbox.supervisor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SupervisorProtocolTest {
    @Test
    fun theRequestIsTheVersionAndThenTheCommandAndTheSourceDirAsJson() {
        assertEquals(
            "1.2.3\n{\"command\":[\"/t/agent\",\"serve\"],\"sourceDir\":\"/w/app\"}\n",
            encodeStartRequest("1.2.3", listOf("/t/agent", "serve"), "/w/app"),
        )
    }

    @Test
    fun anAbsoluteAgentRootIsRead() {
        val parsed = assertIs<ParsedAgentRoot.Valid>(parseAgentRoot("""{"agentRoot":"/t/projects/app-0123456789ab"}"""))
        assertEquals("/t/projects/app-0123456789ab", parsed.agentRoot)
    }

    @Test
    fun anAgentRootThatIsNotAbsoluteIsRefused() {
        assertIs<ParsedAgentRoot.Invalid>(parseAgentRoot("""{"agentRoot":"projects/app"}"""))
    }

    @Test
    fun anAgentRootThatIsNotAStringIsRefused() {
        assertIs<ParsedAgentRoot.Invalid>(parseAgentRoot("""{"agentRoot":7}"""))
    }

    @Test
    fun aReplyWithoutAnAgentRootIsRefused() {
        assertIs<ParsedAgentRoot.Invalid>(parseAgentRoot("""{}"""))
    }

    @Test
    fun aReplyThatIsNotJsonIsRefused() {
        assertIs<ParsedAgentRoot.Invalid>(parseAgentRoot("""{"agentRoot":"""))
    }
}
