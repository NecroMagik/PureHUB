package com.necromagik.purehub.core.state

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** null means absent; empty string is a present value. Backend must reject incomplete reads. */
internal interface StateBackend {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String?)
}
internal data class StateChange(val key: String, val before: String?, val after: String?)
internal data class StateRecord(val changes: List<StateChange>, val attempted: Int, val applied: Boolean = false)
internal interface StateJournal {
    fun load(): StateRecord?
    fun save(record: StateRecord)
    fun clear()
}
internal enum class StateStatus { APPLIED, RESTORED, NOTHING_PENDING, BUSY, CONFLICT, RECOVERY_REQUIRED }
internal data class StateOutcome(val status: StateStatus, val conflicts: List<String> = emptyList())

/** One owner per journal/backend. Explicit recovery; never overwrite a detected external change. */
internal class StateEngine(private val backend: StateBackend, private val journal: StateJournal) {
    private val lock = Mutex()
    suspend fun apply(values: Map<String, String?>, acceptBefore: (StateChange) -> Boolean = { true }): StateOutcome = withContext(Dispatchers.IO) {
        lock.withLock {
            require(values.isNotEmpty() && values.size <= 64 && values.keys.all { it.matches(Regex("[A-Za-z0-9_.:-]{1,128}")) })
            if (journal.load() != null) return@withLock StateOutcome(StateStatus.BUSY)
            val changes = values.map { (key, value) -> StateChange(key, backend.read(key), value) }
            if (changes.any { !acceptBefore(it) }) return@withLock StateOutcome(StateStatus.CONFLICT)
            var record = StateRecord(changes, 0)
            journal.save(record)
            for ((i, change) in changes.withIndex()) {
                if (backend.read(change.key) != change.before) return@withLock StateOutcome(StateStatus.CONFLICT, listOf(change.key))
                // Write-ahead intent: survives a crash between write and verification.
                record = record.copy(attempted = i + 1)
                journal.save(record)
                backend.write(change.key, change.after)
                if (backend.read(change.key) != change.after) return@withLock StateOutcome(StateStatus.RECOVERY_REQUIRED)
            }
            journal.save(record.copy(applied = true))
            StateOutcome(StateStatus.APPLIED)
        }
    }
    suspend fun restore(): StateOutcome = withContext(Dispatchers.IO) {
        lock.withLock {
            var record = journal.load() ?: return@withLock StateOutcome(StateStatus.NOTHING_PENDING)
            while (record.attempted > 0) {
                val change = record.changes[record.attempted - 1]
                val current = backend.read(change.key)
                if (current != change.before) {
                    if (current != change.after) return@withLock StateOutcome(StateStatus.CONFLICT, listOf(change.key))
                    backend.write(change.key, change.before)
                    if (backend.read(change.key) != change.before) return@withLock StateOutcome(StateStatus.RECOVERY_REQUIRED, listOf(change.key))
                }
                record = record.copy(attempted = record.attempted - 1, applied = false)
                journal.save(record)
            }
            journal.clear()
            StateOutcome(StateStatus.RESTORED)
        }
    }
}
