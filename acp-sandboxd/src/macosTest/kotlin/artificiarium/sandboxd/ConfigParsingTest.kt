package artificiarium.sandboxd

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ConfigParsingTest {
    @Test
    fun theFourRequiredKeysMakeAConfigWithNoEnvironmentAndNoAllowedSites() {
        assertEquals(
            Config(
                allowedGroup = "staff",
                acpSessionPath = "/t/acp-session",
                projectsRoot = "/t/projects",
                env = emptyMap(),
                allowedSites = emptyList(),
                proxyPort = 8080,
            ),
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":8080}"""),
        )
    }

    @Test
    fun theEnvironmentIsKeptAsWritten() {
        val config = parseConfig(
            """{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":8080,""" +
                """"env":{"LANG":"C","Mixed_Case":"a b"}}""",
        )
        assertEquals(mapOf("LANG" to "C", "Mixed_Case" to "a b"), config.env)
    }

    @Test
    fun allowedSitesAreKeptInLowerCase() {
        val config = parseConfig(
            """{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":8080,""" +
                """"allowedSites":["Example.COM","api.example.org"]}""",
        )
        assertEquals(listOf("example.com", "api.example.org"), config.allowedSites)
    }

    @Test
    fun commentsAndATrailingCommaAreAccepted() {
        val config = parseConfig(
            """
            {
                // who may use the daemon
                "allowedGroup": "staff",
                "acpSessionPath": "/t/acp-session", /* the session */
                "projectsRoot": "/t/projects",
                "proxyPort": 8080,
            }
            """.trimIndent(),
        )
        assertEquals("staff", config.allowedGroup)
    }

    @Test
    fun theLowestPortIsAccepted() {
        assertEquals(
            1,
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":1}""").proxyPort,
        )
    }

    @Test
    fun theHighestPortIsAccepted() {
        assertEquals(
            65535,
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":65535}""").proxyPort,
        )
    }

    @Test
    fun textThatIsNotJsonIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":8080""")
        }
    }

    @Test
    fun aKeyTheDaemonDoesNotKnowIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig(
                """{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":8080,"allowedCommands":[]}""",
            )
        }
    }

    @Test
    fun aMissingAllowedGroupIsRefused() {
        assertFailsWith<ConfigException> { parseConfig("""{"acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":8080}""") }
    }

    @Test
    fun aMissingSessionPathIsRefused() {
        assertFailsWith<ConfigException> { parseConfig("""{"allowedGroup":"staff","projectsRoot":"/t/projects","proxyPort":8080}""") }
    }

    @Test
    fun aMissingProjectsRootIsRefused() {
        assertFailsWith<ConfigException> { parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","proxyPort":8080}""") }
    }

    @Test
    fun aMissingProxyPortIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects"}""")
        }
    }

    @Test
    fun aBlankAllowedGroupIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":" ","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":8080}""")
        }
    }

    @Test
    fun aBlankSessionPathIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":" ","projectsRoot":"/t/projects","proxyPort":8080}""")
        }
    }

    @Test
    fun aSessionPathThatIsNotAbsoluteIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"bin/acp-session","projectsRoot":"/t/projects","proxyPort":8080}""")
        }
    }

    @Test
    fun aSessionPathWithANulCharacterIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp\u0000-session","projectsRoot":"/t/projects","proxyPort":8080}""")
        }
    }

    @Test
    fun aBlankProjectsRootIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":" ","proxyPort":8080}""")
        }
    }

    @Test
    fun aProjectsRootThatIsNotAbsoluteIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"t/projects","proxyPort":8080}""")
        }
    }

    @Test
    fun aProjectsRootWithANulCharacterIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/pro\u0000jects","proxyPort":8080}""")
        }
    }

    @Test
    fun aProjectsRootWithATwoDotSegmentIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects/../etc","proxyPort":8080}""")
        }
    }

    @Test
    fun anAllowedSiteThatIsNotAHostNameIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig(
                """{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":8080,"allowedSites":["*.example.com"]}""",
            )
        }
    }

    @Test
    fun portZeroIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":0}""")
        }
    }

    @Test
    fun aPortAboveTheHighestIsRefused() {
        assertFailsWith<ConfigException> {
            parseConfig("""{"allowedGroup":"staff","acpSessionPath":"/t/acp-session","projectsRoot":"/t/projects","proxyPort":65536}""")
        }
    }
}
