package artificiarium.sandboxd

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class StartRequestParsingTest {
    @Test
    fun aCommandWithArgumentsIsTheCommandAndItsArguments() {
        val parsed = assertIs<ParsedStart.Valid>(parseStartRequest("""{"command":["/t/agent","serve","--now"],"sourceDir":"/w/app"}"""))
        assertEquals("/t/agent", parsed.command)
        assertEquals(listOf("serve", "--now"), parsed.args)
    }

    @Test
    fun aCommandAloneHasNoArguments() {
        val parsed = assertIs<ParsedStart.Valid>(parseStartRequest("""{"command":["/t/agent"],"sourceDir":"/w/app"}"""))
        assertEquals(emptyList(), parsed.args)
    }

    @Test
    fun theSourceDirIsKeptWithItsLastSegmentAsTheName() {
        val parsed = assertIs<ParsedStart.Valid>(parseStartRequest("""{"command":["/t/agent"],"sourceDir":"/w/app/"}"""))
        assertEquals("/w/app" to "app", parsed.source.path to parsed.source.name)
    }

    @Test
    fun textThatIsNotJsonIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent"""))
    }

    @Test
    fun aJsonValueThatIsNotAnObjectIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""["/t/agent"]"""))
    }

    @Test
    fun aKeyTheDaemonDoesNotKnowIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent"],"sourceDir":"/w/app","agentRoot":"/etc"}"""))
    }

    @Test
    fun aMissingCommandIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"sourceDir":"/w/app"}"""))
    }

    @Test
    fun aCommandThatIsNotAnArrayIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":"/t/agent","sourceDir":"/w/app"}"""))
    }

    @Test
    fun anEmptyCommandIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":[],"sourceDir":"/w/app"}"""))
    }

    @Test
    fun anElementThatIsANumberIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent",1],"sourceDir":"/w/app"}"""))
    }

    @Test
    fun anElementThatIsNullIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent",null],"sourceDir":"/w/app"}"""))
    }

    @Test
    fun anElementThatIsAnArrayIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent",["serve"]],"sourceDir":"/w/app"}"""))
    }

    @Test
    fun aCommandThatIsNotAnAbsolutePathIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["agent"],"sourceDir":"/w/app"}"""))
    }

    @Test
    fun aCommandWithANulCharacterIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/ag\u0000ent"],"sourceDir":"/w/app"}"""))
    }

    @Test
    fun anArgumentWithANulCharacterIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent","ser\u0000ve"],"sourceDir":"/w/app"}"""))
    }

    @Test
    fun aMissingSourceDirIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent"]}"""))
    }

    @Test
    fun aSourceDirThatIsNotAStringIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent"],"sourceDir":7}"""))
    }

    @Test
    fun aSourceDirThatIsNotAnAbsolutePathIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent"],"sourceDir":"w/app"}"""))
    }

    @Test
    fun aSourceDirThatIsTheFileSystemRootIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent"],"sourceDir":"/"}"""))
    }

    @Test
    fun aSourceDirThatEndsInTwoDotsIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent"],"sourceDir":"/w/app/.."}"""))
    }

    @Test
    fun aSourceDirWithANulCharacterIsInvalid() {
        assertIs<ParsedStart.Invalid>(parseStartRequest("""{"command":["/t/agent"],"sourceDir":"/w/a\u0000pp"}"""))
    }
}
