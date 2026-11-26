package artificiarium.sandboxd

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.darwin.EVFILT_READ
import platform.darwin.EVFILT_WRITE
import platform.darwin.EV_ADD
import platform.darwin.EV_DELETE
import platform.darwin.kevent
import platform.darwin.kqueue
import platform.posix.EAGAIN
import platform.posix.EINTR
import platform.posix.EINVAL
import platform.posix.EPROTO
import platform.posix.FD_CLOEXEC
import platform.posix.F_GETFL
import platform.posix.F_SETFD
import platform.posix.F_SETFL
import platform.posix.O_NONBLOCK
import platform.posix.SIGCONT
import platform.posix.SOL_SOCKET
import platform.posix.SO_NOSIGPIPE
import platform.posix.accept
import platform.posix.close
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.getpeereid
import platform.posix.kill
import platform.posix.setsockopt
import platform.posix.timespec
import platform.posix.write

private const val MAX_EVENTS = 32

class EventLoop(
    private val listenFd: Int,
    private val config: Config,
    private val gate: CallerGate,
    private val version: String,
    private val sessionVersion: (String) -> EmbeddedVersion = ::readEmbeddedVersion,
    private val startSession: (
        socketFd: Int,
        command: String,
        args: List<String>,
        env: Map<String, String>,
        startSuspended: Boolean,
    ) -> SocketSpawn = ::spawnAgentOnSocket,
    private val log: (String) -> Unit,
) : AutoCloseable {
    private class Connection(val fd: Int, val uid: UInt) {
        var reader = RequestReader(MAX_VERSION_BYTES)
        var versionChecked = false
        var pending = ByteArray(0)
        var closeWhenFlushed = false
        var writeWatched = false
        var closed = false
    }

    private val kq: Int = kqueue()
    private val connections = mutableMapOf<Int, Connection>()
    private var shuttingDown = false

    val connectionCount: Int get() = connections.size

    init {
        check(kq >= 0) { "kqueue failed: ${errnoText(errno)}" }
        setCloseOnExec(kq)
        setNonBlocking(listenFd)
        change(listenFd, EVFILT_READ, EV_ADD)
    }

    fun runOnce(timeoutMs: Int): Int {
        var handled = 0
        memScoped {
            val events = allocArray<kevent>(MAX_EVENTS)
            val timeout = alloc<timespec>()
            timeout.tv_sec = (timeoutMs / 1000).convert()
            timeout.tv_nsec = ((timeoutMs % 1000) * 1_000_000).convert()
            val count = kevent(kq, null, 0, events, MAX_EVENTS, timeout.ptr)
            if (count < 0) log("kevent wait failed: ${errnoText(errno)}")
            for (index in 0 until maxOf(count, 0)) {
                val ident = events[index].ident.toInt()
                val filter = events[index].filter.toInt()
                dispatch(ident, filter)
                handled++
            }
        }
        return handled
    }

    fun shutdown() {
        shuttingDown = true
        log("shutting down: closing ${connections.size} connection(s)")
        change(listenFd, EVFILT_READ, EV_DELETE)
        for (connection in connections.values.toList()) closeConnection(connection)
    }

    override fun close() {
        for (connection in connections.values.toList()) closeConnection(connection)
        closeFd(kq)
    }

    private fun dispatch(ident: Int, filter: Int) {
        when (filter) {
            EVFILT_READ -> if (ident == listenFd) acceptConnections() else onConnectionEvent(ident, "readable") { onReadable(it) }
            EVFILT_WRITE -> onConnectionEvent(ident, "writable") { flush(it) }
            else -> log("unexpected kevent filter=$filter for ident=$ident")
        }
    }

    private fun onConnectionEvent(fd: Int, what: String, handle: (Connection) -> Unit) {
        val connection = connections[fd]
        if (connection == null) log("$what event for fd=$fd, which is not a connection (any more)") else handle(connection)
    }

    private fun acceptConnections() {
        while (true) {
            val fd = accept(listenFd, null, null)
            if (fd < 0) {
                val code = errno
                if (code == EINTR) {
                    log("accept interrupted: trying again")
                    continue
                }
                if (code == EAGAIN) log("accept: no more pending connections") else log("accept failed: ${errnoText(code)}")
                return
            }
            onAccepted(fd)
        }
    }

    fun adopt(fd: Int) = onAccepted(fd)

    private fun onAccepted(fd: Int) {
        if (shuttingDown) {
            log("refused a connection: shutting down")
            closeFd(fd)
            return
        }
        setNonBlocking(fd)
        setCloseOnExec(fd)
        setNoSigpipe(fd)
        val uid = peerUid(fd)
        if (uid == null) {
            log("denied: cannot read the peer credentials")
            closeFd(fd)
            return
        }
        val decision = gate.check(uid)
        if (decision != CallerDecision.Allowed) {
            log("denied uid=$uid: $decision")
            closeFd(fd)
            return
        }
        connections[fd] = Connection(fd, uid)
        change(fd, EVFILT_READ, EV_ADD)
        log("accepted uid=$uid")
    }

    private fun onReadable(connection: Connection) {
        while (!connection.closed) {
            when (val progress = connection.reader.poll(connection.fd)) {
                RequestProgress.Incomplete -> {
                    log("request uid=${connection.uid}: not complete yet")
                    return
                }
                RequestProgress.Closed -> {
                    log("client closed the connection uid=${connection.uid}")
                    closeConnection(connection)
                    return
                }
                RequestProgress.TooLong -> {
                    log("rejected request uid=${connection.uid}: a line is longer than its limit")
                    refuse(connection, EINVAL)
                    return
                }
                is RequestProgress.Failed -> {
                    log("read failed uid=${connection.uid}: ${errnoText(progress.errno)}")
                    closeConnection(connection)
                    return
                }
                is RequestProgress.Complete -> {
                    if (connection.versionChecked) {
                        handleRequest(connection, progress.line)
                        return
                    }
                    if (!checkVersion(connection, progress.line)) return
                }
            }
        }
    }

    private fun checkVersion(connection: Connection, clientVersion: String): Boolean {
        if (clientVersion != version) {
            log("rejected request uid=${connection.uid}: client version \"${clientVersion.take(64)}\" differs from the daemon's \"$version\"")
            refuse(connection, EPROTO)
            return false
        }
        connection.versionChecked = true
        connection.reader = RequestReader()
        return true
    }

    private fun handleRequest(connection: Connection, line: String) {
        log("request uid=${connection.uid}: ${line.length} characters")
        when (val parsed = parseStartRequest(line)) {
            is ParsedStart.Invalid -> {
                log("rejected request uid=${connection.uid}: ${parsed.reason}")
                refuse(connection, EINVAL)
            }
            is ParsedStart.Valid -> startAgent(connection, parsed)
        }
    }

    private fun refuse(connection: Connection, code: Int) {
        connection.closeWhenFlushed = true
        queue(connection, startReply(code))
    }

    private fun startAgent(connection: Connection, request: ParsedStart.Valid) {
        val sessionPath = config.acpSessionPath
        when (val found = sessionVersion(sessionPath)) {
            is EmbeddedVersion.Missing -> {
                log("rejected request uid=${connection.uid}: cannot read the build version of acp-session at $sessionPath: ${found.reason}; not starting ${request.command}")
                refuse(connection, EPROTO)
                return
            }
            is EmbeddedVersion.Found -> if (found.version != version) {
                log("rejected request uid=${connection.uid}: acp-session at $sessionPath has version \"${found.version.take(64)}\", which differs from the daemon's \"$version\"; not starting ${request.command}")
                refuse(connection, EPROTO)
                return
            }
        }
        clearNonBlocking(connection.fd)
        val sessionArgs = listOf(request.command, "--") + request.args
        when (val result = startSession(connection.fd, config.acpSessionPath, sessionArgs, config.env, true)) {
            is SocketSpawn.Failed -> {
                log("spawn failed uid=${connection.uid} ${config.acpSessionPath} for ${request.command}: ${result.message}")
                refuse(connection, result.code)
            }
            is SocketSpawn.Started -> {
                val root = agentRoot(config.projectsRoot, request.source)
                log("spawn uid=${connection.uid} acp-session pid=${result.pid} for agent ${request.command}, ${request.source.path} -> $root")
                change(connection.fd, EVFILT_READ, EV_DELETE)
                connection.closeWhenFlushed = true
                queue(connection, startAccepted(root))
                if (kill(result.pid, SIGCONT) != 0) log("cannot continue pid=${result.pid}: ${errnoText(errno)}")
            }
        }
    }

    private fun queue(connection: Connection, bytes: ByteArray) {
        connection.pending += bytes
        flush(connection)
    }

    private fun flush(connection: Connection) {
        while (!connection.closed && connection.pending.isNotEmpty()) {
            val pending = connection.pending
            val n = pending.usePinned { write(connection.fd, it.addressOf(0), pending.size.convert()) }
            if (n < 0) {
                val code = errno
                if (code == EINTR) {
                    log("write interrupted uid=${connection.uid}: trying again")
                    continue
                }
                if (code == EAGAIN) {
                    log("write uid=${connection.uid}: the socket is full, waiting until it is writable")
                    watchWrite(connection, true)
                    return
                }
                log("write failed uid=${connection.uid}: ${errnoText(code)}")
                closeConnection(connection)
                return
            }
            connection.pending = pending.copyOfRange(n.toInt(), pending.size)
        }
        if (connection.closed) return
        watchWrite(connection, false)
        if (connection.closeWhenFlushed) closeConnection(connection)
    }

    private fun watchWrite(connection: Connection, on: Boolean) {
        if (on == connection.writeWatched) return
        connection.writeWatched = on
        change(connection.fd, EVFILT_WRITE, if (on) EV_ADD else EV_DELETE)
    }

    private fun closeConnection(connection: Connection) {
        if (connection.closed) return
        connection.closed = true
        connections.remove(connection.fd)
        closeFd(connection.fd)
        log("closed uid=${connection.uid}")
    }

    private fun change(ident: Int, filter: Int, flags: Int) {
        memScoped {
            val change = alloc<kevent>()
            change.ident = ident.convert()
            change.filter = filter.convert()
            change.flags = flags.convert()
            change.fflags = 0u
            change.data = 0
            change.udata = null
            if (kevent(kq, change.ptr, 1, null, 0, null) < 0) {
                val action = if (flags == EV_DELETE) "delete" else "add"
                log("kevent $action failed for fd=$ident: ${errnoText(errno)}")
            }
        }
    }

    private fun peerUid(fd: Int): UInt? = memScoped {
        val uid = alloc<UIntVar>()
        val gid = alloc<UIntVar>()
        if (getpeereid(fd, uid.ptr, gid.ptr) != 0) null else uid.value
    }

    private fun setNonBlocking(fd: Int) {
        val flags = fcntl(fd, F_GETFL, 0)
        if (flags < 0 || fcntl(fd, F_SETFL, flags or O_NONBLOCK) < 0) log("cannot make fd=$fd non-blocking: ${errnoText(errno)}")
    }

    private fun clearNonBlocking(fd: Int) {
        val flags = fcntl(fd, F_GETFL, 0)
        if (flags < 0 || fcntl(fd, F_SETFL, flags and O_NONBLOCK.inv()) < 0) {
            log("cannot make fd=$fd blocking: ${errnoText(errno)}")
        }
    }

    private fun setCloseOnExec(fd: Int) {
        if (fcntl(fd, F_SETFD, FD_CLOEXEC) < 0) log("cannot set close-on-exec on fd=$fd: ${errnoText(errno)}")
    }

    private fun setNoSigpipe(fd: Int) {
        memScoped {
            val on = alloc<IntVar>()
            on.value = 1
            if (setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, on.ptr, sizeOf<IntVar>().convert()) != 0) {
                log("cannot set SO_NOSIGPIPE on fd=$fd: ${errnoText(errno)}")
            }
        }
    }

    private fun closeFd(fd: Int) {
        if (close(fd) != 0) log("close of fd=$fd failed: ${errnoText(errno)}")
    }
}
