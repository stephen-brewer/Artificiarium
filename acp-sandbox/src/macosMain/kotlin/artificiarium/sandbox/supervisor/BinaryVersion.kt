package artificiarium.sandbox.supervisor

import platform.Foundation.NSBundle

fun binaryVersion(): String? =
    (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String)?.takeIf { it.isNotBlank() }
