plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    compilerOptions {
        optIn.add("com.agentclientprotocol.annotations.UnstableApi")
        optIn.add("kotlin.experimental.ExperimentalNativeApi")
        optIn.add("kotlinx.cinterop.ExperimentalForeignApi")
    }

    macosArm64 {
        compilations.getByName("main") {
            cinterops.create("sandboxPosix") {
                packageName("artificiarium.sandbox.posix")
            }
        }
        binaries {
            executable {
                entryPoint = "artificiarium.sandbox.main"
                baseName = "acp-sbx"

                val release = buildType.name == "RELEASE"
                val flavor = if (release) "release" else "debug"
                val plist = layout.buildDirectory.file("info-plist/$flavor/Info.plist")
                val stampFile = rootProject.layout.buildDirectory.file("homebrew/version.txt")
                val generate = tasks.register("generate${flavor.replaceFirstChar { it.uppercase() }}InfoPlist") {
                    val template = layout.projectDirectory.file("src/macosMain/resources/Info.plist.template")
                    inputs.file(template)
                    outputs.file(plist)
                    outputs.upToDateWhen { false }
                    dependsOn(":stampVersion")
                    doLast {
                        val version = stampFile.get().asFile.readText().trim()
                        val text = template.asFile.readText().replace("@version@", version)
                        val left = Regex("@[A-Za-z0-9_.]+@").find(text)
                        if (left != null) throw GradleException("Info.plist template: unfilled token ${left.value}")
                        val target = plist.get().asFile
                        target.parentFile.mkdirs()
                        target.writeText(text)
                    }
                }
                linkerOpts("-sectcreate", "__TEXT", "__info_plist", plist.get().asFile.path)
                linkTaskProvider.configure {
                    dependsOn(generate)
                    inputs.file(plist)
                }
            }
        }
    }

    sourceSets {
        macosMain.dependencies {
            implementation(project(":acp-protocol"))
            implementation(project(":acp-shared"))
            implementation(libs.clikt)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.io.core)
            implementation(libs.kotlinx.serialization.json)
        }
        macosTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

tasks.register<Copy>("distReleaseExecutableMacosArm64") {
    dependsOn("linkReleaseExecutableMacosArm64")
    from(layout.buildDirectory.file("bin/macosArm64/releaseExecutable/acp-sbx.kexe"))
    into(layout.buildDirectory.dir("dist"))
    rename { "acp-sbx" }
    filePermissions { unix("rwxr-xr-x") }
}
