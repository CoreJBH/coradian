package com.corejbh.coradian.ai

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Looks through the notes while the phone charges and nobody uses it.
 *
 * Android starts this, at most a few times a day, and takes it back the moment the phone is
 * picked up or unplugged. It needs no permission and no notification, because it only runs
 * when it cannot be in anyone's way. It writes suggestions and never touches a note.
 */
class TidyJob : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val workshop = Workshop.of(this)
        if (!wanted(workshop)) return false
        work = scope.launch {
            val until = SystemClock.elapsedRealtime() + MAX_MILLIS
            val wasLoaded = workshop.engine.isLoaded()
            var later = false
            try {
                val snapshot = workshop.vault.snapshot()
                workshop.shelf.prune(snapshot.notes)
                val outcome = Tidier(workshop.shelf) { question ->
                    if (SystemClock.elapsedRealtime() > until) TidyReply.Stopped
                    else workshop.engine.tidy(question, ahead = true)
                }.run(snapshot.notes, snapshot.folders, snapshot.tags)
                later = outcome.end == Tidier.End.STOPPED || outcome.end == Tidier.End.WARM
            } finally {
                // Freeing the model would also stop an answer that has just begun with it.
                if (!wasLoaded && !workshop.onScreen) workshop.engine.unload()
                jobFinished(params, later)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        Workshop.of(this).engine.stopTidying()
        work?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ID = 41

        /** Android ends a job after ten minutes. This one ends itself before. */
        private const val MAX_MILLIS = 8L * 60 * 1000
        private const val EVERY_MILLIS = 6L * 60 * 60 * 1000

        private fun wanted(workshop: Workshop): Boolean =
            workshop.settings.aiEnabled && workshop.settings.tidyWhileCharging && workshop.models.firstModel() != null

        /** Plans the job, or takes it off the plan, as the settings say. */
        fun plan(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (!wanted(Workshop.of(context))) {
                scheduler.cancel(ID)
                return
            }
            // Planning it anew would begin the six hours again at every start of the app.
            if (scheduler.getPendingJob(ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(ID, ComponentName(context, TidyJob::class.java))
                    .setRequiresCharging(true)
                    .setRequiresDeviceIdle(true)
                    .setPeriodic(EVERY_MILLIS)
                    .build()
            )
        }
    }
}
