package com.necromagik.purehub.core.shell

import android.content.pm.PackageManager
import com.necromagik.purehub.core.*
import rikka.shizuku.Shizuku
import java.lang.reflect.InvocationTargetException

internal object PureShell {
    private val engine = ShellEngine(ProcessLauncher { args ->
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
    })

    // Only fixed internal read-only command exposed in this release.
    suspend fun processSnapshot(): PureResult<ShellOutput> {
        val result = engine.execute(listOf("ps", "-ef"))
        when (result) {
            is PureResult.Success -> PureLogger.info("Shell snapshot: exit=${result.value.exitCode}, truncated=${result.value.stdoutTruncated}")
            is PureResult.Failure -> PureLogger.warning("Shell snapshot: ${result.error.code}")
        }
        return result
    }
}
