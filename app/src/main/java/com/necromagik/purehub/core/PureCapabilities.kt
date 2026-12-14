package com.necromagik.purehub.core

enum class PrivilegeState { UNAVAILABLE, PERMISSION_REQUIRED, GRANTED, UNKNOWN }

data class PureCapabilities(
    val shizuku: PrivilegeState,
    val volumeLongPressGranted: Boolean
) {
    companion object {
        fun classifyShizuku(binderAlive: Boolean, permissionGranted: Boolean): PrivilegeState = when {
            !binderAlive -> PrivilegeState.UNAVAILABLE
            permissionGranted -> PrivilegeState.GRANTED
            else -> PrivilegeState.PERMISSION_REQUIRED
        }
    }
}
