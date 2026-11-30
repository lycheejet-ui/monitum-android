package com.monitum.app.util

import android.util.Log
import com.monitum.app.BuildConfig

/**
 * Privacy-safe logger for MONITUM.
 * Never log user-entered titles, notes, descriptions, or case content.
 */
object MonitumLogger {
    private const val TAG = "MONITUM"

    fun d(event: String, metadata: String = "") {
        if (BuildConfig.DEBUG) {
            Log.d(TAG, if (metadata.isBlank()) event else "$event | $metadata")
        }
    }

    fun w(event: String, metadata: String = "") {
        Log.w(TAG, if (metadata.isBlank()) event else "$event | $metadata")
    }

    fun e(event: String, throwable: Throwable? = null) {
        Log.e(TAG, event, throwable)
    }
}
