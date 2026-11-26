package artificiarium.session

import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.parse
import kotlin.test.Test
import kotlin.test.assertFailsWith

class AcpSessionTest {
    @Test
    fun aMissingAgentCommandIsAUsageError() {
        assertFailsWith<UsageError> { AcpSession { _, _ -> }.parse(emptyArray()) }
    }
}
