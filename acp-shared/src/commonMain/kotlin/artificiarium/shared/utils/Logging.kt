package artificiarium.shared.utils

fun sanitizeForLog(message: String): String = buildString {
    for (character in message) {
        append(
            when {
                character == '\n' -> "\\n"
                character == '\r' -> "\\r"
                character < ' ' || character == '\u007f' -> "?"
                else -> character.toString()
            },
        )
    }
}

object LogLevel {
    const val DEBUG = 0
    const val INFO = 1
    const val NOTICE = 2
    const val ERROR = 3
    const val FAULT = 4
}

interface Logger {
    
    fun debug(message: String)
    
    fun info(message: String)
    
    fun notice(message: String)
    
    fun error(message: String)
    
    fun fault(message: String)
}
