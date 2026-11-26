package artificiarium.sandboxd

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfigTrustRuleTest {
    private val root = 0u
    private val daemonUser = 501u
    private val anotherUser = 502u

    private fun mode(octal: String): Int = octal.toInt(8)

    private fun trustedAsDefault(owner: UInt, mode: Int) = isTrustedConfigFile(owner, mode, named = false, daemonUid = daemonUser)

    private fun trustedAsNamed(owner: UInt, mode: Int) = isTrustedConfigFile(owner, mode, named = true, daemonUid = daemonUser)

    @Test
    fun theDefaultFileOwnedByRootIsTrusted() {
        assertTrue(trustedAsDefault(root, mode("100644")))
    }

    @Test
    fun theDefaultFileOwnedByTheDaemonsUserIsRefused() {
        assertFalse(trustedAsDefault(daemonUser, mode("100644")))
    }

    @Test
    fun theDefaultFileOwnedByAnotherUserIsRefused() {
        assertFalse(trustedAsDefault(anotherUser, mode("100644")))
    }

    @Test
    fun aNamedFileOwnedByRootIsTrusted() {
        assertTrue(trustedAsNamed(root, mode("100644")))
    }

    @Test
    fun aNamedFileOwnedByTheDaemonsUserIsTrusted() {
        assertTrue(trustedAsNamed(daemonUser, mode("100644")))
    }

    @Test
    fun aNamedFileOwnedByAnotherUserIsRefused() {
        assertFalse(trustedAsNamed(anotherUser, mode("100644")))
    }

    @Test
    fun aFileOnlyItsOwnerCanReadAndWriteIsTrusted() {
        assertTrue(trustedAsDefault(root, mode("100600")))
        assertTrue(trustedAsNamed(daemonUser, mode("100600")))
    }

    @Test
    fun aFileNobodyCanWriteIsTrusted() {
        assertTrue(trustedAsDefault(root, mode("100444")))
        assertTrue(trustedAsNamed(daemonUser, mode("100444")))
    }

    @Test
    fun aFileTheGroupCanWriteIsRefused() {
        assertFalse(trustedAsDefault(root, mode("100664")))
        assertFalse(trustedAsNamed(daemonUser, mode("100664")))
    }

    @Test
    fun aFileOthersCanWriteIsRefused() {
        assertFalse(trustedAsDefault(root, mode("100646")))
        assertFalse(trustedAsNamed(daemonUser, mode("100646")))
    }

    @Test
    fun aDirectoryIsRefused() {
        assertFalse(trustedAsDefault(root, mode("040644")))
        assertFalse(trustedAsNamed(daemonUser, mode("040644")))
    }

    @Test
    fun aSymbolicLinkIsRefused() {
        assertFalse(trustedAsDefault(root, mode("120644")))
        assertFalse(trustedAsNamed(daemonUser, mode("120644")))
    }

    @Test
    fun aFifoIsRefused() {
        assertFalse(trustedAsDefault(root, mode("010644")))
        assertFalse(trustedAsNamed(daemonUser, mode("010644")))
    }

    @Test
    fun aSocketIsRefused() {
        assertFalse(trustedAsDefault(root, mode("140644")))
        assertFalse(trustedAsNamed(daemonUser, mode("140644")))
    }

    @Test
    fun aCharacterDeviceIsRefused() {
        assertFalse(trustedAsDefault(root, mode("020644")))
        assertFalse(trustedAsNamed(daemonUser, mode("020644")))
    }

    @Test
    fun aBlockDeviceIsRefused() {
        assertFalse(trustedAsDefault(root, mode("060644")))
        assertFalse(trustedAsNamed(daemonUser, mode("060644")))
    }
}
