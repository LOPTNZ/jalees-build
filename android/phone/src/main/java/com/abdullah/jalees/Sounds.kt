package com.abdullah.jalees

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.IBinder
import jalees.base.tr
import jalees.data.Library
import jalees.reading.Reading
import jalees.ui.SessionShown

/** The running session as a notification with a live clock (the iPhone's Live Activity). */
object SessionNote {
    const val ID = 77
    @Volatile var last: SessionShown? = null
    private var cover: Pair<String, Bitmap?>? = null

    fun show(ctx: Context, s: SessionShown?) { last = s; if (s != null) post(ctx) else if (!SoundService.running) ctx.getSystemService(NotificationManager::class.java)?.cancel(ID) }
    fun post(ctx: Context) { if (allowed(ctx)) ctx.getSystemService(NotificationManager::class.java)?.notify(ID, build(ctx)) }
    fun allowed(ctx: Context) = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun open(ctx: Context, link: String, code: Int): PendingIntent = PendingIntent.getActivity(ctx, code, Intent(Intent.ACTION_VIEW, Uri.parse(link), ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun build(ctx: Context): Notification {
        val b = Notification.Builder(ctx, App.SESSION).setSmallIcon(R.drawable.ic_stat).setColor(0xFF1D564C.toInt()).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_PROGRESS).setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(open(ctx, "wird://session", 70))
        val s = last ?: return b.setContentTitle("جليس".tr).setContentText("أصوات القراءة شغّالة".tr).setShowWhen(false).build()
        val place = if (s.place.isEmpty()) "" else " · " + s.place.tr
        b.setContentTitle(s.title.ifEmpty { "جليس".tr })
        if (s.paused) b.setUsesChronometer(false).setShowWhen(false).setContentText("متوقفة مؤقتًا".tr + " · " + Reading.clock(s.elapsed) + place)
        else b.setUsesChronometer(true).setShowWhen(true).setWhen(s.start.toLong()).setContentText((if (s.listening) "تستمع" else "تقرأ").tr + place)
        picture(s.cover)?.let { b.setLargeIcon(it) }
        return b.build()
    }
    private fun picture(id: String?): Bitmap? { if (id == null) return null; cover?.let { if (it.first == id) return it.second }
        val d = Library.imageBytes(id) ?: return null; val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(d, 0, d.size, o); var half = 1; while (maxOf(o.outWidth, o.outHeight) / (half * 2) >= 256) half *= 2
        return BitmapFactory.decodeByteArray(d, 0, d.size, BitmapFactory.Options().apply { inSampleSize = half }).also { cover = id to it } }
}

/** Keeps the sound behind the reading going with the screen off. */
class SoundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val kind = i?.getStringExtra("kind")
        if (kind == null) halt() else {
            try { if (Build.VERSION.SDK_INT >= 29) startForeground(SessionNote.ID, SessionNote.build(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(SessionNote.ID, SessionNote.build(this)) } catch (_: Exception) {}
            running = true; Ambient.play(this, kind, i.getFloatExtra("volume", 0.6f))
        }
        return START_NOT_STICKY
    }
    // the session goes on without its sound: its notification stays
    private fun halt() { Ambient.stop(); running = false; stopForeground(if (SessionNote.last != null) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE); stopSelf(); if (SessionNote.last != null) SessionNote.post(this) }
    override fun onDestroy() { Ambient.stop(); running = false; super.onDestroy() }
    companion object {
        @Volatile var running = false
        fun set(ctx: Context, kind: String?, volume: Float) {
            val i = Intent(ctx, SoundService::class.java)
            if (kind == null) { if (!running) Ambient.stop() else try { ctx.startService(i) } catch (_: Exception) { Ambient.stop() }; return }
            if (running) { Ambient.play(ctx, kind, volume); return }
            // (not allowed to start one right now: at least it plays while the app is open)
            try { ctx.startForegroundService(i.putExtra("kind", kind).putExtra("volume", volume)) } catch (_: Exception) { Ambient.play(ctx, kind, volume) }
        }
    }
}
