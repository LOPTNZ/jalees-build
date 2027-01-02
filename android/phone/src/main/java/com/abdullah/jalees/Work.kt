package com.abdullah.jalees

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import jalees.base.tr
import jalees.novels.Connection

/** Chapters go on coming down with Jalees in the background: Android lets it while this stands, with its line among the notifications. */
class WorkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(ID, build(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, build(this)) } catch (_: Exception) { asked = false; stopSelf(); return START_NOT_STICKY }
        up = this; if (line == null) end(); return START_NOT_STICKY
    }
    private fun end() { up = null; asked = false; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    /** Android's limit for one day (six hours): what is left waits for the app to be opened */
    override fun onTimeout(startId: Int, type: Int) = end()
    override fun onDestroy() { if (up === this) { up = null; asked = false }; super.onDestroy() }
    companion object {
        private const val ID = 78; private var up: WorkService? = null; private var asked = false; private var line: String? = null
        fun set(c: Context, text: String?) { if (text == line && (text == null || asked)) return; line = text
            if (text == null) { up?.end(); return }
            if (up != null) { if (SessionNote.allowed(c)) c.getSystemService(NotificationManager::class.java)?.notify(ID, build(c)) }
            // (not allowed to start one from the background: it goes on while Android lets it)
            else if (!asked) try { asked = true; c.startForegroundService(Intent(c, WorkService::class.java)) } catch (_: Exception) { asked = false } }
        private fun build(c: Context): Notification = Notification.Builder(c, App.DOWNLOADS).setSmallIcon(R.drawable.ic_stat).setColor(0xFF1D564C.toInt()).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setCategory(Notification.CATEGORY_PROGRESS).setProgress(0, 0, true)
            .setContentTitle("تحميل الفصول".tr).setContentText((line ?: "").tr).setContentIntent(SessionNote.open(c, "wird://downloads", 78)).build()
    }
}

/** Whether the phone is connected at all, told to the downloads as it changes. */
fun watchConnection(c: Context) { val m = c.getSystemService(ConnectivityManager::class.java) ?: return; val main = Handler(Looper.getMainLooper()); Connection.heard(m.activeNetwork != null)
    try { m.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() { override fun onAvailable(n: Network) { main.post { Connection.heard(true) } }; override fun onLost(n: Network) { main.post { Connection.heard(m.activeNetwork != null) } } }) } catch (_: RuntimeException) {} }
