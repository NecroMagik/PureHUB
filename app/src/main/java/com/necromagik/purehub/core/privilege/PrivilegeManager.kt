package com.necromagik.purehub.core.privilege

import android.os.Handler
import android.os.Looper
import com.necromagik.purehub.core.PureLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/** Process-lifetime owner of Shizuku listeners. All state commits are on Main. */
object PrivilegeManager {
    private const val REQUEST_CODE = 1001
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(PrivilegeSnapshot())
    val state = mutableState.asStateFlow()
    private var started = false
    private var generation = 0L
    private var reading = false
    private var pending = false
    private var requesting = false
    private val resetRequest = Runnable { requesting = false; refresh() }

    private val received = Shizuku.OnBinderReceivedListener { refresh() }
    private val dead = Shizuku.OnBinderDeadListener {
        onMain {
            generation++
            pending = false
            requesting = false
            handler.removeCallbacks(resetRequest)
            publish(PrivilegeSnapshot(PrivilegeStatus.DISCONNECTED))
        }
    }
    private val permission = Shizuku.OnRequestPermissionResultListener { code, _ ->
        onMain {
            if (code == REQUEST_CODE) {
                requesting = false
                handler.removeCallbacks(resetRequest)
            }
            refresh()
        }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post { block() }
    }

    fun start() = onMain {
        if (!started) {
            started = true
            Shizuku.addBinderDeadListener(dead)
            Shizuku.addRequestPermissionResultListener(permission)
            Shizuku.addBinderReceivedListenerSticky(received)
            refresh()
        }
    }

    fun refresh() = onMain {
        if (started) {
            generation++
            pending = true
            drain()
        }
    }

    private fun drain() {
        if (reading || !pending) return
        reading = true
        pending = false
        val token = generation
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                try { ShizukuBackend.snapshot() }
                catch (_: Exception) { PrivilegeSnapshot(PrivilegeStatus.UNKNOWN) }
            }
            if (token == generation) publish(snapshot)
            reading = false
            drain()
        }
    }

    fun requestPermission() = onMain {
        if (started && !requesting && state.value.status == PrivilegeStatus.PERMISSION_REQUIRED) {
            requesting = true
            handler.postDelayed(resetRequest, 60_000L)
            try { ShizukuBackend.requestPermission(REQUEST_CODE) }
            catch (_: Exception) {
                requesting = false
                handler.removeCallbacks(resetRequest)
                PureLogger.warning("Privilege permission request failed")
                refresh()
            }
        }
    }

    private fun publish(snapshot: PrivilegeSnapshot) {
        if (mutableState.value != snapshot) {
            mutableState.value = snapshot
            PureLogger.info("Privilege: ${snapshot.status}, identity=${snapshot.identity}")
        }
    }
}
