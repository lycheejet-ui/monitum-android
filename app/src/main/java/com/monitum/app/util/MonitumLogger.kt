package com.monitum.app.util

import android.util.Log
import com.monitum.app.BuildConfig

/**
 * Privacy-safe logger for MONITUM.
 * Never log user-entered titles, notes, descriptions, access tokens, or encryption secrets.
 */
object MonitumLogger {
    private const val TAG = "MONITUM"

    fun d(event: String, metadata: String = "") {
        if (BuildConfig.DEBUG) {
            runCatching { Log.d(TAG, format(event, metadata)) }
        }
    }

    fun i(event: String, metadata: String = "") {
        runCatching { Log.i(TAG, format(event, metadata)) }
    }

    fun w(event: String, metadata: String = "") {
        runCatching { Log.w(TAG, format(event, metadata)) }
    }

    fun e(event: String, throwable: Throwable? = null) {
        runCatching { Log.e(TAG, event, throwable) }
    }

    private fun format(event: String, metadata: String): String =
        if (metadata.isBlank()) event else "$event | $metadata"
}
