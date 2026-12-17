package com.bunnyos.steps

import android.content.Context
import androidx.concurrent.futures.await
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerCallback
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.PassiveListenerConfig
import kotlinx.coroutines.CompletableDeferred

internal val dailyStepConfig = PassiveListenerConfig.builder().setDataTypes(setOf(DataType.STEPS_DAILY)).build()

internal class StepReader(context: Context) {
    private val app = context.applicationContext
    private val counter = StepCounterReader(context)

    suspend fun monitor() {
        val failure = CompletableDeferred<Nothing>()
        val client = HealthServices.getClient(app).passiveMonitoringClient
        val callback = object : PassiveListenerCallback {
            override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
                StepHistoryStore.get(app).record(dataPoints)
            }

            override fun onPermissionLost() { failure.completeExceptionally(SecurityException()) }
            override fun onRegistrationFailed(throwable: Throwable) { failure.completeExceptionally(throwable) }
        }

        val capabilities = client.getCapabilitiesAsync().await()
        if (DataType.STEPS_DAILY !in capabilities.supportedDataTypesPassiveMonitoring) {
            android.util.Log.i("bunnyOS.steps", "daily steps not listed; using the step counter sensor")
            if (hasStepCounter(app)) return counter.monitor()
            throw UnsupportedOperationException("Daily steps unavailable")
        }
        client.setPassiveListenerCallback(dailyStepConfig, callback)
        try {
            failure.await()
        } finally {
            client.clearPassiveListenerCallbackAsync()
        }
    }
}
