import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeLink

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    compilerOptions {
        optIn.add("kotlin.experimental.ExperimentalNativeApi")
        optIn.add("kotlinx.cinterop.ExperimentalForeignApi")
    }

    jvm()

    macosArm64 {
        binaries {
            executable("fakeAgent", listOf(NativeBuildType.DEBUG)) {
                entryPoint = "artificiarium.end2end.fakeagent.main"
                baseName = "acp-fake-agent"
            }
        }
    }

    sourceSets {
        macosMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.serialization.json)
            runtimeOnly(libs.junit.platform.launcher)
        }
    }
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
    dependsOn(
        ":acp-sandbox:linkDebugExecutableMacosArm64",
        ":acp-sandboxd:linkDebugExecutableMacosArm64",
        ":acp-session:linkDebugExecutableMacosArm64",
        "linkFakeAgentDebugExecutableMacosArm64",
    )
    val executables = mapOf(
        "client" to project(":acp-sandbox").layout.buildDirectory.file("bin/macosArm64/debugExecutable/acp-sbx.kexe").map { it.asFile },
        "daemon" to project(":acp-sandboxd").layout.buildDirectory.file("bin/macosArm64/debugExecutable/acp-sandboxd.kexe").map { it.asFile },
        "session" to project(":acp-session").layout.buildDirectory.file("bin/macosArm64/debugExecutable/acp-session.kexe").map { it.asFile },
        "fakeAgent" to tasks.named<KotlinNativeLink>("linkFakeAgentDebugExecutableMacosArm64").flatMap { it.outputFile },
    )
    executables.forEach { (name, file) ->
        inputs.file(file)
        systemProperty("acp.e2e.$name", file.get().path)
    }
}
