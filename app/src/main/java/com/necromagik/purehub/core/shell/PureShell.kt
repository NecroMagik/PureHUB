package com.necromagik.purehub.core.shell

import android.content.pm.PackageManager
import com.necromagik.purehub.core.*
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.util.concurrent.TimeUnit
import com.necromagik.purehub.core.privilege.PrivilegeManager
import java.lang.reflect.InvocationTargetException

internal object PureShell {
    private val engine = ShellEngine(awaitExit = { process, nanos ->
        val remote = process as ShizukuRemoteProcess
        val deadline = System.nanoTime() + nanos
        // The inherited Process.waitFor(timeout, unit) polls exitValue(), whose
        // exceptions can be translated by Binder. Use the remote alive API instead.
        while (remote.alive()) {
            val left = deadline - System.nanoTime()
            if (left <= 0L) break
            TimeUnit.NANOSECONDS.sleep(minOf(left, TimeUnit.MILLISECONDS.toNanos(25)))
        }
        !remote.alive() && deadline - System.nanoTime() > 0L
    }) { args ->
        if (!Shizuku.pingBinder() || Shizuku.isPreV11() ||
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Shizuku unavailable or denied")
        }
        val method = Shizuku::class.java.getDeclaredMethod("newProcess",
            Array<String>::class.java, Array<String>::class.java, String::class.java)
        method.isAccessible = true
        try {
            method.invoke(null, args.toTypedArray(), null, null) as Process
        } catch (e: InvocationTargetException) {
            throw (e.cause as? Exception ?: e)
        }
    }

    // Narrow, typed commands for the notification backend; no arbitrary shell strings.
    internal suspend fun readZenMode(): PureResult<ShellOutput> =
        notificationCommand(listOf("settings", "get", "global", "zen_mode"))

    internal suspend fun setZenMode(mode: String): PureResult<ShellOutput> {
        require(mode in setOf("off", "alarms"))
        return notificationCommand(listOf("cmd", "notification", "set_dnd", mode))
    }

    private suspend fun notificationCommand(args: List<String>): PureResult<ShellOutput> {
        if (!PrivilegeManager.state.value.ready) {
            return PureResult.Failure(PureError(PureErrorCode.UNAVAILABLE, "Privilege not ready"))
        }
        return engine.execute(args)
    }

    // Fixed internal diagnostic command.
    suspend fun processSnapshot(): PureResult<ShellOutput> {
        if (!PrivilegeManager.state.value.ready) {
            return PureResult.Failure(PureError(PureErrorCode.UNAVAILABLE, "Privilege not ready"))
        }
        val result = engine.execute(listOf("sh", "-c", "ps -ef"))
        when (result) {
            is PureResult.Success -> PureLogger.info("Shell snapshot: exit=${result.value.exitCode}, truncated=${result.value.stdoutTruncated}")
            is PureResult.Failure -> PureLogger.warning("Shell snapshot: ${result.error.code}: ${result.error.message}")
        }
        return result
    }
}
