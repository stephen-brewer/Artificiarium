package artificiarium.sandbox.mediator

import artificiarium.shared.utils.OsLogger
import artificiarium.sandbox.util.ConcurrentImmutableMap
import com.agentclientprotocol.model.AcpMethod
import com.agentclientprotocol.model.AcpNotification
import com.agentclientprotocol.model.AcpRequest
import com.agentclientprotocol.model.AcpResponse
import com.agentclientprotocol.rpc.ACPJson
import com.agentclientprotocol.rpc.JsonRpcError
import com.agentclientprotocol.rpc.JsonRpcErrorCode
import com.agentclientprotocol.rpc.JsonRpcErrorResponse
import com.agentclientprotocol.rpc.JsonRpcNotification
import com.agentclientprotocol.rpc.JsonRpcRequest
import com.agentclientprotocol.rpc.JsonRpcResponse
import com.agentclientprotocol.rpc.JsonRpcSuccessResponse
import com.agentclientprotocol.rpc.RequestId
import com.agentclientprotocol.rpc.TransportFrame
import com.agentclientprotocol.transport.StdioTransport
import com.agentclientprotocol.transport.Transport
import com.agentclientprotocol.transport.asFrameChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

private val logger = OsLogger("acp-sbx", "mediator")

private val strictJson: Json = Json(ACPJson) { ignoreUnknownKeys = false }

private val EMPTY_PARAMS: JsonElement = JsonObject(emptyMap())

class Mediator(
    parentScope: CoroutineScope,
    ioDispatcher: CoroutineDispatcher,
    client: Connection,
    agent: Connection,
    private val rewriter: MessageRewriter,
) : AutoCloseable {

    class Connection(
        val input: Flow<String>,
        val output: suspend (String) -> Unit,
    )

    internal class Pending(val method: AcpMethod.AcpRequestResponseMethod<*, *>)

    private class Route(
        val name: String,
        val frames: Channel<TransportFrame>,
        val from: Transport,
        val to: Transport,
        val callable: MethodTable,
        val own: ConcurrentImmutableMap<RequestId, Pending>,
        val peer: ConcurrentImmutableMap<RequestId, Pending>,
    )

    private class NotUnderstood(message: String, cause: Throwable) : Exception(message, cause)

    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + job + CoroutineName(Mediator::class.simpleName!!))

    private val clientTransport = StdioTransport(scope, ioDispatcher, client.input, client.output, "mediator-client")
    private val agentTransport = StdioTransport(scope, ioDispatcher, agent.input, agent.output, "mediator-agent")

    private val fromClient = clientTransport.asFrameChannel()
    private val fromAgent = agentTransport.asFrameChannel()

    private val clientRequests = ConcurrentImmutableMap<RequestId, Pending>()
    private val agentRequests = ConcurrentImmutableMap<RequestId, Pending>()

    private val closed = CompletableDeferred<Unit>()

    init {
        job.invokeOnCompletion { close() }
    }

    fun start() {
        check(job.isActive) { "Mediator is closed" }
        clientTransport.start()
        agentTransport.start()
        relay(
            Route(
                "client-to-agent", fromClient, from = clientTransport, to = agentTransport,
                callable = V1MethodTables.agent, own = clientRequests, peer = agentRequests,
            )
        )
        relay(
            Route(
                "agent-to-client", fromAgent, from = agentTransport, to = clientTransport,
                callable = V1MethodTables.client, own = agentRequests, peer = clientRequests,
            )
        )
    }

    private fun relay(route: Route) {
        scope.launch(CoroutineName("${Mediator::class.simpleName!!}.${route.name}")) {
            try {
                for (frame in route.frames) forward(route, frame)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                logger.fault("Relay ${route.name} failed ${e.message}")
            } finally {
                close()
            }
        }
    }

    private suspend fun forward(route: Route, frame: TransportFrame) {
        when (frame) {
            is TransportFrame.Single -> when (val message = frame.message) {
                is JsonRpcRequest -> forwardRequest(route, message)
                is JsonRpcNotification -> forwardNotification(route, message)
                is JsonRpcResponse -> forwardResponse(route, message)
            }

            is TransportFrame.Batch -> {
                logger.error("Relay ${route.name}: dropped a batch of ${frame.entries.size}; batches are not part of ACP")
                reject(route.from, RequestId.Null, error(JsonRpcErrorCode.INVALID_REQUEST, BATCH_NOT_SUPPORTED))
            }

            is TransportFrame.Malformed ->
                if (frame.isResponse) {
                    logger.error("Relay ${route.name}: dropped a malformed response: ${frame.error.message}")
                } else {
                    logger.error("Relay ${route.name}: rejected a malformed frame: ${frame.error.message}")
                    reject(route.from, RequestId.Null, frame.error)
                }
        }
    }

    private suspend fun forwardRequest(route: Route, request: JsonRpcRequest) {
        val id = request.id
        val methodName = request.method.name
        if (id == RequestId.Null) {
            notUnderstood(route, "request", methodName, "the id is null")
            reject(route.from, RequestId.Null, error(JsonRpcErrorCode.INVALID_REQUEST, NULL_REQUEST_ID))
            return
        }
        val method = route.callable.request(methodName)
        if (method == null) {
            notUnderstood(route, "request", methodName, "unknown method")
            reject(route.from, id, error(JsonRpcErrorCode.METHOD_NOT_FOUND))
            return
        }
        val params = try {
            rewriteRequest(method, request.params)
        } catch (e: NotUnderstood) {
            notUnderstood(route, "request", methodName, e.message)
            reject(route.from, id, error(JsonRpcErrorCode.INVALID_PARAMS))
            return
        }
        if (!route.own.addIfAbsent(id, Pending(method))) {
            notUnderstood(route, "request", methodName, "the id $id is already in use")
            reject(route.from, RequestId.Null, error(JsonRpcErrorCode.INVALID_REQUEST, REQUEST_ID_IN_USE))
            return
        }
        route.to.send(TransportFrame.Single(request.copy(params = params)))
    }

    private fun forwardNotification(route: Route, notification: JsonRpcNotification) {
        val methodName = notification.method.name
        val method = route.callable.notification(methodName)
        if (method == null) {
            notUnderstood(route, "notification", methodName, "unknown method")
            return
        }
        val params = try {
            rewriteNotification(method, notification.params)
        } catch (e: NotUnderstood) {
            notUnderstood(route, "notification", methodName, e.message)
            return
        }
        route.to.send(TransportFrame.Single(notification.copy(params = params)))
    }

    private suspend fun forwardResponse(route: Route, response: JsonRpcResponse) {
        val id = response.id
        if (id == RequestId.Null) {
            notUnderstood(route, "response", null, "the id is null")
            return
        }
        val pending = route.peer.take(id)
        if (pending == null) {
            notUnderstood(route, "response", null, "no request $id is in flight")
            return
        }
        when (response) {
            is JsonRpcErrorResponse -> route.to.send(TransportFrame.Single(response))
            is JsonRpcSuccessResponse -> {
                val result = try {
                    rewriteResult(pending.method, response.result)
                } catch (e: NotUnderstood) {
                    notUnderstood(route, "response", pending.method.methodName.name, e.message)
                    reject(route.to, id, error(JsonRpcErrorCode.INTERNAL_ERROR, UNDECODABLE_RESPONSE))
                    return
                }
                route.to.send(TransportFrame.Single(response.copy(result = result)))
            }
        }
    }

    private fun <Req : AcpRequest> rewriteRequest(
        method: AcpMethod.AcpRequestResponseMethod<Req, *>,
        params: JsonElement?,
    ): JsonElement {
        val request = decode(method.requestSerializer, params)
        logger.notice("received request: $request")
        val rewritten = rewriter.request(method, request)
        logger.notice("sending request : $rewritten")
        return encode(method.requestSerializer, rewritten)
    }

    private fun <Resp : AcpResponse> rewriteResult(
        method: AcpMethod.AcpRequestResponseMethod<*, Resp>,
        result: JsonElement,
    ): JsonElement {
        val response = decode(method.responseSerializer, result)
        logger.notice("received response: $response")
        val rewritten = rewriter.response(method, response)
        logger.notice("sending request : $rewritten")
        return encode(method.responseSerializer, rewritten)
    }

    private fun <N : AcpNotification> rewriteNotification(
        method: AcpMethod.AcpNotificationMethod<N>,
        params: JsonElement?,
    ): JsonElement {
        val notification = decode(method.serializer, params)
        logger.notice("received notification: $notification")
        val rewritten = rewriter.notification(method, notification)
        logger.notice("sending notification: $rewritten")
        return encode(method.serializer, rewritten)
    }

    private fun <T> decode(serializer: KSerializer<T>, element: JsonElement?): T = try {
        strictJson.decodeFromJsonElement(serializer, if (element == null || element is JsonNull) EMPTY_PARAMS else element)
    } catch (e: IllegalArgumentException) {
        throw NotUnderstood(e.message ?: "does not decode", e)
    }

    private fun <T> encode(serializer: KSerializer<T>, value: T): JsonElement = strictJson.encodeToJsonElement(serializer, value)

    private fun error(code: JsonRpcErrorCode, message: String = code.message) = JsonRpcError(code.code, message)

    private fun notUnderstood(route: Route, kind: String, method: String?, reason: String?) {
        logger.notice("$UNSUPPORTED_LOG_PREFIX ${route.name} $kind ${method ?: ""}: $reason")
    }

    private fun reject(sender: Transport, id: RequestId, error: JsonRpcError) {
        sender.send(TransportFrame.Single(JsonRpcErrorResponse(id, error)))
    }

    suspend fun awaitClosed() {
        closed.await()
    }

    override fun close() {
        try {
            job.cancel(CancellationException("Mediator closed"))
        } finally {
            try {
                clientTransport.close()
            } finally {
                try {
                    agentTransport.close()
                } finally {
                    closed.complete(Unit)
                }
            }
        }
    }

    internal companion object {
        const val BATCH_NOT_SUPPORTED: String = "Batch requests are not supported"
        const val NULL_REQUEST_ID: String = "Request ID must not be null"
        const val REQUEST_ID_IN_USE: String = "Request ID is already in use"
        const val UNDECODABLE_RESPONSE: String = "The response could not be decoded"
        const val UNSUPPORTED_LOG_PREFIX: String = "unsupported-message"
    }
}
