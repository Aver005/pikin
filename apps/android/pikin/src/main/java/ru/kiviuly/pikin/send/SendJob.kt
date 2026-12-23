package ru.kiviuly.pikin.send

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ru.kiviuly.pikin.Pikin
import ru.kiviuly.pikin.R
import java.io.IOException

private const val JOB = 4780
private const val CHANNEL = "pikin-send"

/** Отправка, которую начал человек: Android не прерывает её, когда экран закрыли. */
class SendJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        setNotification(params, JOB, notification(), JOB_END_NOTIFICATION_POLICY_REMOVE)
        work = scope.launch {
            try {
                Pikin.of(this@SendJob).sender.run()
            } catch (error: IOException) {
                Log.e("Pikin", "очередь не записалась", error)
            } finally {
                // Комп не нашёлся — не долбим его из фона: очередь цела, решает человек.
                if (isActive) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Отправка на комп", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.pikin_send)
            .setContentTitle("Фото летят на комп")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()
    }

    companion object {
        /** Из фона такую работу начинать нельзя, тогда ответ `false`: продолжим, когда галерею откроют. */
        fun start(context: Context): Boolean {
            val jobs = context.getSystemService(JobScheduler::class.java)
            // Уже идёт: она сама заберёт новые посылки из очереди.
            if (Pikin.of(context).sender.state.value is Sending.Flying) return true
            val network = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                // По умолчанию запрос строже, чем нужно: при части настроек сети работа не начнётся.
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            val answer = jobs.schedule(
                JobInfo.Builder(JOB, ComponentName(context, SendJob::class.java))
                    .setUserInitiated(true)
                    .setRequiredNetwork(network)
                    .setEstimatedNetworkBytes(0, JobInfo.NETWORK_BYTES_UNKNOWN.toLong())
                    .build(),
            )
            return answer == JobScheduler.RESULT_SUCCESS
        }
    }
}
