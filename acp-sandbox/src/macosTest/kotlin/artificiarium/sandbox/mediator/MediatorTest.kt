package artificiarium.sandbox.mediator

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class MediatorTest {
    private class Side {
        private val incoming = Channel<String>(Channel.UNLIMITED)
        private val outgoing = Channel<String>(Channel.UNLIMITED)
        private val readingStopped = CompletableDeferred<Unit>()
        val connection = Mediator.Connection(incoming.receiveAsFlow().onCompletion { readingStopped.complete(Unit) }) { outgoing.send(it) }

        fun send(line: String) {
            incoming.trySend(line)
        }

        fun leave() {
            incoming.close()
        }

        suspend fun awaitReadingStopped() = readingStopped.await()

        suspend fun next(): JsonObject = Json.parseToJsonElement(outgoing.receive()).jsonObject
    }

    private fun mediated(test: suspend (editor: Side, agent: Side) -> Unit) = runBlocking {
        val editor = Side()
        val agent = Side()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val mediator = Mediator(scope, Dispatchers.Default, editor.connection, agent.connection, MessageRewriter.Identity)
        mediator.start()
        try {
            withTimeout(20.seconds) { test(editor, agent) }
        } finally {
            mediator.close()
            scope.cancel()
        }
    }

    private fun initialize(id: Int) = """{"jsonrpc":"2.0","id":$id,"method":"initialize","params":{"protocolVersion":1}}"""

    private fun initialized(id: Int) = """{"jsonrpc":"2.0","id":$id,"result":{"protocolVersion":1}}"""

    private fun errorCode(message: JsonObject) = message.getValue("error").jsonObject["code"]

    @Test
    fun aRequestTheMediatorUnderstandsReachesTheAgent() = mediated { editor, agent ->
        editor.send(initialize(id = 1))
        assertEquals(JsonPrimitive("initialize"), agent.next()["method"])
    }

    @Test
    fun aRequestKeepsItsId() = mediated { editor, agent ->
        editor.send(initialize(id = 41))
        assertEquals(JsonPrimitive(41), agent.next()["id"])
    }

    @Test
    fun theAnswerToARequestReachesTheEditor() = mediated { editor, agent ->
        editor.send(initialize(id = 1))
        agent.next()
        agent.send(initialized(id = 1))
        assertEquals(JsonPrimitive(1), editor.next().getValue("result").jsonObject["protocolVersion"])
    }

    @Test
    fun anErrorAnswerIsPassedOnAsItIs() = mediated { editor, agent ->
        editor.send(initialize(id = 1))
        agent.next()
        agent.send("""{"jsonrpc":"2.0","id":1,"error":{"code":-32000,"message":"refused by this test"}}""")
        assertEquals(JsonPrimitive(-32000), errorCode(editor.next()))
    }

    @Test
    fun aRequestWithAnUnknownMethodIsAnsweredWithMethodNotFound() = mediated { editor, _ ->
        editor.send("""{"jsonrpc":"2.0","id":7,"method":"no/such-method","params":{}}""")
        assertEquals(JsonPrimitive(-32601), errorCode(editor.next()))
    }

    @Test
    fun theAnswerToARequestThatIsNotUnderstoodCarriesItsId() = mediated { editor, _ ->
        editor.send("""{"jsonrpc":"2.0","id":7,"method":"no/such-method","params":{}}""")
        assertEquals(JsonPrimitive(7), editor.next()["id"])
    }

    @Test
    fun aRequestWithAnUnknownMethodDoesNotReachTheAgent() = mediated { editor, agent ->
        editor.send("""{"jsonrpc":"2.0","id":7,"method":"no/such-method","params":{}}""")
        editor.send(initialize(id = 8))
        assertEquals(JsonPrimitive(8), agent.next()["id"])
    }

    @Test
    fun aRequestWithAFieldItsTypeDoesNotHaveIsAnsweredWithInvalidParams() = mediated { editor, _ ->
        editor.send("""{"jsonrpc":"2.0","id":7,"method":"initialize","params":{"protocolVersion":1,"surprise":true}}""")
        assertEquals(JsonPrimitive(-32602), errorCode(editor.next()))
    }

    @Test
    fun aRequestWithoutAFieldItsTypeNeedsIsAnsweredWithInvalidParams() = mediated { editor, _ ->
        editor.send("""{"jsonrpc":"2.0","id":7,"method":"initialize","params":{}}""")
        assertEquals(JsonPrimitive(-32602), errorCode(editor.next()))
    }

    @Test
    fun aRequestWhoseParamsDoNotDecodeDoesNotReachTheAgent() = mediated { editor, agent ->
        editor.send("""{"jsonrpc":"2.0","id":7,"method":"initialize","params":{}}""")
        editor.send(initialize(id = 8))
        assertEquals(JsonPrimitive(8), agent.next()["id"])
    }

    @Test
    fun aMethodOnlyAnEditorMayCallIsNotFoundWhenTheAgentCallsIt() = mediated { _, agent ->
        agent.send(initialize(id = 5))
        assertEquals(JsonPrimitive(-32601), errorCode(agent.next()))
    }

    @Test
    fun aSecondRequestWithAnIdStillInFlightIsRejectedWithANullId() = mediated { editor, _ ->
        editor.send(initialize(id = 1))
        editor.send(initialize(id = 1))
        val rejection = editor.next()
        assertEquals(JsonPrimitive(-32600), errorCode(rejection))
        assertEquals(JsonNull, rejection["id"])
    }

    @Test
    fun aNotificationWithAnUnknownMethodDoesNotReachTheAgent() = mediated { editor, agent ->
        editor.send("""{"jsonrpc":"2.0","method":"no/such-method","params":{}}""")
        editor.send(initialize(id = 8))
        assertEquals(JsonPrimitive(8), agent.next()["id"])
    }

    @Test
    fun aNotificationWithAnUnknownMethodIsNotAnswered() = mediated { editor, agent ->
        editor.send("""{"jsonrpc":"2.0","method":"no/such-method","params":{}}""")
        editor.send(initialize(id = 8))
        agent.next()
        agent.send(initialized(id = 8))
        assertEquals(JsonPrimitive(8), editor.next()["id"])
    }

    @Test
    fun aResponseNoRequestIsWaitingForDoesNotReachTheEditor() = mediated { editor, agent ->
        agent.send(initialized(id = 99))
        editor.send(initialize(id = 1))
        agent.next()
        agent.send(initialized(id = 1))
        assertEquals(JsonPrimitive(1), editor.next()["id"])
    }

    @Test
    fun aResultThatDoesNotDecodeBecomesAnInternalErrorForTheEditor() = mediated { editor, agent ->
        editor.send(initialize(id = 1))
        agent.next()
        agent.send("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":1,"surprise":true}}""")
        val answer = editor.next()
        assertEquals(JsonPrimitive(-32603), errorCode(answer))
        assertEquals(JsonPrimitive(1), answer["id"])
    }

    @Test
    fun whenTheEditorGoesAwayTheMediatorStopsReadingTheAgent() = mediated { editor, agent ->
        editor.leave()
        agent.awaitReadingStopped()
    }

    @Test
    fun whenTheAgentGoesAwayTheMediatorStopsReadingTheEditor() = mediated { editor, agent ->
        agent.leave()
        editor.awaitReadingStopped()
    }

    @Test
    fun aBatchIsRejectedWithInvalidRequestAndANullId() = mediated { editor, _ ->
        editor.send("[" + initialize(id = 1) + "]")
        val rejection = editor.next()
        assertEquals(JsonPrimitive(-32600), errorCode(rejection))
        assertEquals(JsonNull, rejection["id"])
    }

    @Test
    fun aBatchDoesNotReachTheAgent() = mediated { editor, agent ->
        editor.send("[" + initialize(id = 1) + "]")
        editor.send(initialize(id = 8))
        assertEquals(JsonPrimitive(8), agent.next()["id"])
    }

    @Test
    fun aLineThatIsNotJsonIsRejectedWithANullId() = mediated { editor, _ ->
        editor.send("this is not JSON")
        assertEquals(JsonNull, editor.next()["id"])
    }

    @Test
    fun aLineThatIsNotJsonDoesNotReachTheAgent() = mediated { editor, agent ->
        editor.send("this is not JSON")
        editor.send(initialize(id = 8))
        assertEquals(JsonPrimitive(8), agent.next()["id"])
    }
}
