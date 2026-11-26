# Artificiarium

*A place where AI agents live and work.*

Artificiarium runs AI coding agents — anything that speaks the
[Agent Client Protocol](https://agentclientprotocol.com) (ACP) — in a sandbox on
macOS. Every agent session runs as the `_artificiarium` service account inside an
Apple Seatbelt sandbox, works in an isolated per-project directory, and reaches the
network only through a daemon-controlled proxy with a site allow-list. Your editor
talks to `acp-sbx`; the agents never run as you.

## Why it exists

AI coding agents normally run as you: with your filesystem access, your network,
and your credentials. If an agent runs a destructive command on a hallucination,
follows instructions planted in a hostile repository, or pulls in a compromised
dependency, the blast radius is your entire machine.

Artificiarium closes that gap. Agents run as a service account, confined to a
per-project working root by an OS-level sandbox, and reach the network only
through a proxy that refuses everything not on your allow-list. The boundary is
enforced by the session supervisor and daemon, outside the agent's control —
the sandbox profile is applied before the agent binary starts, so it cannot be
bypassed from inside a session.

## How it works

```mermaid
flowchart LR
    subgraph you["Your account"]
        ED["ACP-capable editor"]
        SBX["acp-sbx"]
    end
    subgraph svc["_artificiarium (service account)"]
        SD["acp-sandboxd<br/>(launchd daemon)"]
        SES["acp-session"]
        AG["agent"]
    end
    ED -- "ACP over stdio" --> SBX
    SBX -- "ACP over Unix socket<br/>artifici group only" --> SD
    SD -- "spawn per request" --> SES
    SES -- "start behind the<br/>Seatbelt profile" --> AG
    AG -- "HTTP(S) egress via<br/>daemon proxy + allow-list" --> SD
```

- **`acp-sbx`** — the client. It is started in place of the agent binary, connects
  to the daemon over a Unix socket, and forwards the ACP stream, translating paths
  between your view of the filesystem and the agent's.
- **`acp-sandboxd`** — the daemon. A launchd system service running as
  `_artificiarium`. It admits only members of the `artifici` group, spawns one
  `acp-session` per request, and proxies agent traffic so network egress can be
  audited and restricted.
- **`acp-session`** — the session supervisor. Applies the Seatbelt profile, starts
  the agent from its per-project working root with only its three standard
  descriptors open, and exits when the agent does.

The two subgraphs are OS trust boundaries: everything in the lower one runs as
`_artificiarium`, never as you.

**Path translation.** The agent never sees your copy of the project. Each client
project has a working root under `projectsRoot`, named after the project directory
and a hash of its path; `acp-sbx` rewrites paths in the ACP stream so both sides
see a coherent filesystem:

```text
your view:    /Users/you/my-project/file.txt
                     │  acp-sbx translates paths in the ACP stream
agent view:   /Users/artificiarium/workspace/my-project-3f9a2c/file.txt
```

## Modules

| Module | What it is |
|---|---|
| `acp-sandbox` | The `acp-sbx` client binary |
| `acp-sandboxd` | The `acp-sandboxd` daemon binary and its launchd service |
| `acp-session` | The per-session supervisor binary |
| `acp-protocol` | The ACP protocol library: a vendored, unmodified copy of the [acp-kotlin-sdk](https://github.com/agentclientprotocol/acp-kotlin-sdk) — see [acp-protocol/README.md](acp-protocol/README.md) |
| `acp-shared` | Shared I/O and utility code |
| `acp-end2end` | End-to-end journey tests that drive the real binaries against a fake agent |

## Requirements

- Apple Silicon macOS (the binaries are Kotlin/Native `macosArm64`)
- A JDK for building (the Gradle wrapper is included)

## Building

```bash
./gradlew build     # compiles everything and runs the unit and journey tests
./gradlew package   # builds the Homebrew tarball and formula under build/homebrew
```

## Installing from source

1. Create the service account and the client group (asks nothing, does `dscl`):

   ```bash
   sudo scripts/user-account.sh create
   ```

   This creates the `_artificiarium` account (home `/Users/artificiarium`), the
   `artifici` group, and adds the invoking user to it.

2. Build and install the Homebrew package:

   ```bash
   ./gradlew package
   brew install build/homebrew/Formula/artificiarium.rb
   ```

3. Install and start the service (run after every install and upgrade):

   ```bash
   sudo "$(brew --prefix artificiarium)"/libexec/acp-sandboxd-setup
   ```

   This installs the daemon and its uninstall script under
   `/usr/local/libexec/acp-sandbox`, installs the launchd job, writes the default
   config to `/usr/local/etc/acp-sandboxd.jsonc` if it does not exist, starts the
   daemon, and verifies the socket's group and mode.

To remove the service:
`sudo /usr/local/libexec/acp-sandbox/acp-sandboxd-uninstall`. To remove the
account, its home, and the `artifici` group:
`sudo scripts/user-account.sh destroy` (the group is left in place; see its output).

## Configuration

`/usr/local/etc/acp-sandboxd.jsonc` (JSON with comments). The daemon refuses
configs that are group- or world-writable.

```jsonc
{
  "allowedGroup": "artifici",          // membership required to connect
  "acpSessionPath": "/opt/homebrew/bin/acp-session",
  "projectsRoot": "/Users/artificiarium/workspace", // where agent working roots live
  "proxyPort": 57400,                  // local egress proxy port
  "allowedSites": ["example.com", "*.example.org"], // empty = everything refused
  "env": { "PATH": "/usr/bin:/bin" }   // environment agents run with
}
```

## Using it with a client

Point your ACP-capable editor at the client binary; the daemon's default socket is
`/var/run/acp-sandboxd.sock`:

```bash
acp-sbx -- /path/to/agent --agent-flag value
```

Users must be members of `artifici` for the daemon to accept their connections.

## Security model

- Agents run as `_artificiarium`, not as you, with `/usr/bin/false` as the shell
  and a hidden home.
- Each session is confined by a Seatbelt profile to its per-project working root
  under `projectsRoot` — one root per client project, named after the project
  directory and a hash of its path.
- Agents start with only their three standard descriptors open; nothing else
  leaks in.
- The socket is owned by the daemon account and group-writable only by
  `artifici` (mode 0660).
- All agent HTTP(S) traffic goes through the daemon's proxy: with an empty
  `allowedSites`, every request is refused.

## Naming

**Artificiarium** is a place where AI lives — *artifice* + *-arium*, after
*aquarium* and *vivarium*. The master builder is the **Artificer**. The humans
permitted to speak with the inhabitants are **`artifici`** — the Latin stem of
*artifex, artificis* (master builder) — the daemon's client group. The system
account, underscore-prefixed per Apple's service-account convention, is
**`_artificiarium`**.

## License

Apache License 2.0 — see [LICENSE](LICENSE). Third-party attributions are in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
