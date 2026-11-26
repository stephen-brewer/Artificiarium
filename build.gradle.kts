import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

val formulaName = "artificiarium"
val homebrewDir = layout.buildDirectory.dir("homebrew")
val stageDir = layout.buildDirectory.dir("homebrew/stage")
val versionFile = layout.buildDirectory.file("homebrew/version.txt")
val shippedEntries = linkedMapOf(
    "bin/acp-sbx" to true,
    "bin/acp-session" to true,
    "libexec/acp-sandboxd-setup" to true,
    "service/acp-sandboxd" to true,
    "service/acp-sandboxd-uninstall" to true,
    "service/acp-sandboxd.plist.template" to false,
)

val stampVersion = tasks.register("stampVersion") {
    val file = versionFile
    outputs.file(file)
    outputs.upToDateWhen { false }
    doLast {
        val target = file.get().asFile
        target.parentFile.mkdirs()
        target.writeText(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy.DDD.HHmmss")))
    }
}

val cleanStage = tasks.register<Delete>("cleanStage") {
    delete(stageDir)
}

val stageBinaries = tasks.register<Copy>("stageBinaries") {
    dependsOn(
        cleanStage,
        ":acp-sandbox:distReleaseExecutableMacosArm64",
        ":acp-sandboxd:distReleaseExecutableMacosArm64",
        ":acp-session:distReleaseExecutableMacosArm64",
    )
    into(stageDir)
    from(project(":acp-sandbox").layout.buildDirectory.file("dist/acp-sbx")) { into("bin") }
    from(project(":acp-session").layout.buildDirectory.file("dist/acp-session")) { into("bin") }
    from("scripts/acp-sandboxd-setup") {
        into("libexec")
    }
    from(project(":acp-sandboxd").layout.buildDirectory.file("dist/acp-sandboxd")) { into("service") }
    from("scripts/acp-sandboxd-uninstall") {
        into("service")
    }
    from("acp-sandboxd/launchd/acp-sandboxd.plist.template") {
        into("service")
    }
}

val lintPlist = tasks.register<Exec>("lintPlist") {
    val template = layout.projectDirectory.file("acp-sandboxd/launchd/acp-sandboxd.plist.template")
    val linted = layout.buildDirectory.file("homebrew/plist-lint/acp-sandboxd.plist")
    inputs.file(template)
    doFirst {
        val text = template.asFile.readText().replace("__ARTIFICI_GID__", "12345")
        val left = Regex("__[A-Z0-9_]+__").find(text)
        if (left != null) throw GradleException("plist template: unfilled token ${left.value} besides __ARTIFICI_GID__")
        val target = linted.get().asFile
        target.parentFile.mkdirs()
        target.writeText(text)
    }
    commandLine("plutil", "-lint", linted.get().asFile.path)
}

val packageTar = tasks.register<Tar>("packageTar") {
    dependsOn(stampVersion, stageBinaries, lintPlist)
    val name = formulaName
    val home = homebrewDir
    val version = versionFile
    val shipped = shippedEntries
    from(stageDir)
    eachFile { permissions { unix(if (shipped[path] == true) "rwxr-xr-x" else "rw-r--r--") } }
    compression = Compression.GZIP
    destinationDirectory.set(layout.buildDirectory.dir("homebrew/work"))
    archiveFileName.set("$name.tar.gz")
    outputs.upToDateWhen { false }
    val built = layout.buildDirectory.file("homebrew/work/$name.tar.gz")
    doLast {
        val dir = home.get().asFile
        dir.listFiles { f -> f.name.startsWith("$name-") && f.name.endsWith(".tar.gz") }?.forEach { it.delete() }
        val target = dir.resolve("$name-${version.get().asFile.readText().trim()}.tar.gz")
        if (!built.get().asFile.renameTo(target)) throw GradleException("cannot move the tarball to $target")
    }
}

val renderFormula = tasks.register("renderFormula") {
    dependsOn(packageTar)
    val name = formulaName
    val home = homebrewDir
    val version = versionFile
    val template = layout.projectDirectory.file("homebrew/artificiarium.rb.template")
    val formula = layout.buildDirectory.file("homebrew/Formula/$name.rb")
    inputs.file(template)
    outputs.file(formula)
    outputs.upToDateWhen { false }
    doLast {
        val stamp = version.get().asFile.readText().trim()
        val tarball = home.get().file("$name-$stamp.tar.gz").asFile
        val sha256 = MessageDigest.getInstance("SHA-256").digest(tarball.readBytes())
            .joinToString("") { "%02x".format(it) }
        val text = template.asFile.readText()
            .replace("__TARBALL_PATH__", tarball.absolutePath)
            .replace("__VERSION__", stamp)
            .replace("__SHA256__", sha256)
        val left = Regex("__[A-Z0-9_]+__").find(text)
        if (left != null) throw GradleException("formula: unfilled template token ${left.value}")
        val urlLines = text.lines().filter { it.trimStart().startsWith("url ") }
        if (urlLines.size != 1 || !Regex("""^  url "file:///[^"]+"$""").matches(urlLines.single()))
            throw GradleException("formula: the url line must be exactly one line of the form '  url \"file:///...\"': $urlLines")
        val versionLines = text.lines().filter { it.trimStart().startsWith("version ") }
        if (versionLines.size != 1 || !Regex("""^  version "\d{4}\.\d{3}\.\d{6}"$""").matches(versionLines.single()))
            throw GradleException("formula: the version line must be exactly '  version \"<yyyy.DDD.HHmmss>\"': $versionLines")
        val target = formula.get().asFile
        target.parentFile.mkdirs()
        target.writeText(text)
    }
}

val checkTarball = tasks.register("checkTarball") {
    dependsOn(packageTar)
    val name = formulaName
    val home = homebrewDir
    val version = versionFile
    val expected = shippedEntries
    outputs.upToDateWhen { false }
    doLast {
        val tarball = home.get().file("$name-${version.get().asFile.readText().trim()}.tar.gz").asFile
        val process = ProcessBuilder("tar", "-tvzf", tarball.path).redirectErrorStream(true).start()
        val listing = process.inputStream.bufferedReader().readText()
        if (process.waitFor() != 0) throw GradleException("tar -tvzf failed:\n$listing")
        val tarballs = tarball.parentFile.listFiles { f -> f.name.startsWith("$name-") && f.name.endsWith(".tar.gz") }.orEmpty()
        if (tarballs.size != 1) throw GradleException("expected exactly one $name tarball, found: ${tarballs.map { it.name }}")
        val entries = listing.lines().filter { it.isNotBlank() }.associate { line ->
            line.trim().split(Regex("\\s+")).let { it.last().removePrefix("./") to it.first() }
        }
        val problems = expected.mapNotNull { (entry, mustRun) ->
            val mode = entries[entry]
            when {
                mode == null -> "missing: $entry"
                mustRun && mode.getOrNull(3) != 'x' -> "not executable: $entry ($mode)"
                else -> null
            }
        }
        if (problems.isNotEmpty()) throw GradleException("tarball check failed:\n" + problems.joinToString("\n"))
    }
}

tasks.register("package") {
    group = "distribution"
    description = "Builds build/homebrew/$formulaName-<version>.tar.gz and build/homebrew/Formula/$formulaName.rb"
    dependsOn(renderFormula, checkTarball)
}
