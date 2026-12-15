package nerd.tuxmobil.fahrplan.congress.sync

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle

object FavoriteSyncScheduler {

    fun schedule(context: Context) {
        val config = NextcloudCredentialsStore(context).read() ?: return
        if (!config.enabled) {
            cancel(context)
            return
        }

        enqueueImmediate(context)
        scheduleJob(context, PERIODIC_JOB_ID, withBackoff = false)
            .setPeriodic(PERIODIC_INTERVAL_MILLIS)
            .build()
            .schedule(context)
    }

    fun cancel(context: Context) {
        jobScheduler(context).cancel(IMMEDIATE_JOB_ID)
        jobScheduler(context).cancel(PERIODIC_JOB_ID)
    }

    fun scheduleAfterFavoriteChange(context: Context) {
        val config = NextcloudCredentialsStore(context).read() ?: return
        if (config.enabled) enqueueImmediate(context)
    }

    private fun enqueueImmediate(context: Context) {
        scheduleJob(context, IMMEDIATE_JOB_ID, withBackoff = true)
            .build()
            .schedule(context)
    }

    private fun scheduleJob(
        context: Context,
        jobId: Int,
        withBackoff: Boolean,
    ): JobInfo.Builder {
        val builder = JobInfo.Builder(
            jobId,
            ComponentName(context, FavoriteSyncJobService::class.java),
        )
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setExtras(PersistableBundle())
        if (withBackoff) {
            builder.setBackoffCriteria(
                INITIAL_BACKOFF_MILLIS,
                JobInfo.BACKOFF_POLICY_EXPONENTIAL,
            )
        }
        return builder
    }

    private fun JobInfo.schedule(context: Context) {
        val result = jobScheduler(context).schedule(this)
        check(result == JobScheduler.RESULT_SUCCESS) {
            "Could not schedule Nextcloud favorites sync."
        }
    }

    private fun jobScheduler(context: Context): JobScheduler =
        context.getSystemService(JobScheduler::class.java)
            ?: error("JobScheduler is unavailable.")

    internal const val IMMEDIATE_JOB_ID = 40_030
    private const val PERIODIC_JOB_ID = 40_031
    private const val PERIODIC_INTERVAL_MILLIS = 15 * 60 * 1000L
    private const val INITIAL_BACKOFF_MILLIS = 30_000L
}
