package artificiarium.sandboxd.proxy

fun proxyEnvironment(port: Int): Map<String, String> {
    val host = "127.0.0.1"
    val proxy = "http://$host:$port"
    val direct = "$host,localhost"
    return mapOf(
        "HTTPS_PROXY" to proxy,
        "https_proxy" to proxy,
        "HTTP_PROXY" to proxy,
        "http_proxy" to proxy,
        "NO_PROXY" to direct,
        "no_proxy" to direct,
        "JAVA_TOOL_OPTIONS" to "-Dhttp.proxyHost=$host -Dhttp.proxyPort=$port -Dhttps.proxyHost=$host -Dhttps.proxyPort=$port",
    )
}
