package com.necromagik.purehub.service

import android.content.Context
import android.util.Log
import com.necromagik.purehub.core.PureResult
import com.necromagik.purehub.core.privilege.PrivilegeManager
import com.necromagik.purehub.core.shell.PureShell
import com.necromagik.purehub.core.shell.ShellOutput
import com.necromagik.purehub.core.state.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class NotificationMuteState(
    val pending: Boolean = false,
    val busy: Boolean = true,
    val canToggle: Boolean = false,
    val message: String = "Проверка состояния…"
)

internal object NotificationMuteController {
    private const val TAG = "PureHUB-NotifMute"
    private const val KEY = "zen_mode"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(NotificationMuteState())
    val state = mutable.asStateFlow()
    private lateinit var journal: FileStateJournal
    private lateinit var engine: StateEngine
    private var started = false

    // Application lifetime; UI and tile share a single journal and operation owner.
    fun start(context: Context) {
        if (started) return
        started = true
        journal = FileStateJournal(File(context.noBackupFilesDir, "notification-state.bin"))
        engine = StateEngine(ZenBackend(), journal)
        scope.launch { PrivilegeManager.state.collect { refreshNow() } }
    }

    fun refresh() { if (started) scope.launch { refreshNow() } }

    private suspend fun refreshNow() = mutex.withLock { publish() }

    private suspend fun publish(note: String? = null) {
        val next = withContext(Dispatchers.IO) {
            try {
                val record = journal.load()
                if (!PrivilegeManager.state.value.ready) {
                    NotificationMuteState(record != null, false, false, "Требуется Shizuku")
                } else {
                    val mode = ZenBackend().read(KEY)
                    val pending = record != null
                    val message = when {
                        note != null -> note
                        pending && mode == "3" && record?.applied == true -> "Только будильники · PureHUB"
                        pending -> "Требуется восстановление"
                        mode != "0" -> "DND включён вне PureHUB"
                        else -> "Обычный приём уведомлений"
                    }
                    NotificationMuteState(pending, false, pending || mode == "0", message)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Log.w(TAG, "State read failed", e)
                NotificationMuteState(mutable.value.pending, false, false, "Состояние недоступно · журнал сохранён")
            }
        }
        mutable.value = next
    }

    fun toggle() {
        if (!started || mutable.value.busy || !mutable.value.canToggle) return
        mutable.value = mutable.value.copy(busy = true)
        scope.launch {
            mutex.withLock {
                mutable.value = mutable.value.copy(busy = true)
                var note: String? = null
                try {
                    if (!PrivilegeManager.state.value.ready) error("Privilege unavailable")
                    val outcome = withContext(Dispatchers.IO) {
                        val record = journal.load()
                        if (record != null) engine.restore()
                        else {
                            // Do not weaken or claim an existing user-owned DND session.
                            check(ZenBackend().read(KEY) == "0") { "External DND active" }
                            engine.apply(mapOf(KEY to "3")) { it.before == "0" }
                        }
                    }
                    Log.i(TAG, "Transaction: ${outcome.status}")
                    note = when (outcome.status) {
                        StateStatus.APPLIED, StateStatus.RESTORED, StateStatus.NOTHING_PENDING -> null
                        StateStatus.CONFLICT -> "Конфликт настроек · журнал сохранён"
                        else -> "Требуется восстановление"
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    Log.w(TAG, "Transaction failed; journal retained", e)
                    note = "Операция не завершена · проверьте DND"
                } finally { publish(note) }
            }
        }
    }

    private class ZenBackend : StateBackend {
        override suspend fun read(key: String): String {
            require(key == KEY)
            return checked(PureShell.readZenMode()).stdout.trim().also {
                check(it in setOf("0", "1", "2", "3")) { "Invalid zen_mode" }
            }
        }
        override suspend fun write(key: String, value: String?) {
            require(key == KEY)
            val current = read(key)
            // Never replace a foreign priority/total-silence mode.
            check(current in setOf("0", "3")) { "External DND mode" }
            val mode = when (value) { "0" -> "off"; "3" -> "alarms"; else -> error("Unsupported restore mode") }
            checked(PureShell.setZenMode(mode))
            repeat(10) {
                if (read(key) == value) return
                delay(50)
            }
            error("DND verification failed")
        }
        private fun checked(result: PureResult<ShellOutput>): ShellOutput = when (result) {
            is PureResult.Failure -> error("Shell ${result.error.code}: ${result.error.message}")
            is PureResult.Success -> result.value.also {
                check(it.exitCode == 0 && !it.stdoutTruncated && !it.stderrTruncated && it.stderr.isBlank()) { "Incomplete or failed shell result" }
            }
        }
    }
}
