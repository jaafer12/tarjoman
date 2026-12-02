package com.jaafer12.tarjoman

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews

/** Opening the app straight onto a listening mic, from outside it. */
object QuickMic {
    const val ACTION = "com.jaafer12.tarjoman.MIC"
    private const val EXTRA_LANG = "lang"

    fun intent(ctx: Context, lang: Lang): Intent = Intent(ctx, MainActivity::class.java)
        .setAction(ACTION).putExtra(EXTRA_LANG, lang.code)
        // reuse the open app instead of stacking a second one on it
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun pending(ctx: Context, lang: Lang): PendingIntent = PendingIntent.getActivity(
        ctx, if (lang == Lang.AR) 1 else 2, intent(ctx, lang), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** The language asked for, or null when [i] is not a quick-mic launch. */
    fun langOf(i: Intent?): Lang? = if (i?.action == ACTION) Lang.of(i.getStringExtra(EXTRA_LANG)) else null
}

/** The home-screen widget: two mics, Arabic and Persian. */
class MicWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(ctx.packageName, R.layout.widget_mic).apply {
            setOnClickPendingIntent(R.id.mic_ar, QuickMic.pending(ctx, Lang.AR))
            setOnClickPendingIntent(R.id.mic_fa, QuickMic.pending(ctx, Lang.FA))
        }
        manager.updateAppWidget(ids, views)
    }
}

/** A tile in the quick-settings panel (swipe down from the top): one tap and the app listens to Arabic. */
class MicTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "ترجمان"
            if (Build.VERSION.SDK_INT >= 29) subtitle = "احچي بالعربي"
            updateTile()
        }
    }

    override fun onClick() {
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(QuickMic.pending(this, Lang.AR))
        else @Suppress("DEPRECATION") startActivityAndCollapse(QuickMic.intent(this, Lang.AR))
    }
}
