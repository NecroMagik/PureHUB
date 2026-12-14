package com.necromagik.purehub.core

import android.util.Log

object PureLogger {
    private const val TAG = "PureHUB-Core"
    // Only fixed diagnostic messages; never pass tokens, shell output or user data.
    fun info(message: String) { Log.i(TAG, message) }
    fun warning(message: String) { Log.w(TAG, message) }
}
