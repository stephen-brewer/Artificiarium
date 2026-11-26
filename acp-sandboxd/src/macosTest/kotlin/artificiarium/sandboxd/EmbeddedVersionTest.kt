package artificiarium.sandboxd

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class EmbeddedVersionTest {
    private fun le32(value: Long) = ByteArray(4) { (value shr (8 * it)).toByte() }

    private fun le64(value: Long) = ByteArray(8) { (value shr (8 * it)).toByte() }

    private fun name(text: String) = text.encodeToByteArray().copyOf(16)

    private fun header(commands: Long, magic: Long = 0xfeedfacfL) = le32(magic) + ByteArray(12) + le32(commands) + ByteArray(12)

    private fun section(sectionName: String, segmentName: String, size: Long, offset: Long) =
        name(sectionName) + name(segmentName) + ByteArray(8) + le64(size) + le32(offset) + ByteArray(28)

    private fun segment(vararg sections: ByteArray, declaredSections: Long = sections.size.toLong()) =
        le32(0x19) + le32(72L + 80L * sections.size) + ByteArray(56) + le32(declaredSections) + ByteArray(4) +
            sections.fold(ByteArray(0)) { all, one -> all + one }

    private fun otherCommand() = le32(0x2) + le32(24) + ByteArray(16)

    private val infoPlist = section("__info_plist", "__TEXT", size = 300, offset = 4096)

    @Test
    fun theSectionsOffsetAndSizeAreFound() {
        val location = locateInfoPlist(header(commands = 1) + segment(infoPlist))
        assertEquals(4096L, location.offset)
        assertEquals(300L, location.size)
    }

    @Test
    fun theSectionIsFoundAfterOtherSectionsOfItsSegment() {
        val location = locateInfoPlist(header(commands = 1) + segment(section("__text", "__TEXT", size = 10, offset = 20), infoPlist))
        assertEquals(4096L, location.offset)
    }

    @Test
    fun theSectionIsFoundAfterALoadCommandThatIsNotASegment() {
        val location = locateInfoPlist(header(commands = 2) + otherCommand() + segment(infoPlist))
        assertEquals(4096L, location.offset)
    }

    @Test
    fun aFileWithoutTheSectionIsUnreadable() {
        assertFailsWith<VersionUnreadable> { locateInfoPlist(header(commands = 1) + segment(section("__text", "__TEXT", size = 10, offset = 20))) }
    }

    @Test
    fun aSectionOfThatNameInAnotherSegmentDoesNotCount() {
        assertFailsWith<VersionUnreadable> {
            locateInfoPlist(header(commands = 1) + segment(section("__info_plist", "__DATA", size = 300, offset = 4096)))
        }
    }

    @Test
    fun fewerBytesThanAHeaderAreUnreadable() {
        assertFailsWith<VersionUnreadable> { locateInfoPlist(ByteArray(3)) }
    }

    @Test
    fun anotherMagicNumberIsUnreadable() {
        assertFailsWith<VersionUnreadable> { locateInfoPlist(header(commands = 1, magic = 0xbebafecaL) + segment(infoPlist)) }
    }

    @Test
    fun moreLoadCommandsThanAreThereAreUnreadable() {
        assertFailsWith<VersionUnreadable> { locateInfoPlist(header(commands = 2) + otherCommand()) }
    }

    @Test
    fun anImplausibleNumberOfLoadCommandsIsUnreadable() {
        assertFailsWith<VersionUnreadable> { locateInfoPlist(header(commands = 4097) + segment(infoPlist)) }
    }

    @Test
    fun aLoadCommandSmallerThanItsOwnHeaderIsUnreadable() {
        assertFailsWith<VersionUnreadable> { locateInfoPlist(header(commands = 2) + le32(0x2) + le32(4) + segment(infoPlist)) }
    }

    @Test
    fun aLoadCommandThatRunsPastTheBytesReadIsUnreadable() {
        assertFailsWith<VersionUnreadable> { locateInfoPlist(header(commands = 1) + le32(0x2) + le32(4096) + ByteArray(16)) }
    }

    @Test
    fun aSegmentThatListsMoreSectionsThanItHoldsIsUnreadable() {
        assertFailsWith<VersionUnreadable> {
            locateInfoPlist(header(commands = 1) + segment(section("__text", "__TEXT", size = 10, offset = 20), declaredSections = 2))
        }
    }

    @Test
    fun theBundleVersionIsReadFromThePropertyList() {
        val plist = """
            <plist version="1.0"><dict>
                <key>CFBundleShortVersionString</key><string>1.0</string>
                <key>CFBundleVersion</key><string>2026.320.101118</string>
            </dict></plist>
        """.trimIndent()
        assertEquals("2026.320.101118", bundleVersionOf(plist.encodeToByteArray()))
    }

    @Test
    fun spaceAroundTheVersionAndBetweenTheTagsIsIgnored() {
        val plist = "<dict><key> CFBundleVersion </key>\n    <string> 2026.320.101118 </string></dict>"
        assertEquals("2026.320.101118", bundleVersionOf(plist.encodeToByteArray()))
    }

    @Test
    fun aPropertyListWithoutABundleVersionIsUnreadable() {
        val plist = "<dict><key>CFBundleShortVersionString</key><string>1.0</string></dict>"
        assertFailsWith<VersionUnreadable> { bundleVersionOf(plist.encodeToByteArray()) }
    }

    @Test
    fun anEmptyBundleVersionIsUnreadable() {
        val plist = "<dict><key>CFBundleVersion</key><string></string></dict>"
        assertFailsWith<VersionUnreadable> { bundleVersionOf(plist.encodeToByteArray()) }
    }
}
