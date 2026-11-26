package artificiarium.end2end

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DaemonRefusesToStartJourneyTest {
    @Test
    fun aConfigTheDaemonCannotAcceptStopsItWithAConfigurationErrorAndAMessage() = journey {
        val daemon = startDaemonProcess(configWith(proxyPort = 0))

        assertEquals(78, daemon.exitCode())
        assertTrue(daemon.errors().isNotBlank(), "the daemon wrote nothing to stderr")
    }

    @Test
    fun anArgumentTheDaemonDoesNotKnowStopsItWithAUsageErrorAndAMessage() = journey {
        val daemon = startDaemonProcess(configWith(), "--no-such-option")

        assertEquals(64, daemon.exitCode())
        assertTrue(daemon.errors().isNotBlank(), "the daemon wrote nothing to stderr")
    }
}
