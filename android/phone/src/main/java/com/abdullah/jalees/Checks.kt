package com.abdullah.jalees

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import jalees.novels.NewChapters
import jalees.ui.ui
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** New chapters looked for with Jalees closed, about once an hour, when Android lets it. */
class CheckJob : JobService() {
    private var job: Job? = null
    override fun onStartJob(p: JobParameters): Boolean { job = ui.launch { try { NewChapters.checkIfDue(3000.0); jalees.data.Library.saveNow() } finally { jalees.ui.host.widgets(); jobFinished(p, false) } }; return true }
    override fun onStopJob(p: JobParameters): Boolean { job?.cancel(); return true }
    companion object { private const val ID = 7
        /** (asked for once: asking again would start its hour anew) */
        fun set(c: Context, on: Boolean) { val s = c.getSystemService(JobScheduler::class.java) ?: return; if (!on) { s.cancel(ID); return }; if (s.getPendingJob(ID) != null) return
            try { s.schedule(JobInfo.Builder(ID, ComponentName(c, CheckJob::class.java)).setPeriodic(3_600_000).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true).setPersisted(true).build()) } catch (_: RuntimeException) {} } }
}
