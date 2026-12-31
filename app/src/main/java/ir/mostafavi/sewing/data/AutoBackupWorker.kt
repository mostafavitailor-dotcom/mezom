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
        if (BackupManager.getAutoBackupFolder(applicationContext) == null) {
            return Result.success()
        }
        return try {
            BackupManager.exportAutomatic(applicationContext, AppDatabase.get(applicationContext))
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
