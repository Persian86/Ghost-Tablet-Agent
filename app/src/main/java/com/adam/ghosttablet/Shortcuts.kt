package com.adam.ghosttablet

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews

/**
 * Section 5 — one-tap Ghost.
 *   • Quick Settings tile (pull down the shade → Ghost): starts talking.
 *   • Home screen widget: "Talk" and "Look" buttons.
 * If "Hey Ghost" is on, the service already holds the microphone, so the tile
 * starts talking without opening the app. Otherwise it opens Ghost and starts
 * there, because Android only hands out the mic to an app on screen.
 */
object Shortcuts {
    fun openIntent(ctx: Context, camera: Boolean = false): Intent =
        IntentGuard.stamp(ctx, Intent(ctx, if (camera) MainActivity::class.java else HubActivity::class.java)
            .setAction(if (camera) ACTION_LOOK else ACTION_TALK)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))

    fun openPending(ctx: Context, camera: Boolean = false): PendingIntent =
        PendingIntent.getActivity(ctx, if (camera) 41 else 40, openIntent(ctx, camera),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    const val ACTION_TALK = "com.adam.ghosttablet.SHORTCUT_TALK"
    const val ACTION_LOOK = "com.adam.ghosttablet.SHORTCUT_LOOK"
}

class GhostTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = if (LiveSession.current != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "Ghost"
            if (Build.VERSION.SDK_INT >= 29) subtitle = if (LiveSession.current != null) "Listening" else "Tap to talk"
            updateTile()
        }
    }

    override fun onClick() {
        if (!Prefs.isPaired(this)) { open(); return }
        if (LiveSession.current != null) { GhostService.stopTalking(this); onStartListening(); return }
        if (GhostService.instance?.holdsMic == true) {
            GhostService.talk(this)                 // the mic is already Ghost's — no need to open the app
            qsTile?.apply { state = Tile.STATE_ACTIVE; updateTile() }
        } else open()
    }

    private fun open() {
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(Shortcuts.openPending(this))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(Shortcuts.openIntent(this))
        }
    }
}

class GhostWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(ctx.packageName, R.layout.widget_ghost).apply {
            setOnClickPendingIntent(R.id.widget_talk, Shortcuts.openPending(ctx))
            setOnClickPendingIntent(R.id.widget_look, Shortcuts.openPending(ctx, camera = true))
        }
        mgr.updateAppWidget(ids, views)
    }

    companion object {
        fun refresh(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, GhostWidget::class.java))
            if (ids.isNotEmpty()) GhostWidget().onUpdate(ctx, mgr, ids)
        }
    }
}
