package com.necromagik.purehub.core.privilege

internal interface PrivilegeBackend {
    fun snapshot(): PrivilegeSnapshot
    fun requestPermission(requestCode: Int)
}
