package com.abdullah.jalees

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import jalees.base.tr
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Notifications at their time: a countdown's end, and the daily reminder (not on a day whose goal is met). */
object Alarms {
    private fun kept(c: Context) = c.getSharedPreferences("notify", Context.MODE_PRIVATE)
    private fun pending(c: Context, id: String) = PendingIntent.getBroadcast(c, id.hashCode(), Intent(c, AlarmReceiver::class.java).setAction("jalees.alarm.$id").putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun set(c: Context, at: Long, p: PendingIntent) { val am = c.getSystemService(AlarmManager::class.java) ?: return
        try { if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) } catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p) } }

    fun later(c: Context, id: String, at: Long, title: String, text: String) { kept(c).edit().putLong("n.$id.at", at).putString("n.$id.title", title).putString("n.$id.body", text).apply(); set(c, at, pending(c, id)) }
    fun cancel(c: Context, id: String) { c.getSystemService(AlarmManager::class.java)?.cancel(pending(c, id)); kept(c).edit().remove("n.$id.at").remove("n.$id.title").remove("n.$id.body").apply() }

    /** [time]: «21:00»; [skip]: today's goal is met already */
    fun remind(c: Context, on: Boolean, time: String, text: String, skip: Boolean) {
        kept(c).edit().putBoolean("rem.on", on).putString("rem.time", time).putString("rem.body", text).putString("rem.skip", if (skip) LocalDate.now().toString() else "").apply()
        if (on) reminder(c) else c.getSystemService(AlarmManager::class.java)?.cancel(pending(c, "rem"))
    }
    private fun reminder(c: Context) { val k = kept(c); if (!k.getBoolean("rem.on", false)) return
        val (h, m) = (k.getString("rem.time", null) ?: "21:00").split(":").map { it.trim().toIntOrNull() ?: 0 }.let { (it.getOrElse(0) { 21 }).coerceIn(0, 23) to (it.getOrElse(1) { 0 }).coerceIn(0, 59) }
        var at = LocalDate.now().atTime(h, m); if (!at.isAfter(LocalDateTime.now()) || k.getString("rem.skip", "") == LocalDate.now().toString()) at = at.plusDays(1)
        set(c, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pending(c, "rem")) }

    /** the phone restarted, or Jalees was updated: its alarms are gone */
    fun back(c: Context) { reminder(c); Widgets.update(c, true); val k = kept(c); for (n in k.all.keys.filter { it.startsWith("n.") && it.endsWith(".at") }) { val id = n.removePrefix("n.").removeSuffix(".at"); val at = k.getLong(n, 0); if (at > System.currentTimeMillis()) set(c, at, pending(c, id)) else cancel(c, id) } }

    fun fired(c: Context, id: String) { val k = kept(c); if (id == "midnight") { Widgets.update(c, true); return }
        if (id == "rem") { if (k.getBoolean("rem.on", false) && k.getString("rem.skip", "") != LocalDate.now().toString()) show(c, 41, App.REMIND, "حان وقت القراءة".tr, k.getString("rem.body", "") ?: ""); reminder(c); return }
        val t = k.getString("n.$id.title", null) ?: return; show(c, 140 + (id.hashCode() and 0xff), App.TIMER, t, k.getString("n.$id.body", "") ?: ""); cancel(c, id) }
    fun show(c: Context, n: Int, channel: String, title: String, text: String, link: String = if (channel == App.TIMER) "wird://session" else "wird://open") { if (!SessionNote.allowed(c)) return
        c.getSystemService(NotificationManager::class.java)?.notify(n, Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_stat).setColor(0xFF1D564C.toInt()).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(SessionNote.open(c, link, n)).build()) }
}
class AlarmReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { i.getStringExtra("id")?.let { Alarms.fired(c, it) } } }
class BootReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = Alarms.back(c) }
