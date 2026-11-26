package artificiarium.sandbox.mediator

import com.agentclientprotocol.model.AcpMethod.AcpNotificationMethod
import com.agentclientprotocol.model.AcpMethod.AcpRequestResponseMethod
import com.agentclientprotocol.model.AcpNotification
import com.agentclientprotocol.model.AcpRequest
import com.agentclientprotocol.model.AcpResponse
import com.agentclientprotocol.model.CancelNotification
import com.agentclientprotocol.model.InitializeRequest
import com.agentclientprotocol.model.InitializeResponse
import com.agentclientprotocol.model.NewSessionRequest

class ReWriter(
    private val paths: PathMapping,
) : MessageRewriter {
    override fun <Req : AcpRequest> request(
        method: AcpRequestResponseMethod<Req, *>,
        request: Req,
    ): Req {
        return when (request) {
            is InitializeRequest -> {
                val disabledFs = request.clientCapabilities.fs?.copy(readTextFile = false, writeTextFile = false)
                val disabledFsTerminal = request.clientCapabilities.copy(
                    terminal = false,
                    fs = disabledFs,
                )
                @Suppress("UNCHECKED_CAST")
                request.copy(clientCapabilities = disabledFsTerminal) as Req
            }
            is NewSessionRequest -> {
                val cwd = paths.toAgent(request.cwd)
                @Suppress("UNCHECKED_CAST")
                request.copy(cwd = cwd) as Req
            }
            else -> request
        }
    }

    override fun <Resp : AcpResponse> response(
        method: AcpRequestResponseMethod<*, Resp>,
        response: Resp,
    ): Resp {
        return when (response) {
            is InitializeResponse -> { response }
            else -> response
        }
    }

    override fun <N : AcpNotification> notification(
        method: AcpNotificationMethod<N>,
        notification: N,
    ): N {
        return when (notification) {
            is CancelNotification -> { notification }
            else -> notification
        }
    }
}