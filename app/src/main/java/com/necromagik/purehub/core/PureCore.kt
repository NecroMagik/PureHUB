package com.necromagik.purehub.core

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object PureCore {
    val environment: PureEnvironment get() = PureEnvironment.current()

    fun initialize() {
        PureLogger.info("Core foundation initialized")
    }

    // Snapshot only: callers must refresh before privileged operations.
    // Invoke off the UI thread when querying remote Binder state.
    fun capabilities(context: Context): PureCapabilities {
        val shizuku = try {
            val alive = Shizuku.pingBinder()
            PureCapabilities.classifyShizuku(alive,
                alive && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED)
        } catch (_: Exception) {
            PrivilegeState.UNKNOWN
        }
        val volume = context.checkSelfPermission(
            "android.permission.SET_VOLUME_KEY_LONG_PRESS_LISTENER"
        ) == PackageManager.PERMISSION_GRANTED
        return PureCapabilities(shizuku, volume)
    }
}
