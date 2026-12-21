package com.rabbithole.app.data.recs

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.rabbithole.app.RabbitholeApp
import com.rabbithole.app.data.Recommender
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Makes the suggestions as a foreground job. The model call takes about a minute, and
 * the phone (Samsung's app freezer, stop reason "olaf") cuts the network of an app
 * about 15 seconds after it leaves the screen, and stops its ordinary background jobs
 * too. So a call tied to the home screen died whenever the reader switched apps. A
 * foreground job with a notification is left alone: started while the app is open, it
 * finishes after the reader has moved on.
 */
class PicksWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as RabbitholeApp).container
        val recommender = container.recommender
        val mode = inputData.getString(MODE) ?: AUTO
        return try {
            when (mode) {
                MORE -> { goForeground(); recommender.loadMore() }
                FORCE -> { goForeground(); recommender.refresh() }
                SUBJECT -> { goForeground(); recommender.forSubject(inputData.getString(SUBJECT).orEmpty()) }
                else -> {
                    // On its own it only works when there is something new to work from:
                    // reading since the last set (or a set from an older algorithm).
                    val articles = container.readingRepository.allArticles()
                    val set = recommender.cached()
                    val newReading = set == null || set.version < Recommender.VERSION ||
                        articles.any { it.lastReadAt > set.createdAt }
                    if (recommender.hasKey && articles.isNotEmpty() && newReading && recommender.isStale(set, articles.size)) {
                        goForeground()
                        recommender.refresh()
                    }
                }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "picks job ($mode) lost the connection, attempt $runAttemptCount", e)
            if (runAttemptCount < 1) Result.retry() else Result.failure(workDataOf(ERROR to "No connection. Try again."))
        } catch (e: Exception) {
            Log.w(TAG, "picks job ($mode) failed", e)
            Result.failure(workDataOf(ERROR to (e.message ?: "Couldn't get suggestions.")))
        }
    }

    /**
     * Asks to keep running after the app leaves the screen. Refused when the app is
     * already in the background; the work then runs as an ordinary job and may be cut.
     */
    private suspend fun goForeground() {
        runCatching {
            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Finding articles", NotificationManager.IMPORTANCE_LOW)
            )
            val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Finding articles for you")
                .setContentText("Reading your history. This takes about a minute.")
                .setOngoing(true)
                .build()
            setForeground(ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        }.onFailure { Log.w(TAG, "could not go foreground; running as a plain job", it) }
    }

    companion object {
        private const val CHANNEL = "picks"
        private const val NOTIFICATION_ID = 4101
        const val MODE = "mode"
        const val ERROR = "error"
        /** Refresh only when stale and there is new reading. */
        const val AUTO = "auto"
        /** The reader asked for a fresh set. */
        const val FORCE = "force"
        /** The next page of the current set. */
        const val MORE = "more"
        /** Suggestions about the subject given under the same key. */
        const val SUBJECT = "subject"
        private const val TAG = "Recommender"
    }
}

data class PicksJobState(val running: Boolean = false, val mode: String? = null, val error: String? = null)

/** Starts and watches the suggestion jobs. */
class PicksJobs(private val context: Context) {
    private val work get() = WorkManager.getInstance(context)
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /**
     * Runs one job, never two at once. An automatic check steps aside for a job already
     * there; something the reader asked for replaces whatever was running.
     */
    fun run(mode: String) {
        work.enqueueUniqueWork(
            NAME, if (mode == PicksWorker.AUTO) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<PicksWorker>()
                .setConstraints(online)
                .setInputData(workDataOf(PicksWorker.MODE to mode))
                .addTag(mode)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build(),
        )
    }

    /** Answers a subject request, replacing an earlier one still running. */
    fun runSubject(subject: String) {
        work.enqueueUniqueWork(
            SUBJECT_NAME, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<PicksWorker>()
                .setConstraints(online)
                .setInputData(workDataOf(PicksWorker.MODE to PicksWorker.SUBJECT, PicksWorker.SUBJECT to subject))
                .addTag(PicksWorker.SUBJECT)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build(),
        )
    }

    /**
     * Removes the twice-daily background run an earlier build scheduled. It cannot work
     * on this phone (the freezer stops it mid-call) and every cut call is paid for.
     */
    fun cancelBackgroundSchedule() {
        work.cancelUniqueWork(DAILY)
    }

    val state: Flow<PicksJobState> = stateOf(NAME)
    val subjectState: Flow<PicksJobState> = stateOf(SUBJECT_NAME)

    private fun stateOf(name: String) = work.getWorkInfosForUniqueWorkFlow(name).map { infos ->
        val info = infos.lastOrNull() ?: return@map PicksJobState()
        val mode = listOf(PicksWorker.MORE, PicksWorker.FORCE, PicksWorker.AUTO).firstOrNull { it in info.tags }
        PicksJobState(
            running = info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.RUNNING,
            mode = mode,
            error = if (info.state == WorkInfo.State.FAILED) info.outputData.getString(PicksWorker.ERROR) ?: "Couldn't get suggestions." else null,
        )
    }

    private companion object {
        const val NAME = "picks"
        const val SUBJECT_NAME = "picks-subject"
        const val DAILY = "picks-daily"
    }
}
