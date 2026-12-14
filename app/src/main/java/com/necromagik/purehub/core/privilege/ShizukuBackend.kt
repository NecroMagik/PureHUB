package com.necromagik.purehub.core.privilege

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

internal object ShizukuBackend : PrivilegeBackend {
    override fun snapshot(): PrivilegeSnapshot {
        if (!Shizuku.pingBinder()) return PrivilegeSnapshot.classify(false, false)
        val granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        val uid = if (granted) Shizuku.getUid() else null
        if (!Shizuku.pingBinder()) return PrivilegeSnapshot(PrivilegeStatus.DISCONNECTED)
        return PrivilegeSnapshot.classify(true, granted, uid)
    }
    override fun requestPermission(requestCode: Int) {
        if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(requestCode)
        }
    }
}
