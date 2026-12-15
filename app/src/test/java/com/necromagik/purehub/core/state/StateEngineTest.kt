package com.necromagik.purehub.core.state

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files

class StateEngineTest {
    private class Backend : StateBackend {
        val values = mutableMapOf<String, String>()
        var fail = false
        override suspend fun read(key: String) = values[key]
        override suspend fun write(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
            if (fail) error("Interrupted after write")
        }
    }
    private fun scenario(block: suspend (Backend, FileStateJournal) -> Unit) = runBlocking {
        val dir = Files.createTempDirectory("pure-state").toFile()
        try { block(Backend(), FileStateJournal(dir.resolve("journal"))) } finally { dir.deleteRecursively() }
    }
    @Test fun absentAndEmpty() = scenario { b, j ->
        b.values["empty"] = ""
        val e = StateEngine(b,j)
        assertEquals(StateStatus.APPLIED,e.apply(mapOf("absent" to "x", "empty" to "y")).status)
        assertEquals(StateStatus.RESTORED,e.restore().status)
        assertNull(b.values["absent"]); assertEquals("",b.values["empty"])
    }
    @Test fun recoveryAfterWriteFailure() = scenario { b,j ->
        b.fail = true
        try { StateEngine(b,j).apply(mapOf("a" to "x")); fail("Expected failure") } catch (_: IllegalStateException) {}
        assertEquals(1,j.load()!!.attempted)
        b.fail = false
        assertEquals(StateStatus.RESTORED,StateEngine(b,j).restore().status)
        assertNull(b.values["a"])
    }
    @Test fun externalChangePreserved() = scenario { b,j ->
        val e = StateEngine(b,j); e.apply(mapOf("a" to "x")); b.values["a"] = "user"
        assertEquals(StateStatus.CONFLICT,e.restore().status); assertEquals("user",b.values["a"]); assertNotNull(j.load())
    }
    @Test fun secondApplyBlocked() = scenario { b,j ->
        val e = StateEngine(b,j); e.apply(mapOf("a" to "x"))
        assertEquals(StateStatus.BUSY,e.apply(mapOf("b" to "y")).status); assertNull(b.values["b"])
    }
    @Test fun emptyRecovery() = scenario { b,j -> assertEquals(StateStatus.NOTHING_PENDING,StateEngine(b,j).restore().status) }
    @Test fun journalRoundTrip() = scenario { _,j ->
        val record = StateRecord(listOf(StateChange("a",null,""),StateChange("b","null",null)),1)
        j.save(record); assertEquals(record,j.load()); j.clear(); assertNull(j.load())
    }
}
