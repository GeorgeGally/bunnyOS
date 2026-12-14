package com.bunnyos.steps

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.concurrent.futures.await
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException

class StepHistoryService : PassiveListenerService() {
    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
        StepHistoryStore.get(this).record(dataPoints)
    }
}

class StepHistoryRegistration(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (applicationContext.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED)
            return Result.success()
        val client = HealthServices.getClient(applicationContext).passiveMonitoringClient
        return try {
            if (DataType.STEPS_DAILY in client.getCapabilitiesAsync().await().supportedDataTypesPassiveMonitoring) {
                client.setPassiveListenerServiceAsync(StepHistoryService::class.java, dailyStepConfig).await()
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            Result.failure()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("register-daily-steps", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<StepHistoryRegistration>().build())
        }
    }
}

class StepHistoryBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            StepHistoryRegistration.schedule(context)
        }
    }
}
