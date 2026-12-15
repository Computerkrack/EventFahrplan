package nerd.tuxmobil.fahrplan.congress.sync

import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class FavoriteSyncJobService : JobService() {

    private val serviceScopes = ConcurrentHashMap<Int, CoroutineScope>()

    override fun onStartJob(params: JobParameters): Boolean {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serviceScopes[params.jobId] = scope
        scope.launch {
            var retry = false
            try {
                val config = NextcloudCredentialsStore(applicationContext).read()
                if (config?.enabled == true) {
                    NextcloudFavoritesSynchronizer(applicationContext).sync(config)
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Log.e(TAG, "Nextcloud favorites sync failed.", exception)
                retry = params.jobId == FavoriteSyncScheduler.IMMEDIATE_JOB_ID
            } finally {
                if (scope.coroutineContext.isActive) {
                    jobFinished(params, retry)
                }
                scope.cancel()
                serviceScopes.remove(params.jobId, scope)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        serviceScopes.remove(params.jobId)?.cancel()
        return true
    }

    private companion object {
        const val TAG = "FavoriteSyncJob"
    }
}
