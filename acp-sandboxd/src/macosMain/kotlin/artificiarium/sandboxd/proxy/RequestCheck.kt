package artificiarium.sandboxd.proxy

internal const val ALLOWED_PORT = 443

internal sealed interface RequestVerdict {
    data class Allow(val host: String, val port: Int) : RequestVerdict

    data class Deny(val reason: String) : RequestVerdict
}

internal fun checkRequest(method: String, target: String, allowedHosts: Set<String>): RequestVerdict {
    if (method != "CONNECT") return RequestVerdict.Deny("not a CONNECT")
    val separator = target.lastIndexOf(':')
    if (separator <= 0) return RequestVerdict.Deny("the target is not host:port")
    val host = target.substring(0, separator).lowercase()
    val portText = target.substring(separator + 1)
    val port = if (portText.length in 1..5 && portText.all { it in '0'..'9' }) portText.toInt() else null
    return when {
        port == null -> RequestVerdict.Deny("the port is not a number")
        port != ALLOWED_PORT -> RequestVerdict.Deny("port $port is not $ALLOWED_PORT")
        host !in allowedHosts -> RequestVerdict.Deny("the host is not in the allow list")
        else -> RequestVerdict.Allow(host, port)
    }
}
