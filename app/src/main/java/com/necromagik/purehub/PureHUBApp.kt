package com.necromagik.purehub

import android.app.Application
import com.necromagik.purehub.core.privilege.PrivilegeManager
import com.necromagik.purehub.core.PureCore
import android.os.Build
import android.os.Process
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass

class PureHubApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PureCore.initialize()
        Log.e("PureHUB-ProcWatch", ">>> PureHubApp ONCREATE: PID=${Process.myPid()}, thread=${Thread.currentThread().name} <<<")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            HiddenApiBypass.addHiddenApiExemptions("")
        }
        PrivilegeManager.start()
        com.necromagik.purehub.service.NotificationMuteController.start(this)
    }
}