package artificiarium.shared.utils

import kotlin.test.Test
import kotlin.test.assertEquals

class LogLineTest {
    @Test
    fun ordinaryTextIsNotChanged() {
        assertEquals("spawn uid=501 for /t/agent --flag", sanitizeForLog("spawn uid=501 for /t/agent --flag"))
    }

    @Test
    fun textOutsideAsciiIsNotChanged() {
        assertEquals("café 日本", sanitizeForLog("café 日本"))
    }

    @Test
    fun aNewlineBecomesTheTwoCharactersBackslashN() {
        assertEquals("one\\ntwo", sanitizeForLog("one\ntwo"))
    }

    @Test
    fun aCarriageReturnBecomesTheTwoCharactersBackslashR() {
        assertEquals("one\\rtwo", sanitizeForLog("one\rtwo"))
    }

    @Test
    fun aTabBecomesAQuestionMark() {
        assertEquals("one?two", sanitizeForLog("one\ttwo"))
    }

    @Test
    fun aNulCharacterBecomesAQuestionMark() {
        assertEquals("one?two", sanitizeForLog("one\u0000two"))
    }

    @Test
    fun anEscapeCharacterBecomesAQuestionMark() {
        assertEquals("one?[31mtwo", sanitizeForLog("one\u001b[31mtwo"))
    }

    @Test
    fun theDeleteCharacterBecomesAQuestionMark() {
        assertEquals("one?two", sanitizeForLog("one\u007ftwo"))
    }

    @Test
    fun aMessageWithANewlineStaysOnOneLine() {
        assertEquals(
            "acp-sandboxd: 2023-11-14T22:13:20Z rejected\\nacp-sandboxd: forged\n",
            logLine("acp-sandboxd", "rejected\nacp-sandboxd: forged", 1700000000),
        )
    }
}
