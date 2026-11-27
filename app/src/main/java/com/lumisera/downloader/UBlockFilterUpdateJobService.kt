package com.lumisera.downloader

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object UBlockFilterUpdateScheduler {
    private const val JOB_ID = 19990909

    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
            ?: error("Android job scheduler is unavailable")
        if (scheduler.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(
            JOB_ID,
            ComponentName(context, UBlockFilterUpdateJobService::class.java)
        )
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setPeriodic(TimeUnit.DAYS.toMillis(7))
            .setPersisted(true)
            .build()
        check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS) {
            "Unable to schedule the weekly uBlock filter refresh"
        }
    }
}

class UBlockFilterUpdateJobService : JobService() {
    private var updateScope: CoroutineScope? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!isConnectedToWifi()) return false

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        updateScope = scope
        scope.launch {
            var retry = false
            try {
                HostBlocklist.update(applicationContext)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Weekly uBlock filter refresh failed", error)
                retry = true
            } finally {
                withContext(Dispatchers.Main) {
                    if (updateScope === scope) updateScope = null
                    jobFinished(params, retry)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        updateScope?.cancel()
        updateScope = null
        return true
    }

    private fun isConnectedToWifi(): Boolean {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return false
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private companion object {
        const val TAG = "UBlockFilterUpdate"
    }
}
