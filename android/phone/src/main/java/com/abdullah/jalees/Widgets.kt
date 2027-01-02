package com.abdullah.jalees

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import jalees.base.Lang
import jalees.base.tr
import jalees.data.Library
import jalees.settings.Lock
import jalees.ui.host
import jalees.widgets.Widget
import jalees.widgets.WidgetFeed
import jalees.widgets.widget
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** The home screen's widgets: each a picture Jalees draws at the size it was given, upright and on its side. */
abstract class JaleesWidget(private val w: Widget) : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = Widgets.draw(c, m, w, ids)
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = Widgets.draw(c, m, w, intArrayOf(id))
}
class BookWidget : JaleesWidget(Widget.Book)
class NovelsWidget : JaleesWidget(Widget.Novels)
class QuoteWidget : JaleesWidget(Widget.Quote)

object Widgets {
    private val kinds = mapOf(Widget.Book to BookWidget::class.java, Widget.Novels to NovelsWidget::class.java, Widget.Quote to QuoteWidget::class.java)
    private var last: Any? = null
    /** (nothing is drawn when what they show is as it was) */
    fun update(c: Context, always: Boolean = false) { val m = AppWidgetManager.getInstance(c) ?: return; val here = kinds.mapValues { (_, k) -> m.getAppWidgetIds(ComponentName(c, k)) }.filter { it.value.isNotEmpty() }; if (here.isEmpty()) return
        val b = WidgetFeed.book(); val st = Library.state; val now = listOf(Lock.on, Lang.english, st.settings.accent, LocalDate.now(), st.todayMin.toInt(), st.daily, b, b?.let(WidgetFeed::fresh), WidgetFeed.novels().map { listOf(it.title, it.unread, it.fresh, it.last) }, WidgetFeed.quote()?.second, here.mapValues { it.value.toList() }); if (now == last && !always) return; last = now
        for ((w, ids) in here) draw(c, m, w, ids); midnight(c) }
    fun draw(c: Context, m: AppWidgetManager, w: Widget, ids: IntArray) { for (id in ids) { val o = m.getAppWidgetOptions(id); fun n(k: String, d: Int): Int { return o.getInt(k, 0).let { if (it <= 0) d else it } }
        val up = one(c, w, n(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 160), n(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 160)); val side = one(c, w, n(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 160), n(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160)); try { m.updateAppWidget(id, RemoteViews(side, up)) } catch (_: RuntimeException) {} } }
    private fun one(c: Context, w: Widget, wide: Int, high: Int): RemoteViews { val d = c.resources.displayMetrics.density.coerceAtMost(2.75f); val i = picture(c, w, (wide.coerceIn(100, 480) * d).roundToInt(), (high.coerceIn(60, 480) * d).roundToInt(), d)
        return RemoteViews(c.packageName, R.layout.widget).apply { setImageViewBitmap(R.id.picture, i.asAndroidBitmap()); setContentDescription(R.id.picture, WidgetFeed.said(w)); setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(c, 900 + w.ordinal, Intent(Intent.ACTION_VIEW, Uri.parse(WidgetFeed.link(w)), c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) } }
    private fun picture(c: Context, w: Widget, wide: Int, high: Int, d: Float): ImageBitmap { val i = ImageBitmap(wide, high); val den = Density(d, c.resources.configuration.fontScale); val dir = if (Lang.english) LayoutDirection.Ltr else LayoutDirection.Rtl; val cover = WidgetFeed.book()?.cover?.takeIf { w == Widget.Book && !Lock.on }?.let(Library::imageBytes)?.let { host.decode(it, 420) }
        CanvasDrawScope().draw(den, dir, Canvas(i), Size(wide.toFloat(), high.toFloat())) { widget(w, TextMeasurer(createFontFamilyResolver(c), den, dir), fonts, cover) }; return i }
    /** a new day: today's minutes start again, another quote; not worth waking the phone for */
    private fun midnight(c: Context) { val at = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 60_000; c.getSystemService(AlarmManager::class.java)?.set(AlarmManager.RTC, at, PendingIntent.getBroadcast(c, 990, Intent(c, AlarmReceiver::class.java).setAction("jalees.alarm.midnight").putExtra("id", "midnight"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
}

/** «كمّل قراءتي» among the phone's quick settings. */
class ContinueTile : TileService() {
    override fun onStartListening() { qsTile?.apply { state = Tile.STATE_INACTIVE; label = "كمّل قراءتي".tr; updateTile() } }
    override fun onClick() { val i = Intent(Intent.ACTION_VIEW, Uri.parse("wird://continue"), this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 991, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i) }
}
