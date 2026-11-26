rootProject.name = "Artificiarium"

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

include(":acp-protocol", ":acp-sandbox", ":acp-sandboxd", ":acp-session", ":acp-end2end", ":acp-shared")
