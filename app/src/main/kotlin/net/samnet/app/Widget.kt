package net.samnet.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews

/** Home-screen widget: status and a one-tap connect/disconnect. Its style is picked in Widget Studio. */
class SamWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = WidgetUpdater.update(ctx)
}

/** Widget and tile taps land here; without VPN permission yet, the app opens to ask for it. */
class ToggleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = WidgetUpdater.toggle(ctx)
}

object WidgetUpdater {
    /** (background, foreground) colours of the widget styles. */
    val styles = listOf(0xFF17151EL to 0xFFF2EFF8L, 0xFF7C3AEDL to 0xFFFFFFFFL, 0xFF0EA5E9L to 0xFFFFFFFFL, 0xFFF2EFF8L to 0xFF17151EL, 0xFF10B981L to 0xFFFFFFFFL, 0xFFEF4444L to 0xFFFFFFFFL)
    private val bgs = listOf(R.drawable.w_bg0, R.drawable.w_bg1, R.drawable.w_bg2, R.drawable.w_bg3, R.drawable.w_bg4, R.drawable.w_bg5)

    fun toggle(ctx: Context) {
        if (TunService.active) { TunService.stop(ctx); return }
        if (VpnService.prepare(ctx) != null) { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return }
        TunService.start(ctx)
    }

    fun update(ctx: Context) {
        runCatching {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SamWidget::class.java))
            if (ids.isEmpty()) return
            val st = TunService.state.value
            val style = Store.settings.value.widgetStyle.coerceIn(0, styles.lastIndex)
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setInt(R.id.w_root, "setBackgroundResource", bgs[style])
            val fg = styles[style].second.toInt()
            v.setTextColor(R.id.w_title, fg); v.setTextColor(R.id.w_sub, fg)
            v.setTextViewText(R.id.w_title, if (st.phase == VpnState.Phase.CONNECTED) I18n.t("connected") else if (st.phase == VpnState.Phase.CONNECTING) I18n.t("connecting") else "Sam net")
            v.setTextViewText(R.id.w_sub, if (st.label.isNotEmpty()) st.label else Store.settings.value.lastLabel.ifEmpty { I18n.t("connect") })
            v.setInt(R.id.w_icon, "setColorFilter", if (st.phase == VpnState.Phase.CONNECTED) 0xFF2FD27A.toInt() else fg)
            val pi = PendingIntent.getBroadcast(ctx, 7, Intent(ctx, ToggleReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_root, pi)
            mgr.updateAppWidget(ids, v)
        }
        if (Build.VERSION.SDK_INT >= 24) runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, SamTile::class.java)) }
    }
}

/** Quick Settings tile. */
class SamTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = if (TunService.active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; label = "Sam net"; icon = Icon.createWithResource(this@SamTile, R.drawable.ic_stat); updateTile() }
    }
    override fun onClick() {
        if (!TunService.active && VpnService.prepare(this) != null) {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE)) else @Suppress("DEPRECATION") startActivityAndCollapse(i)
            return
        }
        WidgetUpdater.toggle(this); onStartListening()
    }
}
