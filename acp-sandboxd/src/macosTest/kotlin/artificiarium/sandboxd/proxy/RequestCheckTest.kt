package artificiarium.sandboxd.proxy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class RequestCheckTest {
    private val allowed = setOf("api.example.com")

    @Test
    fun aConnectToAnAllowedHostOnPort443IsAllowed() {
        assertEquals(RequestVerdict.Allow("api.example.com", 443), checkRequest("CONNECT", "api.example.com:443", allowed))
    }

    @Test
    fun theHostIsComparedInLowerCase() {
        assertEquals(RequestVerdict.Allow("api.example.com", 443), checkRequest("CONNECT", "API.Example.COM:443", allowed))
    }

    @Test
    fun aMethodOtherThanConnectIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("GET", "api.example.com:443", allowed))
    }

    @Test
    fun aLowerCaseConnectIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("connect", "api.example.com:443", allowed))
    }

    @Test
    fun aHostThatIsNotInTheListIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "other.example.com:443", allowed))
    }

    @Test
    fun aHostThatOnlyEndsWithAnAllowedNameIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "evil-api.example.com:443", allowed))
    }

    @Test
    fun anEmptyListDeniesEveryHost() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "api.example.com:443", emptySet()))
    }

    @Test
    fun anotherPortIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "api.example.com:80", allowed))
    }

    @Test
    fun aTargetWithoutAPortIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "api.example.com", allowed))
    }

    @Test
    fun aTargetWithoutAHostIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", ":443", allowed))
    }

    @Test
    fun anEmptyPortIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "api.example.com:", allowed))
    }

    @Test
    fun aPortNameIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "api.example.com:https", allowed))
    }

    @Test
    fun aPortWithASignIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "api.example.com:+443", allowed))
    }

    @Test
    fun aPortInHexadecimalIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "api.example.com:0x1BB", allowed))
    }

    @Test
    fun aPortOfMoreThanFiveDigitsIsDenied() {
        assertIs<RequestVerdict.Deny>(checkRequest("CONNECT", "api.example.com:000443", allowed))
    }
}
