package app.allbooks

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Фонова перевірка підписок раз на день через системний JobScheduler.
 * Без сторонніх залежностей: WorkManager (2.9.0 і 2.10.0) ламає збірку
 * цього проєкту на етапі залежностей, тому він не використовується.
 * Планується при запуску застосунку, якщо сповіщення ввімкнено.
 */
class SubCheckJobService : JobService() {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null

    companion object {
        // Найдовше чекати автозавантаження після перевірки.
        // 10 хв не вистачало: при багатьох книгах або повільному
        // інтернеті частина книг не встигала завантажитися.
        private const val MAX_WAIT_MS = 60 * 60 * 1000L
    }

    override fun onStartJob(params: JobParameters): Boolean {
        job = scope.launch {
            try {
                SubCheck.run(applicationContext)
                // Автозавантаження (OkHttp/SAF) — асинхронні: run() повертається
                // одразу після постановки в чергу. Чекаємо їх завершення,
                // інакше jobFinished дозволяє системі вбити процес посеред
                // книги. DownloadManager-завантаження чекати не треба:
                // їх веде системна служба, а не наш процес.
                val started = System.currentTimeMillis()
                while (Downloads.hasActiveDownloads() &&
                    System.currentTimeMillis() - started < MAX_WAIT_MS
                ) {
                    delay(1000)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.d("SubCheckJob failed: ${e.message}")
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }
}

object SubCheckScheduler {
    private const val JOB_ID = 1001

    fun schedule(context: Context) {
        try {
            val service = ComponentName(context, SubCheckJobService::class.java)
            val job = JobInfo.Builder(JOB_ID, service)
                .setPeriodic(TimeUnit.DAYS.toMillis(1))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build()
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            // Планування з тим самим id замінює завдання і починає
            // відлік доби заново — не чіпати вже заплановане.
            if (scheduler.getPendingJob(JOB_ID) == null) {
                scheduler.schedule(job)
            }
        } catch (e: Exception) {
            // Планування ніколи не повинно роняти запуск застосунку.
            AppLog.d("SubCheck schedule failed: ${e.message}")
        }
    }

    fun cancel(context: Context) {
        try {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            scheduler.cancel(JOB_ID)
        } catch (e: Exception) {
            AppLog.d("SubCheck cancel failed: ${e.message}")
        }
    }
}
