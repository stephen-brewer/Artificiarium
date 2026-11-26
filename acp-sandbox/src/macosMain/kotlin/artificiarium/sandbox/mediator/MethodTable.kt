package artificiarium.sandbox.mediator

import com.agentclientprotocol.annotations.UnstableApi
import com.agentclientprotocol.model.AcpMethod
import com.agentclientprotocol.model.AcpMethod.AgentMethods
import com.agentclientprotocol.model.AcpMethod.ClientMethods
import com.agentclientprotocol.model.AcpMethod.MetaMethods

internal class MethodTable(methods: List<AcpMethod>) {
    private val requests: Map<String, AcpMethod.AcpRequestResponseMethod<*, *>> =
        methods.filterIsInstance<AcpMethod.AcpRequestResponseMethod<*, *>>().associateBy { it.methodName.name }
    private val notifications: Map<String, AcpMethod.AcpNotificationMethod<*>> =
        methods.filterIsInstance<AcpMethod.AcpNotificationMethod<*>>().associateBy { it.methodName.name }

    init {
        val names = methods.map { it.methodName.name }
        require(names.size == names.toSet().size) { "Duplicate method names: ${names.groupBy { it }.filterValues { it.size > 1 }.keys}" }
        require(names.size == requests.size + notifications.size) { "Every method must be a request or a notification" }
    }

    val methodNames: Set<String> get() = requests.keys + notifications.keys

    fun request(name: String): AcpMethod.AcpRequestResponseMethod<*, *>? = requests[name]

    fun notification(name: String): AcpMethod.AcpNotificationMethod<*>? = notifications[name]
}

@OptIn(UnstableApi::class)
internal object V1MethodTables {
    val agent: MethodTable = MethodTable(
        listOf(
            AgentMethods.V1.Initialize,
            AgentMethods.V1.Authenticate,
            AgentMethods.V1.Logout,
            AgentMethods.V1.AuthStatus,
            AgentMethods.V1.ProvidersList,
            AgentMethods.V1.ProvidersSet,
            AgentMethods.V1.ProvidersDisable,
            AgentMethods.V1.SessionNew,
            AgentMethods.V1.SessionLoad,
            AgentMethods.V1.SessionDelete,
            AgentMethods.V1.SessionPrompt,
            AgentMethods.V1.SessionCancel,
            AgentMethods.V1.SessionSetMode,
            AgentMethods.V1.SessionSetModel,
            AgentMethods.V1.SessionFork,
            AgentMethods.V1.SessionList,
            AgentMethods.V1.SessionResume,
            AgentMethods.V1.SessionSetConfigOption,
            AgentMethods.V1.SessionClose,
            AgentMethods.V1.NesStart,
            AgentMethods.V1.NesSuggest,
            AgentMethods.V1.NesClose,
            AgentMethods.V1.NesAccept,
            AgentMethods.V1.NesReject,
            AgentMethods.V1.DocumentDidOpen,
            AgentMethods.V1.DocumentDidChange,
            AgentMethods.V1.DocumentDidClose,
            AgentMethods.V1.DocumentDidSave,
            AgentMethods.V1.DocumentDidFocus,
            MetaMethods.CancelRequest,
        )
    )

    val client: MethodTable = MethodTable(
        listOf(
            ClientMethods.V1.SessionRequestPermission,
            ClientMethods.V1.SessionUpdate,
            ClientMethods.V1.FsReadTextFile,
            ClientMethods.V1.FsWriteTextFile,
            ClientMethods.V1.TerminalCreate,
            ClientMethods.V1.TerminalOutput,
            ClientMethods.V1.TerminalRelease,
            ClientMethods.V1.TerminalWaitForExit,
            ClientMethods.V1.TerminalKill,
            ClientMethods.V1.ElicitationCreate,
            ClientMethods.V1.ElicitationComplete,
            MetaMethods.CancelRequest,
        )
    )
}
