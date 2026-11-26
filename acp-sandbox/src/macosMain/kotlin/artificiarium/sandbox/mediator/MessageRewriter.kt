package artificiarium.sandbox.mediator

import com.agentclientprotocol.model.AcpMethod
import com.agentclientprotocol.model.AcpNotification
import com.agentclientprotocol.model.AcpRequest
import com.agentclientprotocol.model.AcpResponse

interface MessageRewriter {
    fun <Req : AcpRequest> request(
        method: AcpMethod.AcpRequestResponseMethod<Req, *>,
        request: Req,
    ): Req

    fun <Resp : AcpResponse> response(
        method: AcpMethod.AcpRequestResponseMethod<*, Resp>,
        response: Resp,
    ): Resp

    fun <N : AcpNotification> notification(
        method: AcpMethod.AcpNotificationMethod<N>,
        notification: N,
    ): N

    companion object {
        val Identity: MessageRewriter = object : MessageRewriter {
            override fun <Req : AcpRequest> request(
                method: AcpMethod.AcpRequestResponseMethod<Req, *>,
                request: Req,
            ): Req = request

            override fun <Resp : AcpResponse> response(
                method: AcpMethod.AcpRequestResponseMethod<*, Resp>,
                response: Resp,
            ): Resp = response

            override fun <N : AcpNotification> notification(
                method: AcpMethod.AcpNotificationMethod<N>,
                notification: N,
            ): N = notification
        }
    }
}
