package com.salim.phoneguard

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** زرار في القائمة اللي بتنزل من فوق: يقفل/يفتح الرنة المميزة بلمسة (للاجتماعات) */
class RingTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        val p = Prefs(this)
        p.ringEnabled = !p.ringEnabled
        if (!p.ringEnabled) RingPlayer.stopNow()
        render()
    }

    private fun render() {
        val t = qsTile ?: return
        val on = Prefs(this).ringEnabled
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "الرنة المميزة"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (on) "شغالة" else "مقفولة"
        t.updateTile()
    }

    companion object {
        fun refresh(ctx: Context) {
            try {
                requestListeningState(ctx, ComponentName(ctx, RingTile::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
