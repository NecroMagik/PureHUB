package com.necromagik.purehub.core.shell

import com.necromagik.purehub.core.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

class ShellEngineTest {
    private class Fake(private val out: String = "hello", private val err: String = "error",
                       private val code: Int = 0, private val finishes: Boolean = true) : Process() {
        var destroyed = false
        override fun getInputStream() = ByteArrayInputStream(out.toByteArray())
        override fun getErrorStream() = ByteArrayInputStream(err.toByteArray())
        override fun getOutputStream() = ByteArrayOutputStream()
        override fun waitFor() = code
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            if (code == 9) throw IllegalArgumentException("process has not exited")
            return finishes
        }
        override fun exitValue() = code
        override fun destroy() { destroyed = true }
        override fun destroyForcibly(): Process { destroy(); return this }
    }
    @Test fun separateStreams() = runBlocking {
        val r = ShellEngine { Fake() }.execute(listOf("test")) as PureResult.Success
        assertEquals("hello", r.value.stdout); assertEquals("error", r.value.stderr)
    }
    @Test fun nonzeroExitPreserved() = runBlocking {
        val r = ShellEngine { Fake(code = 7) }.execute(listOf("test")) as PureResult.Success
        assertEquals(7, r.value.exitCode)
    }
    @Test fun boundedOutput() = runBlocking {
        val r = ShellEngine { Fake(out = "abcdef", err = "xyz") }.execute(listOf("test"), maxBytes = 2) as PureResult.Success
        assertEquals("ab", r.value.stdout); assertEquals("xy", r.value.stderr)
        assertTrue(r.value.stdoutTruncated); assertTrue(r.value.stderrTruncated)
    }
    @Test fun timeoutDestroysProcess() = runBlocking {
        val p = Fake(finishes = false)
        val r = ShellEngine { p }.execute(listOf("test")) as PureResult.Failure
        assertEquals(PureErrorCode.TIMEOUT, r.error.code); assertTrue(p.destroyed)
    }
    @Test fun customWaiterBypassesIncompatibleTimedWait() = runBlocking {
        var invoked = false
        val p = Fake(code = 9)
        val r = ShellEngine(awaitExit = { process, nanos ->
            assertSame(p, process)
            assertTrue(nanos > 0)
            invoked = true
            true
        }) { p }.execute(listOf("test")) as PureResult.Success
        assertTrue(invoked)
        assertEquals(9, r.value.exitCode)
    }
    @Test fun customWaiterTimeoutDestroysProcess() = runBlocking {
        val p = Fake()
        val r = ShellEngine(awaitExit = { _, _ -> false }) { p }
            .execute(listOf("test")) as PureResult.Failure
        assertEquals(PureErrorCode.TIMEOUT, r.error.code)
        assertTrue(p.destroyed)
    }
    @Test fun invalidInput() = runBlocking {
        val r = ShellEngine { error("must not launch") }.execute(emptyList()) as PureResult.Failure
        assertEquals(PureErrorCode.INVALID_INPUT, r.error.code)
    }
    @Test fun denied() = runBlocking {
        val r = ShellEngine { throw SecurityException() }.execute(listOf("test")) as PureResult.Failure
        assertEquals(PureErrorCode.PERMISSION_DENIED, r.error.code)
    }
    @Test fun launchFailure() = runBlocking {
        val r = ShellEngine { throw java.io.IOException() }.execute(listOf("test")) as PureResult.Failure
        assertEquals(PureErrorCode.IO, r.error.code)
    }
}
