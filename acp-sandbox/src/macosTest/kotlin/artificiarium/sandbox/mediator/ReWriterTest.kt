package artificiarium.sandbox.mediator

import com.agentclientprotocol.model.AcpMethod.AgentMethods
import com.agentclientprotocol.model.ClientCapabilities
import com.agentclientprotocol.model.FileSystemCapability
import com.agentclientprotocol.model.InitializeRequest
import com.agentclientprotocol.model.NewSessionRequest
import kotlin.test.Test
import kotlin.test.assertEquals

class ReWriterTest {
    private val rewriter = ReWriter(PathMapping(clientRoot = "/editor/work/project", agentRoot = "/agent/clone"))

    @Test
    fun initializeTellsTheAgentTheEditorCannotReadOrWriteFilesOrRunATerminal() {
        val fromEditor = InitializeRequest(
            protocolVersion = 1,
            clientCapabilities = ClientCapabilities(
                fs = FileSystemCapability(readTextFile = true, writeTextFile = true),
                terminal = true,
            ),
        )
        val toAgent = InitializeRequest(
            protocolVersion = 1,
            clientCapabilities = ClientCapabilities(
                fs = FileSystemCapability(readTextFile = false, writeTextFile = false),
                terminal = false,
            ),
        )
        assertEquals(toAgent, rewriter.request(AgentMethods.V1.Initialize, fromEditor))
    }

    @Test
    fun initializeWithoutFileSystemCapabilitiesStillHasNone() {
        val fromEditor = InitializeRequest(protocolVersion = 1, clientCapabilities = ClientCapabilities(fs = null, terminal = true))
        val toAgent = InitializeRequest(protocolVersion = 1, clientCapabilities = ClientCapabilities(fs = null, terminal = false))
        assertEquals(toAgent, rewriter.request(AgentMethods.V1.Initialize, fromEditor))
    }

    @Test
    fun aNewSessionInsideTheEditorsRootIsMovedUnderTheAgentsRoot() {
        val fromEditor = NewSessionRequest(cwd = "/editor/work/project/module", mcpServers = emptyList())
        val toAgent = NewSessionRequest(cwd = "/agent/clone/module", mcpServers = emptyList())
        assertEquals(toAgent, rewriter.request(AgentMethods.V1.SessionNew, fromEditor))
    }

    @Test
    fun aNewSessionOutsideTheEditorsRootKeepsItsDirectory() {
        val fromEditor = NewSessionRequest(cwd = "/somewhere/else", mcpServers = emptyList())
        assertEquals(fromEditor, rewriter.request(AgentMethods.V1.SessionNew, fromEditor))
    }
}
