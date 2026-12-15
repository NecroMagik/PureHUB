package com.necromagik.purehub.core.shell

import com.necromagik.purehub.core.*
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal fun interface ProcessLauncher { fun start(args: List<String>): Process }

data class ShellOutput(val exitCode: Int, val stdout: String, val stderr: String,
                       val stdoutTruncated: Boolean, val stderrTruncated: Boolean)

internal class ShellEngine(
    private val awaitExit: (Process, Long) -> Boolean = { process, nanos ->
        process.waitFor(nanos, TimeUnit.NANOSECONDS)
    },
    private val launcher: ProcessLauncher
) {
    private val slots = Semaphore(2)
    suspend fun execute(args: List<String>, timeoutMs: Long = 5000,
                        maxBytes: Int = 65536): PureResult<ShellOutput> {
        if (args.isEmpty() || args.any { it.contains('\u0000') } ||
            args.first().isBlank() || timeoutMs !in 1L..60000L || maxBytes !in 1..1048576) {
            return PureResult.Failure(PureError(PureErrorCode.INVALID_INPUT, "Invalid command limits"))
        }
        val command = args.toList()
        return slots.withPermit {
            runInterruptible(Dispatchers.IO) { executeBlocking(command, timeoutMs, maxBytes) }
        }
    }

    private data class Capture(val text: String, val truncated: Boolean)
    private fun capture(stream: InputStream, limit: Int): Capture {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var truncated = false
        stream.use {
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                val keep = minOf(count, limit - output.size())
                if (keep > 0) output.write(buffer, 0, keep)
                if (keep < count) truncated = true
            }
        }
        return Capture(output.toString("UTF-8"), truncated)
    }

    private fun executeBlocking(args: List<String>, timeoutMs: Long, limit: Int): PureResult<ShellOutput> {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        fun remaining(): Long = (deadline - System.nanoTime()).also {
            if (it <= 0) throw TimeoutException()
        }
        val readers = Executors.newFixedThreadPool(2) { task -> Thread(task, "PureHUB-shell-reader").apply { isDaemon = true } }
        var process: Process? = null
        var completed = false
        var phase = "launch"
        try {
            val p = launcher.start(args)
            process = p
            phase = "stdin"
            p.outputStream.close()
            phase = "capture"
            val stdout = readers.submit(Callable { capture(p.inputStream, limit) })
            val stderr = readers.submit(Callable { capture(p.errorStream, limit) })
            phase = "wait"
            if (!awaitExit(p, remaining())) throw TimeoutException()
            phase = "drain"
            val out = stdout.get(remaining(), TimeUnit.NANOSECONDS)
            val err = stderr.get(remaining(), TimeUnit.NANOSECONDS)
            completed = true
            return PureResult.Success(ShellOutput(p.exitValue(), out.text, err.text, out.truncated, err.truncated))
        } catch (e: InterruptedException) {
            throw e
        } catch (_: TimeoutException) {
            return PureResult.Failure(PureError(PureErrorCode.TIMEOUT, "Command deadline exceeded"))
        } catch (_: SecurityException) {
            return PureResult.Failure(PureError(PureErrorCode.PERMISSION_DENIED, "Command denied"))
        } catch (e: Exception) {
            val cause = if (e is ExecutionException) e.cause ?: e else e
            return PureResult.Failure(PureError(PureErrorCode.IO, "Command failed at $phase (${cause.javaClass.simpleName})"))
        } finally {
            if (!completed) {
                // Best effort: remote Binder calls and descendant processes are not bounded by this deadline.
                try { process?.destroyForcibly() } catch (_: Exception) { }
            }
            readers.shutdownNow()
        }
    }
}
