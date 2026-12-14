package com.necromagik.purehub.core.privilege

enum class PrivilegeMode { ANDROID, SHIZUKU }
enum class PrivilegeStatus { INITIALIZING, UNAVAILABLE, PERMISSION_REQUIRED, READY, DISCONNECTED, UNKNOWN }
enum class ShizukuIdentity { SHELL, ROOT, OTHER, UNKNOWN }

data class PrivilegeSnapshot(
    val status: PrivilegeStatus = PrivilegeStatus.INITIALIZING,
    val identity: ShizukuIdentity = ShizukuIdentity.UNKNOWN
) {
    val binderAlive: Boolean get() = status == PrivilegeStatus.READY || status == PrivilegeStatus.PERMISSION_REQUIRED
    val ready: Boolean get() = status == PrivilegeStatus.READY
    val mode: PrivilegeMode get() = if (ready) PrivilegeMode.SHIZUKU else PrivilegeMode.ANDROID

    companion object {
        fun classify(alive: Boolean, granted: Boolean, uid: Int? = null): PrivilegeSnapshot = when {
            !alive -> PrivilegeSnapshot(PrivilegeStatus.UNAVAILABLE)
            !granted -> PrivilegeSnapshot(PrivilegeStatus.PERMISSION_REQUIRED)
            else -> PrivilegeSnapshot(PrivilegeStatus.READY, when (uid) {
                0 -> ShizukuIdentity.ROOT
                2000 -> ShizukuIdentity.SHELL
                null -> ShizukuIdentity.UNKNOWN
                else -> ShizukuIdentity.OTHER
            })
        }
    }
}
