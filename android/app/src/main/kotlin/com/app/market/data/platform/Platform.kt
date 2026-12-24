package com.app.market.data.platform

import java.security.MessageDigest

object DebugLogging {
    @Volatile
    var enabled: Boolean = false
}

inline fun debugLog(tag: String, message: () -> String) {
    if (DebugLogging.enabled) {
        runCatching { android.util.Log.i(tag, message()) }
    }
}

fun md5(data: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(data)
