package com.narostudios.launcher.launcher.downloads

import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.launcher.versions.LoaderType
import kotlinx.coroutines.flow.first

/** Schedules installs on WorkManager so they survive leaving the screen; progress is read back from Room. */
object InstallQueue {
    private suspend fun constraints(c: AppContainer) = Constraints.Builder().setRequiredNetworkType(
        if (c.settings.settings.first().wifiOnlyDownloads) NetworkType.UNMETERED else NetworkType.CONNECTED).build()

    suspend fun vanilla(c: AppContainer, version: String) {
        val id = InstallWorker.trackerId(InstallWorker.KIND_VANILLA, version, null)
        c.downloadTracker.queued(id, "Minecraft $version")
        val req = OneTimeWorkRequestBuilder<InstallWorker>().setInputData(InstallWorker.vanillaInput(version)).setConstraints(constraints(c)).build()
        WorkManager.getInstance(c.app).enqueueUniqueWork(id, ExistingWorkPolicy.KEEP, req)
    }

    suspend fun loader(c: AppContainer, type: LoaderType, mc: String, loaderVersion: String) {
        val id = InstallWorker.trackerId(InstallWorker.KIND_LOADER, mc, loaderVersion)
        c.downloadTracker.queued(id, "${type.displayName} $loaderVersion for $mc")
        val req = OneTimeWorkRequestBuilder<InstallWorker>().setInputData(InstallWorker.loaderInput(type, mc, loaderVersion)).setConstraints(constraints(c)).build()
        WorkManager.getInstance(c.app).enqueueUniqueWork(id, ExistingWorkPolicy.KEEP, req)
    }

    suspend fun cancel(c: AppContainer, id: String) {
        WorkManager.getInstance(c.app).cancelUniqueWork(id)
        val row = c.db.downloads().get(id)
        // A queued job that never started will not run its own cancellation handler.
        if (row != null && row.state == DownloadState.QUEUED) c.downloadTracker.cancelled(id, row.label)
    }
}
