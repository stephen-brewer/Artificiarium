package artificiarium.shared.io

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.writeString
import platform.posix.close
import platform.posix.pipe
import kotlin.test.Test
import kotlin.test.assertFailsWith

class FdSinkTest {
    @Test
    fun aWriteToAPipeWhoseReaderHasGoneFailsWithAnIOException() {
        val (readEnd, writeEnd) = memScoped {
            val ends = allocArray<IntVar>(2)
            check(pipe(ends) == 0) { "pipe failed" }
            ends[0] to ends[1]
        }
        check(close(readEnd) == 0) { "close failed" }
        val sink = FdSink(writeEnd, ConnectionTarget.CHILD)
        try {
            val buffer = Buffer()
            buffer.writeString("request")
            assertFailsWith<IOException> { sink.write(buffer, buffer.size) }
        } finally {
            sink.close()
        }
    }
}
