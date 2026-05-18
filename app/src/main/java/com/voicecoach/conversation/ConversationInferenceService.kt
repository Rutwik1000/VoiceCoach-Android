package com.voicecoach.conversation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.voicecoach.R
import com.voicecoach.data.db.AppDatabase
import com.voicecoach.pipeline.VoiceAnalyzer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Started + bound foreground service that owns the warm Gemma engine + the inference queue
 * for one conversation. Mirrors [com.voicecoach.inference.ModelDownloadService]'s structure.
 *
 * Lifetime: bound by [com.voicecoach.ui.CoachActivity] at conversation start; self-stops on
 * [stopConversation] after the queue drains and the session manager reports a terminal phase.
 */
class ConversationInferenceService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var analyzer: VoiceAnalyzer? = null
    private var queue: SerializedInferenceQueue? = null
    private var manager: ConversationSessionManager? = null

    /** Completed with `true` on success or `false` on failure once the Gemma warm-load finishes. */
    private val warmLoadResult = CompletableDeferred<Boolean>()

    inner class LocalBinder : Binder() {
        internal val sessionManager: ConversationSessionManager?
            get() = manager
        internal suspend fun awaitWarmLoad(): Boolean = warmLoadResult.await()
    }

    private val binder = LocalBinder()

    override fun onBind(intent: Intent?): IBinder {
        ensureInitialized()
        return binder
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification("VoiceCoach session ready", indeterminate = false))
        ensureInitialized()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try {
            queue?.close()
        } catch (t: Throwable) {
            Log.w(TAG, "queue.close threw", t)
        }
        try {
            analyzer?.closeGemma()
        } catch (t: Throwable) {
            Log.w(TAG, "analyzer.closeGemma threw", t)
        }
        manager?.cancelAll()
        scope.cancel()
        super.onDestroy()
    }

    /** Called by legacy code paths. Routes through [warmLoadResult] to avoid a second loadGemma call. */
    fun warmUpAsync(onReady: (Boolean) -> Unit) {
        ensureInitialized()
        scope.launch { onReady(warmLoadResult.await()) }
    }

    fun stopConversation() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    suspend fun awaitWarmLoad(): Boolean = warmLoadResult.await()

    private fun ensureInitialized() {
        if (manager != null) return
        val a = VoiceAnalyzer(applicationContext)
        val handler = ConversationJobHandler(a)
        val q = SerializedInferenceQueue(handler)
        val db = AppDatabase.getInstance(applicationContext)
        val sm = ConversationSessionManager(
            queue = q,
            conversationDao = db.conversationDao(),
            turnDao = db.conversationTurnDao(),
            reportDao = db.speechReportDao(),
        )
        analyzer = a
        queue = q
        manager = sm
        // Kick off the warm load so the first inference call doesn't pay cold-start latency.
        // warmLoadResult gates all inference: the activity awaits it before calling sm.start().
        scope.launch {
            val result = a.loadGemma()
            val success = result.isSuccess
            if (result.isFailure) Log.e(TAG, "Failed to load Gemma at service start", result.exceptionOrNull())
            Log.i(TAG, "Gemma warm-load done: success=$success")
            warmLoadResult.complete(success)
        }
    }

    private fun notification(text: String, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("VoiceCoach is finishing your reports")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .apply { if (indeterminate) setProgress(0, 0, true) }
            .build()

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Conversation inference",
            NotificationManager.IMPORTANCE_MIN,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "ConvInferenceSvc"
        private const val CHANNEL_ID = "conv_inference_silent"
        private const val NOTIFICATION_ID = 2105

        fun start(context: Context) {
            val intent = Intent(context, ConversationInferenceService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
