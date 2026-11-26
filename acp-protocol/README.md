# acp-protocol: vendored third-party code

This module is an **unmodified copy** of the [acp-kotlin-sdk](https://github.com/agentclientprotocol/acp-kotlin-sdk) sources, Apache-2.0.

- Copied from the upstream repository's `main` branch on 2026-11-11.
- Snapshot sits between the published `0.34.0` / `0.34.0-dev-70` Maven artifact (2026-10-21) and the next release: 103 of this module's Kotlin files are byte-identical to `com.agentclientprotocol:acp` + `acp-model` 0.34.0 sources; `agent/Agent.kt` and `agent/AgentSession.kt` contain upstream's own later work (prompt-cancel handling) pulled from `main`.
- Upstream's two `LibVersion.kt` version-marker files were not copied; nothing compiles against them.
- No file in this module has been modified locally.

It is vendored in-tree because the published artifacts ship only iOS (arm64, simulator), JVM, JS, and WasmJS variants — there is no macOS (Kotlin/Native) target, and this project's binaries are `macosArm64`.

## Re-syncing

1. Clone or update `acp-kotlin-sdk`, check out the wanted ref.
2. Copy the `acp` and `acp-model` modules' `commonMain` sources over this module's `src/commonMain/kotlin`, keeping the directory layout.
3. Record the upstream ref in this README and run `./gradlew build`.

When upstream publishes macOS targets, replace this module with a plain Gradle dependency in `libs.versions.toml` and delete this directory.
