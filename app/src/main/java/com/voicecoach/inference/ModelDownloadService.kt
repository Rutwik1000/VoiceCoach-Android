package com.voicecoach.inference

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.voicecoach.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ModelDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var active = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification("Preparing model download", 0, indeterminate = true))
        if (!active) {
            active = true
            scope.launch { runDownload() }
        } else {
            broadcast(snapshot(downloadInProgress = true, showSetup = true))
        }
        return START_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runDownload() {
        acquireWakeLock()
        setInProgress(true)
        try {
            var status = snapshot(downloadInProgress = true, showSetup = true)
            broadcast(status)

            if (!status.gemmaReady) {
                broadcast(status.copy(event = EVENT_STARTED, model = MODEL_GEMMA, label = LABEL_GEMMA, percent = 0))
                val result = ModelManager.download(this) { downloadedMb, totalMb, percent ->
                    val update = snapshot(
                        downloadInProgress = true,
                        showSetup = true,
                        event = EVENT_PROGRESS,
                        model = MODEL_GEMMA,
                        label = LABEL_GEMMA,
                        downloadedMb = downloadedMb,
                        totalMb = totalMb,
                        percent = percent,
                    )
                    broadcast(update)
                    updateNotification(update)
                }
                if (result.isFailure) throw modelError(LABEL_GEMMA, result.exceptionOrNull())
                status = snapshot(downloadInProgress = true, showSetup = true)
                broadcast(status)
            }

            status = snapshot(downloadInProgress = true, showSetup = true)
            if (!status.asrReady) {
                broadcast(status.copy(event = EVENT_STARTED, model = MODEL_PARAKEET, label = LABEL_PARAKEET, percent = 0))
                val result = AsrModelManager.download(this) { downloadedMb, totalMb, percent ->
                    val update = snapshot(
                        downloadInProgress = true,
                        showSetup = true,
                        event = EVENT_PROGRESS,
                        model = MODEL_PARAKEET,
                        label = LABEL_PARAKEET,
                        downloadedMb = downloadedMb,
                        totalMb = totalMb,
                        percent = percent,
                    )
                    broadcast(update)
                    updateNotification(update)
                }
                if (result.isFailure) throw modelError(LABEL_PARAKEET, result.exceptionOrNull())
                status = snapshot(downloadInProgress = true, showSetup = true)
                broadcast(status)
            }

            val complete = snapshot(downloadInProgress = false, showSetup = true, event = EVENT_COMPLETE)
            setInProgress(false)
            broadcast(complete)
            updateNotification(complete)
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        } catch (e: Exception) {
            val failed = snapshot(
                downloadInProgress = false,
                showSetup = true,
                event = EVENT_ERROR,
                message = e.message ?: "Model download failed. Check the network and try again.",
            )
            setInProgress(false)
            broadcast(failed)
            updateNotification(failed)
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        } finally {
            active = false
            releaseWakeLock()
        }
    }

    private fun snapshot(
        downloadInProgress: Boolean,
        showSetup: Boolean,
        event: String = EVENT_STATUS,
        model: String = "",
        label: String = "",
        downloadedMb: Float = 0f,
        totalMb: Float = 0f,
        percent: Int = 0,
        message: String = "",
    ): ModelDownloadStatus {
        val gemmaReady = ModelManager.isModelReady(this)
        val asrReady = AsrModelManager.isReady(this)
        return ModelDownloadStatus(
            gemmaReady = gemmaReady,
            asrReady = asrReady,
            allReady = gemmaReady && asrReady,
            showSetup = showSetup,
            downloadInProgress = downloadInProgress,
            event = event,
            model = model,
            label = label,
            downloadedMb = downloadedMb,
            totalMb = totalMb,
            percent = percent.coerceIn(0, 100),
            message = message,
        )
    }

    private fun broadcast(status: ModelDownloadStatus) {
        persist(status)
        sendBroadcast(status.toIntent().setPackage(packageName))
    }

    private fun persist(status: ModelDownloadStatus) {
        prefs(this).edit()
            .putBoolean(KEY_IN_PROGRESS, status.downloadInProgress)
            .putString(KEY_EVENT, status.event)
            .putString(KEY_MODEL, status.model)
            .putString(KEY_LABEL, status.label)
            .putFloat(KEY_DOWNLOADED_MB, status.downloadedMb)
            .putFloat(KEY_TOTAL_MB, status.totalMb)
            .putInt(KEY_PERCENT, status.percent)
            .putString(KEY_MESSAGE, status.message)
            .apply()
    }

    private fun setInProgress(value: Boolean) {
        prefs(this).edit().putBoolean(KEY_IN_PROGRESS, value).apply()
    }

    private fun updateNotification(status: ModelDownloadStatus) {
        val title = when {
            status.event == EVENT_ERROR -> "Model download failed"
            status.allReady && status.event == EVENT_COMPLETE -> "VoiceCoach models ready"
            status.label.isNotBlank() -> "Downloading ${status.label}"
            else -> "Downloading VoiceCoach models"
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(
            NOTIFICATION_ID,
            notification(title, status.percent, indeterminate = status.percent <= 0 && status.event != EVENT_COMPLETE),
        )
    }

    private fun notification(title: String, percent: Int, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText("Keep the app installed while local models download.")
            .setOngoing(indeterminate || percent in 1..99)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .build()

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Model downloads",
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VoiceCoach:ModelDownload").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun modelError(label: String, cause: Throwable?): IllegalStateException {
        val message = cause?.message ?: "unknown error"
        return IllegalStateException("$label model download failed: $message", cause)
    }

    companion object {
        const val ACTION_STATUS = "com.voicecoach.MODEL_DOWNLOAD_STATUS"
        const val EVENT_STATUS = "status"
        const val EVENT_STARTED = "started"
        const val EVENT_PROGRESS = "progress"
        const val EVENT_COMPLETE = "complete"
        const val EVENT_ERROR = "error"
        const val MODEL_GEMMA = "gemma"
        const val MODEL_PARAKEET = "parakeet"
        const val LABEL_GEMMA = "Gemma 4"
        const val LABEL_PARAKEET = "Parakeet ASR"

        private const val CHANNEL_ID = "model_downloads"
        private const val NOTIFICATION_ID = 2104
        private const val PREFS = "model_download_status"
        private const val WAKE_LOCK_TIMEOUT_MS = 6L * 60L * 60L * 1000L

        private const val KEY_IN_PROGRESS = "in_progress"
        private const val KEY_EVENT = "event"
        private const val KEY_MODEL = "model"
        private const val KEY_LABEL = "label"
        private const val KEY_DOWNLOADED_MB = "downloaded_mb"
        private const val KEY_TOTAL_MB = "total_mb"
        private const val KEY_PERCENT = "percent"
        private const val KEY_MESSAGE = "message"

        fun start(context: Context) {
            val intent = Intent(context, ModelDownloadService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun currentStatus(context: Context): ModelDownloadStatus {
            val p = prefs(context)
            val gemmaReady = ModelManager.isModelReady(context)
            val asrReady = AsrModelManager.isReady(context)
            return ModelDownloadStatus(
                gemmaReady = gemmaReady,
                asrReady = asrReady,
                allReady = gemmaReady && asrReady,
                showSetup = false,
                downloadInProgress = p.getBoolean(KEY_IN_PROGRESS, false),
                event = p.getString(KEY_EVENT, EVENT_STATUS) ?: EVENT_STATUS,
                model = p.getString(KEY_MODEL, "") ?: "",
                label = p.getString(KEY_LABEL, "") ?: "",
                downloadedMb = p.getFloat(KEY_DOWNLOADED_MB, 0f),
                totalMb = p.getFloat(KEY_TOTAL_MB, 0f),
                percent = p.getInt(KEY_PERCENT, 0),
                message = p.getString(KEY_MESSAGE, "") ?: "",
            )
        }

        fun fromIntent(intent: Intent): ModelDownloadStatus =
            ModelDownloadStatus(
                gemmaReady = intent.getBooleanExtra("gemmaReady", false),
                asrReady = intent.getBooleanExtra("asrReady", false),
                allReady = intent.getBooleanExtra("allReady", false),
                showSetup = intent.getBooleanExtra("showSetup", false),
                downloadInProgress = intent.getBooleanExtra("downloadInProgress", false),
                event = intent.getStringExtra("event") ?: EVENT_STATUS,
                model = intent.getStringExtra("model") ?: "",
                label = intent.getStringExtra("label") ?: "",
                downloadedMb = intent.getFloatExtra("downloadedMb", 0f),
                totalMb = intent.getFloatExtra("totalMb", 0f),
                percent = intent.getIntExtra("percent", 0),
                message = intent.getStringExtra("message") ?: "",
            )

        private fun prefs(context: Context) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
}

data class ModelDownloadStatus(
    val gemmaReady: Boolean,
    val asrReady: Boolean,
    val allReady: Boolean,
    val showSetup: Boolean,
    val downloadInProgress: Boolean,
    val event: String,
    val model: String,
    val label: String,
    val downloadedMb: Float,
    val totalMb: Float,
    val percent: Int,
    val message: String,
) {
    fun toIntent(): Intent =
        Intent(ModelDownloadService.ACTION_STATUS)
            .putExtra("gemmaReady", gemmaReady)
            .putExtra("asrReady", asrReady)
            .putExtra("allReady", allReady)
            .putExtra("showSetup", showSetup)
            .putExtra("downloadInProgress", downloadInProgress)
            .putExtra("event", event)
            .putExtra("model", model)
            .putExtra("label", label)
            .putExtra("downloadedMb", downloadedMb)
            .putExtra("totalMb", totalMb)
            .putExtra("percent", percent)
            .putExtra("message", message)
}
