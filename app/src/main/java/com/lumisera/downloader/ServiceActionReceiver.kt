package com.lumisera.downloader

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Handles the three notification actions exposed by the persistent foreground notification.
 *
 * The actions are delivered as explicit broadcasts so they keep working while the app is in the
 * background; the receiver then forwards the work to [DownloadService].
 */
class ServiceActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            DownloadService.ACTION_EXIT -> {
                DownloadService.exit(context)
                closeAppTasks(context)
            }
            DownloadService.ACTION_START_ALL -> DownloadService.startAll(context)
            DownloadService.ACTION_STOP_ALL -> DownloadService.stopAll(context)
            else -> Log.w(TAG, "Ignoring unknown service action: ${intent.action}")
        }
    }

    /**
     * Removes the app from recents so the foreground service can be stopped cleanly.
     */
    private fun closeAppTasks(context: Context) {
        val activityManager = context.getSystemService(ActivityManager::class.java) ?: return
        activityManager.appTasks.forEach { task -> task.finishAndRemoveTask() }
    }

    private companion object {
        const val TAG = "ServiceActionReceiver"
    }
}
