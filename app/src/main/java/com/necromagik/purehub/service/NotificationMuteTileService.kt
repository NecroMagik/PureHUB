package com.necromagik.purehub.service

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.necromagik.purehub.R
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect

class NotificationMuteTileService : TileService() {
    private var listening: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override fun onStartListening() {
        super.onStartListening()
        NotificationMuteController.start(applicationContext)
        listening?.cancel()
        listening = scope.launch { NotificationMuteController.state.collect { updateTile(it) } }
        NotificationMuteController.refresh()
    }
    override fun onStopListening() {
        listening?.cancel(); listening = null
        super.onStopListening()
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onClick() { super.onClick(); NotificationMuteController.toggle() }
    private fun updateTile(value: NotificationMuteState) {
        val tile = qsTile ?: return
        tile.state = when {
            value.busy || !value.canToggle -> Tile.STATE_UNAVAILABLE
            value.pending -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "Уведомления"
        tile.subtitle = if (value.busy) "Выполняется…" else value.message
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification_mute)
        tile.updateTile()
    }
}
