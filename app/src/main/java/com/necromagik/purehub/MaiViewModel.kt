package com.necromagik.purehub

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.necromagik.purehub.service.ProcessManager
import com.necromagik.purehub.service.PureHubForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.necromagik.purehub.core.privilege.PrivilegeManager
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import com.necromagik.purehub.core.shell.PureShell
import com.necromagik.purehub.core.PureResult

private const val TAG = "PureHUB-Diag"

data class PureHubUiState(
    val isShizukuRunning: Boolean = false,
    val hasShizukuPermission: Boolean = false,
    val isServiceRunning: Boolean = false
)

class MainViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(PureHubUiState())
    val uiState: StateFlow<PureHubUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            PrivilegeManager.state.collect { snapshot ->
                _uiState.update {
                    it.copy(
                        isShizukuRunning = snapshot.binderAlive,
                        hasShizukuPermission = snapshot.ready,
                        isServiceRunning = if (snapshot.ready) it.isServiceRunning else false
                    )
                }
            }
        }

        PureHubForegroundService.onServiceStateChanged = { running ->
            _uiState.update { it.copy(isServiceRunning = running) }
        }

        checkShizukuStatus()
    }

    fun checkShizukuStatus() = PrivilegeManager.refresh()

    private var snapshotJob: Job? = null

    fun logProcessSnapshot(stage: String) {
        if (snapshotJob?.isActive == true) return
        snapshotJob = viewModelScope.launch(Dispatchers.IO) {
            val ready = withTimeoutOrNull(3000L) { PrivilegeManager.state.first { it.ready } }
            if (ready == null) {
                Log.i(TAG, "[Snapshot] $stage: skipped (privilege not ready)")
                return@launch
            }
            when (val result = PureShell.processSnapshot()) {
                is PureResult.Success -> {
                    val output = result.value
                    Log.i(TAG, "[Snapshot] $stage: exit=${output.exitCode}, truncated=${output.stdoutTruncated}")
                    if (output.exitCode == 0) {
                        output.stdout.lineSequence().filter { line ->
                            line.trim().split(Regex("\\s+")).lastOrNull()?.let { name ->
                                name == "com.necromagik.purehub" || name == "com.necromagik.purehub:service"
                            } == true
                        }.forEach { Log.d(TAG, it) }
                    }
                }
                is PureResult.Failure -> Log.w(TAG, "[Snapshot] $stage: ${result.error.code}: ${result.error.message}")
            }
        }
    }

    /**
     * Синхронизирует положение тумблера с реальными процессами в системе:
     * - Если тумблер должен быть выключен, но процесс :service висит — убивает его.
     * - Если процесс :service реально работает (или несколько) — оставляет один последний и включает тумблер.
     */
    fun syncServiceStateWithReality(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val isTargetEnabled = ProcessManager.isMusicTargetEnabled(context)
            val alivePids = ProcessManager.getMusicServicePids()
            val isProcessAlive = alivePids.isNotEmpty()

            Log.i(TAG, "[Sync] targetEnabled=$isTargetEnabled, alivePids=$alivePids, fgRunning=${PureHubForegroundService.isRunning}")

            val finalRunningState = when {
                !isTargetEnabled && isProcessAlive -> {
                    Log.w(TAG, "[Sync] Обнаружены зомби при выключенном тумблере! Зачистка...")
                    ProcessManager.forceStopMusicProcessesOnly(context)
                    false
                }
                isTargetEnabled && isProcessAlive -> {
                    ProcessManager.deduplicateMusicServiceProcesses()
                    true
                }
                isTargetEnabled && !isProcessAlive -> {
                    Log.w(TAG, "[Sync] Тумблер включен, но процесс :service упал. Перезапуск...")
                    val intent = Intent(context, PureHubForegroundService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                    true
                }
                else -> false
            }

            _uiState.update { it.copy(isServiceRunning = finalRunningState) }
        }
    }

    fun requestShizukuPermission() = PrivilegeManager.requestPermission()

    fun toggleService(context: Context) {
        val nextState = !_uiState.value.isServiceRunning
        ProcessManager.setMusicTargetEnabled(context, nextState)
        _uiState.update { it.copy(isServiceRunning = nextState) }

        viewModelScope.launch(Dispatchers.IO) {
            if (nextState) {
                ProcessManager.killOldZombieProcesses()
                val intent = Intent(context, PureHubForegroundService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } else {
                val intent = Intent(context, PureHubForegroundService::class.java)
                context.stopService(intent)
                ProcessManager.killOldZombieProcesses()
            }
        }
    }

    fun executeForceStop(context: Context) {
        _uiState.update { it.copy(isServiceRunning = false) }
        viewModelScope.launch(Dispatchers.IO) {
            ProcessManager.forceStopMusicProcessesOnly(context)
            ProcessManager.logRunningProcessesSnapshot("After Force Stop Music")
        }
    }

    override fun onCleared() {
        super.onCleared()
        PureHubForegroundService.onServiceStateChanged = null
    }
}