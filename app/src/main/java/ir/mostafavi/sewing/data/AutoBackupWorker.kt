package ir.mostafavi.sewing.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Runs automatic backups in persistent work so process shutdown cannot cancel an in-flight export. */
class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            BackupManager.exportAutomatic(applicationContext, AppDatabase.get(applicationContext))
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
