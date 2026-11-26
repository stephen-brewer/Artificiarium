package artificiarium.sandboxd

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

class AgentRootTest {
    private fun source(text: String): SourceDir = assertIs<ParsedSourceDir.Valid>(parseSourceDir(text)).source

    @Test
    fun theHashIsSha256InLowerCaseHex() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256Hex("abc"))
    }

    @Test
    fun theAgentRootIsTheLastSegmentAndTwelveHashCharactersUnderTheProjectsRoot() {
        assertEquals("/t/projects/app-" + sha256Hex("/w/app").take(12), agentRoot("/t/projects", source("/w/app")))
    }

    @Test
    fun aTrailingSlashOnTheSourceDirChangesNothing() {
        assertEquals(agentRoot("/t/projects", source("/w/app")), agentRoot("/t/projects", source("/w/app/")))
    }

    @Test
    fun aRepeatedSlashInTheSourceDirChangesNothing() {
        assertEquals(agentRoot("/t/projects", source("/w/app")), agentRoot("/t/projects", source("//w//app")))
    }

    @Test
    fun aTrailingSlashOnTheProjectsRootChangesNothing() {
        assertEquals(agentRoot("/t/projects", source("/w/app")), agentRoot("/t/projects/", source("/w/app")))
    }

    @Test
    fun twoSourceDirsWithTheSameLastSegmentGetDifferentAgentRoots() {
        assertNotEquals(agentRoot("/t/projects", source("/w/app")), agentRoot("/t/projects", source("/v/app")))
    }

    @Test
    fun aSourceDirThatIsNotAbsoluteIsRefused() {
        assertIs<ParsedSourceDir.Invalid>(parseSourceDir("w/app"))
    }

    @Test
    fun theFileSystemRootIsRefused() {
        assertIs<ParsedSourceDir.Invalid>(parseSourceDir("/"))
    }

    @Test
    fun aSourceDirThatEndsInTwoDotsIsRefused() {
        assertIs<ParsedSourceDir.Invalid>(parseSourceDir("/w/app/.."))
    }

    @Test
    fun aSourceDirThatEndsInOneDotIsRefused() {
        assertIs<ParsedSourceDir.Invalid>(parseSourceDir("/w/app/."))
    }

    @Test
    fun theAcceptingReplyIsZeroAndThenTheAgentRootAsJson() {
        assertEquals("0\n{\"agentRoot\":\"/t/projects/a \\\"b\\\"\"}\n", startAccepted("/t/projects/a \"b\"").decodeToString())
    }
}
