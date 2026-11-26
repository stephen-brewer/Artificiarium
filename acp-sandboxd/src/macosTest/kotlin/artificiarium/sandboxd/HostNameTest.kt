package artificiarium.sandboxd

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HostNameTest {
    @Test
    fun aPlainNameIsAccepted() {
        assertEquals("api.example.com", hostNameOrNull("api.example.com"))
    }

    @Test
    fun upperCaseIsLowered() {
        assertEquals("api.example.com", hostNameOrNull("API.Example.COM"))
    }

    @Test
    fun aSingleLabelIsAccepted() {
        assertEquals("localhost", hostNameOrNull("localhost"))
    }

    @Test
    fun digitsAndInnerHyphensAreAccepted() {
        assertEquals("a-1.b2.example", hostNameOrNull("a-1.b2.example"))
    }

    @Test
    fun aLabelOf63CharactersIsAccepted() {
        val label = "a".repeat(63)
        assertEquals("$label.com", hostNameOrNull("$label.com"))
    }

    @Test
    fun aLabelOf64CharactersIsRefused() {
        assertNull(hostNameOrNull("a".repeat(64) + ".com"))
    }

    @Test
    fun aNameOf253CharactersIsAccepted() {
        val name = List(4) { "a".repeat(62) }.joinToString(".") + ".b"
        assertEquals(name, hostNameOrNull(name))
    }

    @Test
    fun aNameOf254CharactersIsRefused() {
        assertNull(hostNameOrNull(List(4) { "a".repeat(62) }.joinToString(".") + ".bb"))
    }

    @Test
    fun theEmptyStringIsRefused() {
        assertNull(hostNameOrNull(""))
    }

    @Test
    fun aWildcardIsRefused() {
        assertNull(hostNameOrNull("*.example.com"))
    }

    @Test
    fun aNameWithAPortIsRefused() {
        assertNull(hostNameOrNull("example.com:443"))
    }

    @Test
    fun aNameWithAPathIsRefused() {
        assertNull(hostNameOrNull("example.com/index"))
    }

    @Test
    fun aNameWithASpaceIsRefused() {
        assertNull(hostNameOrNull("example .com"))
    }

    @Test
    fun aTrailingDotIsRefused() {
        assertNull(hostNameOrNull("example.com."))
    }

    @Test
    fun anEmptyLabelIsRefused() {
        assertNull(hostNameOrNull("example..com"))
    }

    @Test
    fun aLabelThatStartsWithAHyphenIsRefused() {
        assertNull(hostNameOrNull("-example.com"))
    }

    @Test
    fun aLabelThatEndsWithAHyphenIsRefused() {
        assertNull(hostNameOrNull("example-.com"))
    }

    @Test
    fun aLetterOutsideAsciiIsRefused() {
        assertNull(hostNameOrNull("exämple.com"))
    }

    @Test
    fun anUnderscoreIsRefused() {
        assertNull(hostNameOrNull("my_host.example.com"))
    }
}
