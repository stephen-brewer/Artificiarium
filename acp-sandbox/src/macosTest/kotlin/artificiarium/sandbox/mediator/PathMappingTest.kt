package artificiarium.sandbox.mediator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PathMappingTest {
    private val mapping = PathMapping(clientRoot = "/editor/work/project", agentRoot = "/agent/clone")

    @Test
    fun aPathInsideTheClientRootIsMovedUnderTheAgentRoot() {
        assertEquals("/agent/clone/src/Main.kt", mapping.toAgent("/editor/work/project/src/Main.kt"))
    }

    @Test
    fun aPathInsideTheAgentRootIsMovedUnderTheClientRoot() {
        assertEquals("/editor/work/project/src/Main.kt", mapping.toClient("/agent/clone/src/Main.kt"))
    }

    @Test
    fun theClientRootItselfBecomesTheAgentRoot() {
        assertEquals("/agent/clone", mapping.toAgent("/editor/work/project"))
    }

    @Test
    fun theAgentRootItselfBecomesTheClientRoot() {
        assertEquals("/editor/work/project", mapping.toClient("/agent/clone"))
    }

    @Test
    fun aPathOutsideTheClientRootIsNotChanged() {
        assertEquals("/editor/work/other/src/Main.kt", mapping.toAgent("/editor/work/other/src/Main.kt"))
    }

    @Test
    fun aPathOutsideTheAgentRootIsNotChanged() {
        assertEquals("/agent/other/src/Main.kt", mapping.toClient("/agent/other/src/Main.kt"))
    }

    @Test
    fun aDirectoryWhoseNameOnlyStartsWithTheRootsLastSegmentIsOutsideTheRoot() {
        assertEquals("/editor/work/project-two/a", mapping.toAgent("/editor/work/project-two/a"))
    }

    @Test
    fun aRelativePathIsNotChanged() {
        assertEquals("src/Main.kt", mapping.toAgent("src/Main.kt"))
    }

    @Test
    fun aTrailingSlashOnThePathIsDropped() {
        assertEquals("/agent/clone/src", mapping.toAgent("/editor/work/project/src/"))
    }

    @Test
    fun aDoubledSlashInThePathIsIgnored() {
        assertEquals("/agent/clone/src/Main.kt", mapping.toAgent("/editor/work//project/src//Main.kt"))
    }

    @Test
    fun aTrailingSlashOnARootMakesNoDifference() {
        val withSlashes = PathMapping(clientRoot = "/editor/work/project/", agentRoot = "/agent/clone/")
        assertEquals("/agent/clone/src", withSlashes.toAgent("/editor/work/project/src"))
    }

    @Test
    fun dotDotIsMappedAsWrittenAndNotResolved() {
        assertEquals("/agent/clone/../secret", mapping.toAgent("/editor/work/project/../secret"))
    }

    @Test
    fun aClientRootThatIsNotAbsoluteIsRefused() {
        assertFailsWith<IllegalArgumentException> { PathMapping(clientRoot = "editor/project", agentRoot = "/agent/clone") }
    }

    @Test
    fun anAgentRootThatIsNotAbsoluteIsRefused() {
        assertFailsWith<IllegalArgumentException> { PathMapping(clientRoot = "/editor/work/project", agentRoot = "agent/clone") }
    }

    @Test
    fun anEmptyRootIsRefused() {
        assertFailsWith<IllegalArgumentException> { PathMapping(clientRoot = "", agentRoot = "/agent/clone") }
    }
}
