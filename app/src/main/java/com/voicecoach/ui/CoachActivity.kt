package com.voicecoach.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import com.voicecoach.R
import com.voicecoach.conversation.ConversationInferenceService
import com.voicecoach.conversation.ConversationQuestionBank
import com.voicecoach.conversation.ConversationSessionManager
import com.voicecoach.conversation.ConversationUiState
import com.voicecoach.conversation.Phase
import com.voicecoach.data.db.AppDatabase
import com.voicecoach.data.db.entity.Conversation
import com.voicecoach.data.db.entity.ConversationTurn
import com.voicecoach.data.db.entity.SpeechReport
import com.voicecoach.data.preferences.PreferencesRepository
import com.voicecoach.inference.ModelDownloadService
import com.voicecoach.inference.ModelDownloadStatus
import com.voicecoach.pipeline.CapturedAudio
import com.voicecoach.pipeline.CoachingReport
import com.voicecoach.pipeline.SentenceResult
import com.voicecoach.pipeline.VoiceAnalyzer
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException

class CoachActivity : AppCompatActivity() {

    private val TAG = "CoachActivity"
    private val sessionPrefsName = "voicecoach_session"
    private val lastReportJsonKey = "last_report_json"
    private val uiRouteKey = "ui_route"
    private val uiRouteHistoryIdKey = "ui_route_history_id"
    private val uiRouteConversationIdKey = "ui_route_conversation_id"
    private val uiRouteTurnKey = "ui_route_turn"
    private val activeConversationIdKey = "active_conversation_id"
    private val pendingInterruptedNoticeKey = "pending_interrupted_notice"

    private lateinit var webView: WebView
    private lateinit var analyzer: VoiceAnalyzer
    private lateinit var preferencesRepository: PreferencesRepository
    @Volatile private var sessionRunning = false
    @Volatile private var analysisCancelled = false
    @Volatile private var downloadInProgress = false
    @Volatile private var recordingStopMode = RecordingStopMode.NONE
    @Volatile private var recordingElapsedSeconds = 0
    private var modelReceiverRegistered = false
    private var pendingModelDownloadAfterNotificationPermission = false

    private var hapticsEnabled = true

    // --- Conversation mode (queued 3-turn loop) ---
    @Volatile private var conversationActive = false
    @Volatile private var conversationRecording = false
    @Volatile private var conversationDiscardCurrent = false
    private var sessionManager: ConversationSessionManager? = null
    private var conversationBinder: ConversationInferenceService.LocalBinder? = null
    private var conversationStateJob: Job? = null
    private val conversationConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            val binder = service as ConversationInferenceService.LocalBinder
            conversationBinder = binder
            sessionManager = binder.sessionManager
            observeConversationState()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            conversationBinder = null
            sessionManager = null
            conversationStateJob?.cancel()
            conversationStateJob = null
        }
    }
    private var conversationBound = false

    private val modelDownloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handleModelDownloadStatus(ModelDownloadService.fromIntent(intent))
        }
    }

    private enum class RecordingStopMode {
        NONE,
        ANALYZE_PARTIAL,
        DISCARD,
    }

    private val pickAudio = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { startFileSession(it) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_coach)

        applySystemBarInsets()

        webView = findViewById(R.id.coachWebView)
        analyzer = VoiceAnalyzer(this)
        preferencesRepository = PreferencesRepository(this)

        lifecycleScope.launch {
            preferencesRepository.getHapticsEnabled().collect { enabled ->
                hapticsEnabled = enabled
            }
        }

        // Crash recovery sweep: runs once per process. On lock-induced Activity recreation the
        // process stays alive, so sweepDone stays true and the live in_progress row is left alone.
        if (sweepDone.compareAndSet(false, true)) {
            lifecycleScope.launch {
                try {
                    val db = AppDatabase.getInstance(applicationContext)
                    val now = System.currentTimeMillis()
                    val recovered = db.conversationDao().promoteFinishedInProgress()
                    val abandoned = db.conversationDao().abandonInProgress(now)
                    if (recovered > 0 || abandoned > 0) {
                        Log.i(TAG, "Crash sweep recovered $recovered completed conversation(s), abandoned $abandoned in-progress conversation(s)")
                    }
                    // If we just abandoned the session the user was last in, surface a one-time notice.
                    if (abandoned > 0) {
                        val prefs = getSharedPreferences(sessionPrefsName, Context.MODE_PRIVATE)
                        val activeConvId = prefs.getString(activeConversationIdKey, null)
                        if (!activeConvId.isNullOrEmpty()) {
                            prefs.edit()
                                .putBoolean(pendingInterruptedNoticeKey, true)
                                .remove(activeConversationIdKey)
                                .apply()
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Crash recovery sweep failed", t)
                }
            }
        }

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.settings.allowUniversalAccessFromFileURLs = false
        webView.settings.allowFileAccessFromFileURLs = false
        webView.webViewClient = AssetWebViewClient()
        webView.webChromeClient = WebChromeClient()
        webView.addJavascriptInterface(VoiceCoachBridge(), "VoiceCoachAndroid")
        webView.loadUrl("https://$ASSET_HOST/voicecoach-native/index.html")

        // Re-attach ONLY when the SharedPreferences sentinel says a real session was active when
        // the process / Activity was last torn down. bindService(..., flag=0) returns true even for
        // a service component that isn't running, so we must not infer "active" from its return
        // value — conversationActive is promoted inside observeConversationState() once the first
        // live non-terminal state is emitted.
        if (!conversationBound) {
            val prefs = getSharedPreferences(sessionPrefsName, Context.MODE_PRIVATE)
            val activeConvId = prefs.getString(activeConversationIdKey, null)
            if (!activeConvId.isNullOrEmpty()) {
                val rebindIntent = Intent(this, ConversationInferenceService::class.java)
                val rebound = try {
                    bindService(rebindIntent, conversationConnection, 0)
                } catch (t: Throwable) {
                    Log.w(TAG, "Rebind attempt threw", t)
                    false
                }
                if (rebound) {
                    conversationBound = true
                    Log.i(TAG, "Rebind attempted to existing ConversationInferenceService (sentinel=$activeConvId)")
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (sessionRunning) return
                webView.evaluateJavascript(
                    "window.VoiceCoachApp && typeof window.VoiceCoachApp.onAndroidBack === 'function'" +
                    " ? window.VoiceCoachApp.onAndroidBack() : false"
                ) { result ->
                    if (result == "false" || result == "null") {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }

    }

    override fun onStart() {
        super.onStart()
        if (!modelReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                modelDownloadReceiver,
                IntentFilter(ModelDownloadService.ACTION_STATUS),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            modelReceiverRegistered = true
        }
        refreshModelStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshModelStatus()
    }

    override fun onStop() {
        if (modelReceiverRegistered) {
            unregisterReceiver(modelDownloadReceiver)
            modelReceiverRegistered = false
        }
        super.onStop()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startRecordSession()
            } else {
                sendError("Microphone permission is required to record.")
            }
        } else if (requestCode == REQUEST_POST_NOTIFICATIONS) {
            if (pendingModelDownloadAfterNotificationPermission) {
                pendingModelDownloadAfterNotificationPermission = false
                startModelDownloadAfterNotificationPrompt()
            }
        }
    }

    private fun applySystemBarInsets() {
        val darkCanvas = 0xFF08090B.toInt()
        window.statusBarColor = darkCanvas
        window.navigationBarColor = darkCanvas
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val root = findViewById<View>(R.id.coachRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private inner class VoiceCoachBridge {
        @JavascriptInterface
        fun ready() {
            Log.d(TAG, "VoiceCoach UI bridge ready")
            runOnUiThread {
                restoreUiRoute()
                refreshModelStatus()
                restoreLastReport()
                sessionManager?.state?.value?.let { sendConversationState(it) }
                checkAndSendInterruptedNotice()
            }
        }

        @JavascriptInterface
        fun rememberUiRoute(route: String, selectedHistoryId: String, conversationId: String, selectedTurn: Int) {
            val normalizedHistoryId = selectedHistoryId
                .takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            val normalizedConversationId = conversationId
                .takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            getSharedPreferences(sessionPrefsName, Context.MODE_PRIVATE)
                .edit()
                .putString(uiRouteKey, route)
                .putString(uiRouteHistoryIdKey, normalizedHistoryId)
                .putString(uiRouteConversationIdKey, normalizedConversationId)
                .putInt(uiRouteTurnKey, selectedTurn.coerceAtLeast(0))
                .apply()
        }

        @JavascriptInterface
        fun record() {
            runOnUiThread { startRecordSession() }
        }

        @JavascriptInterface
        fun pickFile() {
            runOnUiThread {
                if (sessionRunning) return@runOnUiThread
                if (!ensureModelsReadyForSession()) return@runOnUiThread
                pickAudio.launch("audio/*")
            }
        }

        @JavascriptInterface
        fun downloadModels() {
            runOnUiThread { startModelDownload() }
        }

        @JavascriptInterface
        fun stopAndAnalyze() {
            runOnUiThread {
                if (!sessionRunning || recordingStopMode != RecordingStopMode.NONE) return@runOnUiThread
                if (recordingElapsedSeconds < MIN_PARTIAL_RECORDING_SECONDS) {
                    Toast.makeText(
                        this@CoachActivity,
                        "Record at least ${MIN_PARTIAL_RECORDING_SECONDS} seconds before analysis.",
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@runOnUiThread
                }
                recordingStopMode = RecordingStopMode.ANALYZE_PARTIAL
                sendProgress("Preparing partial analysis…", 10)
            }
        }

        @JavascriptInterface
        fun cancelAnalysis() {
            analysisCancelled = true
        }

        @JavascriptInterface
        fun share(text: String) {
            runOnUiThread {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                startActivity(Intent.createChooser(intent, "Share coaching report"))
            }
        }

        @JavascriptInterface
        fun getConversationHistory() {
            lifecycleScope.launch {
                try {
                    sendConversationHistory(buildConversationHistoryJson())
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to load conversation history", t)
                    sendConversationHistoryError("Could not load session history.")
                }
            }
        }

        @JavascriptInterface
        fun getConversationDetail(conversationId: String) {
            lifecycleScope.launch {
                try {
                    val id = conversationId.toLongOrNull()
                    val detail = if (id == null) null else buildConversationDetailJson(id)
                    if (detail == null) {
                        sendConversationDetailError("That session could not be found.")
                    } else {
                        sendConversationDetail(detail)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to load conversation detail", t)
                    sendConversationDetailError("Could not load that session.")
                }
            }
        }

        @JavascriptInterface
        fun deleteConversation(conversationId: String) {
            lifecycleScope.launch {
                val id = conversationId.toLongOrNull()
                if (id == null) {
                    sendConversationHistoryError("That session could not be deleted.")
                    return@launch
                }
                try {
                    withContext(Dispatchers.IO) {
                        AppDatabase.getInstance(applicationContext).conversationDao().deleteById(id)
                    }
                    sendConversationHistory(buildConversationHistoryJson())
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to delete conversation $conversationId", t)
                    sendConversationHistoryError("Could not delete that session.")
                }
            }
        }

        @JavascriptInterface
        fun deleteAllHistory() {
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        AppDatabase.getInstance(applicationContext).conversationDao().deleteAllCompleted()
                    }
                    sendConversationHistory(buildConversationHistoryJson())
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to delete conversation history", t)
                    sendConversationHistoryError("Could not delete session history.")
                }
            }
        }

        @JavascriptInterface
        fun getSettings() {
            lifecycleScope.launch {
                try {
                    sendSettings(buildSettingsJson())
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to load settings", t)
                    sendSettingsError("Could not load settings.")
                }
            }
        }

        @JavascriptInterface
        fun setSetting(key: String, value: Boolean) {
            lifecycleScope.launch {
                try {
                    when (key) {
                        "showScoreReasons" -> preferencesRepository.setShowScoreReasons(value)
                        "hapticsEnabled" -> preferencesRepository.setHapticsEnabled(value)
                        else -> {
                            sendSettingsError("Unknown setting: $key")
                            return@launch
                        }
                    }
                    sendSettings(buildSettingsJson())
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to update setting $key", t)
                    sendSettingsError("Could not update setting.")
                }
            }
        }

        @JavascriptInterface
        fun discardRecording() {
            runOnUiThread {
                if (!sessionRunning || recordingStopMode != RecordingStopMode.NONE) return@runOnUiThread
                recordingStopMode = RecordingStopMode.DISCARD
                sendProgress("Discarding recording…", 0)
            }
        }

        // --- Conversation bridge ---

        @JavascriptInterface
        fun startConversation() {
            runOnUiThread { startConversationFlow(null) }
        }

        @JavascriptInterface
        fun startConversationWithStarter(starter: String) {
            runOnUiThread { startConversationFlow(starter) }
        }

        @JavascriptInterface
        fun startConversationWithCustomTopic(topic: String) {
            runOnUiThread { startConversationFlow(topic, isCustomTopic = true) }
        }

        /** Start microphone capture for the current turn. Call after the user taps "Record". */
        @JavascriptInterface
        fun recordCurrentTurn() {
            runOnUiThread { recordCurrentConversationTurn() }
        }

        @JavascriptInterface
        fun submitTurn() {
            runOnUiThread {
                if (!conversationRecording || conversationDiscardCurrent) return@runOnUiThread
                if (recordingElapsedSeconds < CONVERSATION_MIN_RECORDING_SECONDS) {
                    Toast.makeText(
                        this@CoachActivity,
                        "Record at least ${CONVERSATION_MIN_RECORDING_SECONDS} seconds before submitting.",
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@runOnUiThread
                }
                recordingStopMode = RecordingStopMode.ANALYZE_PARTIAL
            }
        }

        @JavascriptInterface
        fun discardCurrentTurn() {
            runOnUiThread {
                if (!conversationActive) return@runOnUiThread
                conversationDiscardCurrent = true
                if (conversationRecording) recordingStopMode = RecordingStopMode.DISCARD
            }
        }

        @JavascriptInterface
        fun endConversation() {
            runOnUiThread { endConversationFlow() }
        }

        @JavascriptInterface
        fun haptic(type: String) {
            if (!hapticsEnabled) return
            val effect = when (type) {
                "light"   -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                "heavy"   -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                "success" -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
                else      -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            }
            getSystemService(Vibrator::class.java)?.vibrate(effect)
        }
    }

    // --- Conversation flow helpers ---

    private fun startConversationFlow(customStarter: String?, isCustomTopic: Boolean = false) {
        if (conversationActive) return
        if (sessionRunning) return
        if (!ensureModelsReadyForSession()) return
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }

        conversationActive = true
        val starter = try {
            normalizeConversationStarter(customStarter)
                ?: if (isCustomTopic) "" else ConversationQuestionBank.random(this)
        } catch (t: Throwable) {
            Log.e(TAG, "Question bank load failed", t)
            conversationActive = false
            sendError("Failed to load conversation prompts: ${t.message}")
            return
        }

        val intent = Intent(this, ConversationInferenceService::class.java)
        ContextCompat.startForegroundService(this, intent)
        // If a rebind from onCreate left us half-bound (bindService returned true but the service
        // was not running, so onServiceConnected never fired), clean it up before the AUTO_CREATE bind.
        if (conversationBound && conversationBinder == null) {
            try { unbindService(conversationConnection) } catch (_: Throwable) {}
            conversationBound = false
        }
        if (!conversationBound) {
            conversationBound = bindService(intent, conversationConnection, Context.BIND_AUTO_CREATE)
            if (!conversationBound) {
                conversationActive = false
                sendError("Failed to bind coaching service")
                return
            }
        }

        lifecycleScope.launch {
            // Wait for the binder to install the session manager (≤5s).
            var binder = conversationBinder
            for (i in 0 until 50) {
                if (binder != null) break
                kotlinx.coroutines.delay(100)
                binder = conversationBinder
            }
            val b = binder
            val sm = b?.sessionManager
            if (b == null || sm == null) {
                runOnUiThread {
                    conversationActive = false
                    sendError("Coaching service did not start in time")
                }
                return@launch
            }

            // Signal the UI that models are warming up.
            sendConversationState(ConversationUiState.idle().copy(phase = Phase.WARMING_UP))

            val loaded = try {
                kotlinx.coroutines.withTimeout(WARM_LOAD_TIMEOUT_MS) { b.awaitWarmLoad() }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                runOnUiThread {
                    conversationActive = false
                    sendError("Models failed to load in time. Please restart.")
                }
                return@launch
            }
            if (!loaded) {
                runOnUiThread {
                    conversationActive = false
                    sendError("Models failed to load. Please try again.")
                }
                return@launch
            }

            sm.start(starter)
        }
    }

    private fun normalizeConversationStarter(starter: String?): String? {
        return starter
            ?.trim()
            ?.replace(Regex("\\s+"), " ")
            ?.take(MAX_CONVERSATION_STARTER_CHARS)
            ?.ifBlank { null }
    }

    private fun recordCurrentConversationTurn() {
        val manager = sessionManager
        if (!conversationActive || manager == null) return
        if (conversationRecording) return

        conversationRecording = true
        conversationDiscardCurrent = false
        recordingStopMode = RecordingStopMode.NONE
        recordingElapsedSeconds = 0

        lifecycleScope.launch {
            var recordingPhaseStarted = false
            try {
                manager.beginRecording()
                recordingPhaseStarted = true
                val onProgress: suspend (String, Int) -> Unit = { msg, _ ->
                    if (msg.startsWith("Recording")) {
                        recordingElapsedSeconds = parseRecordingElapsedSeconds(msg)
                    }
                }
                val audio = analyzer.record(
                    onProgress = onProgress,
                    shouldStop = { recordingStopMode != RecordingStopMode.NONE },
                    maxSeconds = CONVERSATION_TURN_SECONDS,
                )
                conversationRecording = false
                if (conversationDiscardCurrent || recordingStopMode == RecordingStopMode.DISCARD) {
                    conversationDiscardCurrent = false
                    recordingStopMode = RecordingStopMode.NONE
                    manager.discardCurrentTurn()
                    return@launch
                }
                recordingStopMode = RecordingStopMode.NONE
                manager.submitTurn(audio)
            } catch (e: Exception) {
                conversationRecording = false
                if (e !is kotlinx.coroutines.CancellationException) {
                    Log.e(TAG, "Conversation turn recording failed", e)
                    runOnUiThread { sendError(e.userMessage()) }
                } else {
                    throw e
                }
            } finally {
                // If the phase is still RECORDING (e.g. coroutine cancelled by Activity destroy,
                // or an unexpected exception), revert it so the JS bridge is not stuck on recording screen.
                if (recordingPhaseStarted) {
                    withContext(NonCancellable) {
                        try { manager.cancelRecording() } catch (_: Exception) {}
                    }
                }
            }
        }
    }

    private fun Phase.isTerminal(): Boolean = when (this) {
        Phase.IDLE, Phase.COMPLETED, Phase.CANCELLED, Phase.ERROR -> true
        else -> false
    }

    private fun observeConversationState() {
        val manager = sessionManager ?: return
        conversationStateJob?.cancel()
        conversationStateJob = lifecycleScope.launch {
            manager.state.collectLatest { state ->
                // Promote conversationActive on the first non-terminal state emitted by a rebind.
                // We cannot trust bindService's return value for this (flag=0 quirk), so we wait
                // for the binder to deliver real state.
                if (!conversationActive && state.conversationId != null && !state.phase.isTerminal()) {
                    conversationActive = true
                    Log.i(TAG, "Promoted conversationActive=true from live state phase=${state.phase}")
                }
                runOnUiThread { sendConversationState(state) }
            }
        }
    }

    private fun endConversationFlow() {
        if (!conversationActive) return
        lifecycleScope.launch {
            sessionManager?.end()
            runOnUiThread { teardownConversationService() }
        }
    }

    private fun teardownConversationService() {
        conversationActive = false
        conversationRecording = false
        conversationDiscardCurrent = false
        conversationBinder = null
        conversationStateJob?.cancel()
        conversationStateJob = null
        if (conversationBound) {
            try {
                unbindService(conversationConnection)
            } catch (t: Throwable) {
                Log.w(TAG, "unbindService threw", t)
            }
            conversationBound = false
        }
        // Stop the service. It self-cleans up on onDestroy.
        try {
            stopService(Intent(this, ConversationInferenceService::class.java))
        } catch (t: Throwable) {
            Log.w(TAG, "stopService threw", t)
        }
        sessionManager = null
        // Clear the active-session sentinel so a subsequent cold start does not show the
        // interrupted-notice banner for a session that was properly ended.
        getSharedPreferences(sessionPrefsName, Context.MODE_PRIVATE)
            .edit().remove(activeConversationIdKey).apply()
    }

    private fun sendConversationState(state: ConversationUiState) {
        val prefs = getSharedPreferences(sessionPrefsName, Context.MODE_PRIVATE)
        if (state.conversationId == null) {
            // Covers IDLE, WARMING_UP (pre-conversation), and any unexpected null-id state.
            prefs.edit().remove(activeConversationIdKey).apply()
        } else when (state.phase) {
            Phase.COMPLETED, Phase.CANCELLED, Phase.ERROR -> prefs.edit().remove(activeConversationIdKey).apply()
            else -> prefs.edit().putString(activeConversationIdKey, state.conversationId.toString()).apply()
        }
        val payload = JSONObject().apply {
            put("phase", state.phase.name)
            put("conversationId", state.conversationId ?: JSONObject.NULL)
            put("starterPrompt", state.starterPrompt ?: JSONObject.NULL)
            put("currentTurnIndex", state.currentTurnIndex)
            put("totalTurns", state.totalTurns)
            put("activeQuestion", state.activeQuestion ?: JSONObject.NULL)
            put("pendingReports", state.pendingReports)
            put("emissionSeq", state.emissionSeq)
            put("errorMessage", state.errorMessage ?: JSONObject.NULL)
            val turnsArr = JSONArray()
            for (turn in state.turns) {
                val obj = JSONObject().apply {
                    put("index", turn.index)
                    put("question", turn.question)
                    put("transcript", turn.transcript)
                    put("createdAt", turn.createdAt)
                    put("hasReport", turn.hasReport)
                    val scoresObj = JSONObject()
                    for ((k, v) in turn.scores) scoresObj.put(k, v)
                    put("scores", scoresObj)
                }
                turnsArr.put(obj)
            }
            put("turns", turnsArr)
            state.overviewNarrative?.let { ov ->
                put("overviewNarrative", JSONObject().apply {
                    put("overall_takeaway", ov.overallTakeaway)
                    put("priority_focus", ov.priorityFocus)
                    put("trend_note", ov.trendNote)
                    put("next_step", ov.nextStep)
                })
            }
            if (state.turnReports.isNotEmpty()) {
                val reportsArr = JSONArray()
                for (r in state.turnReports) {
                    reportsArr.put(JSONObject().apply {
                        put("index", r.index)
                        put("createdAt", r.createdAt)
                        put("processingMs", r.processingMs)
                        put("transcript", r.transcript)
                        put("sentences", JSONArray().apply {
                            r.sentences.forEach { s ->
                                put(JSONObject().apply {
                                    put("index", s.index)
                                    put("text", s.text)
                                    put("startMs", s.startMs)
                                    put("endMs", s.endMs)
                                })
                            }
                        })
                        val scoresObj = JSONObject()
                        for ((k, v) in r.scores) scoresObj.put(k, v)
                        put("scores", scoresObj)
                        val reasonsObj = JSONObject()
                        for ((k, v) in r.scoreReasons) reasonsObj.put(k, v)
                        put("scoreReasons", reasonsObj)
                        val confidencesObj = JSONObject()
                        for ((k, v) in r.scoreConfidences) confidencesObj.put(k, v)
                        put("scoreConfidences", confidencesObj)
                        put("observations", r.observations)
                        put("recommendation", r.recommendation)
                        put("exercise", r.exercise)
                        put("priorityDimension", r.priorityDimension)
                    })
                }
                put("turnReports", reportsArr)
            }
        }
        val js = "window.VoiceCoachApp && window.VoiceCoachApp.onConversationState && " +
            "window.VoiceCoachApp.onConversationState(${payload})"
        webView.post { webView.evaluateJavascript(js, null) }
    }

    private suspend fun buildConversationHistoryJson(): JSONArray = withContext(Dispatchers.IO) {
        val db = AppDatabase.getInstance(applicationContext)
        val conversations = db.conversationDao().getCompleted()
        JSONArray().apply {
            conversations.forEachIndexed { index, conversation ->
                val turns = db.conversationTurnDao().getForConversation(conversation.id)
                val reports = reportsForTurns(db, turns)
                put(conversation.toHistoryJson(turns, reports, latest = index == 0))
            }
        }
    }

    private suspend fun buildConversationDetailJson(conversationId: Long): JSONObject? = withContext(Dispatchers.IO) {
        val db = AppDatabase.getInstance(applicationContext)
        val conversation = db.conversationDao().getById(conversationId) ?: return@withContext null
        val turns = db.conversationTurnDao().getForConversation(conversationId)
        val reports = reportsForTurns(db, turns)
        conversation.toDetailJson(turns, reports)
    }

    private suspend fun buildSettingsJson(): JSONObject {
        val status = ModelDownloadService.currentStatus(this)
        val versionName = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "1.0"
        return JSONObject().apply {
            put("showScoreReasons", preferencesRepository.getShowScoreReasons().first())
            put("hapticsEnabled", preferencesRepository.getHapticsEnabled().first())
            put("modelStatus", status.toJson())
            put("appVersion", versionName)
        }
    }

    private suspend fun reportsForTurns(
        db: AppDatabase,
        turns: List<ConversationTurn>,
    ): Map<Long, SpeechReport> {
        val turnIds = turns.map { it.id }.filter { it > 0 }
        if (turnIds.isEmpty()) return emptyMap()
        return db.speechReportDao().getForTurnIds(turnIds).associateBy { it.turnId }
    }

    private fun Conversation.toHistoryJson(
        turns: List<ConversationTurn>,
        reportsByTurnId: Map<Long, SpeechReport>,
        latest: Boolean,
    ): JSONObject {
        val reports = turns.mapNotNull { reportsByTurnId[it.id] }
        val averages = averageScores(reports)
        val avgScore = averages.values.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val strongest = averages.maxByOrNull { it.value }?.key ?: ""
        val weakest = averages.minByOrNull { it.value }?.key ?: ""
        return JSONObject().apply {
            put("id", id.toString())
            put("startedAt", startedAt)
            put("completedAt", completedAt ?: JSONObject.NULL)
            put("title", starterPrompt.trim().ifBlank { "CoachTalk session" })
            put("starterPrompt", starterPrompt)
            put("status", status)
            put("turnCount", turns.size)
            put("reportCount", reports.size)
            put("avgScore", avgScore)
            put("strongestDimension", strongest)
            put("weakestDimension", weakest)
            put("trend", scoreTrendForReports(turns, reportsByTurnId))
            put("latest", latest)
            put("overviewNarrative", overviewJsonOrFallback(overviewText, averages, turns.size))
        }
    }

    private fun Conversation.toDetailJson(
        turns: List<ConversationTurn>,
        reportsByTurnId: Map<Long, SpeechReport>,
    ): JSONObject {
        val reports = turns.mapNotNull { reportsByTurnId[it.id] }
        val averages = averageScores(reports)
        return JSONObject().apply {
            put("conversationId", id.toString())
            put("startedAt", startedAt)
            put("completedAt", completedAt ?: JSONObject.NULL)
            put("starterPrompt", starterPrompt)
            put("status", status)
            put("avgScore", averages.values.takeIf { it.isNotEmpty() }?.average() ?: 0.0)
            put("strongestDimension", averages.maxByOrNull { it.value }?.key ?: "")
            put("weakestDimension", averages.minByOrNull { it.value }?.key ?: "")
            put("trend", scoreTrendForReports(turns, reportsByTurnId))
            put("overviewNarrative", overviewJsonOrFallback(overviewText, averages, turns.size))
            put("turns", JSONArray().apply {
                turns.forEach { turn ->
                    val report = reportsByTurnId[turn.id]
                    put(JSONObject().apply {
                        put("index", turn.turnIndex)
                        put("question", turn.questionAsked)
                        put("transcript", report?.transcript ?: turn.transcript)
                        put("createdAt", turn.createdAt)
                        put("reportCreatedAt", report?.createdAt ?: JSONObject.NULL)
                        put("hasReport", report != null)
                        put("scores", scoresJsonObject(report))
                    })
                }
            })
            put("turnReports", JSONArray().apply {
                turns.forEach { turn ->
                    val report = reportsByTurnId[turn.id] ?: return@forEach
                    put(report.toTurnReportJson(turn.turnIndex))
                }
            })
        }
    }

    private fun SpeechReport.toTurnReportJson(turnIndex: Int): JSONObject = JSONObject().apply {
        put("index", turnIndex)
        put("transcript", transcript)
        put("scores", runCatching { JSONObject(scoresJson) }.getOrDefault(JSONObject()))
        put("scoreReasons", runCatching { JSONObject(scoreReasonsJson) }.getOrDefault(JSONObject()))
        put("scoreConfidences", runCatching { JSONObject(scoreConfidencesJson) }.getOrDefault(JSONObject()))
        put("observations", observations)
        put("recommendation", recommendation)
        put("exercise", exercise)
        put("priorityDimension", priorityDimension)
        put("processingMs", processingMs)
        put("createdAt", createdAt)
        put("sentences", runCatching {
            sentencesJson?.takeIf { it.isNotBlank() }?.let { JSONArray(it) } ?: JSONArray()
        }.getOrDefault(JSONArray()))
    }

    private fun averageScores(reports: List<SpeechReport>): Map<String, Double> {
        val sums = linkedMapOf<String, Pair<Int, Int>>()
        for (report in reports) {
            for ((dimension, score) in parseScoreMap(report.scoresJson)) {
                val (sum, count) = sums[dimension] ?: (0 to 0)
                sums[dimension] = (sum + score) to (count + 1)
            }
        }
        return sums.mapValues { (_, sumCount) ->
            sumCount.first.toDouble() / sumCount.second.coerceAtLeast(1)
        }
    }

    private fun scoreTrendForReports(
        turns: List<ConversationTurn>,
        reportsByTurnId: Map<Long, SpeechReport>,
    ): String {
        val turnAverages = turns.mapNotNull { turn ->
            val scores = parseScoreMap(reportsByTurnId[turn.id]?.scoresJson ?: return@mapNotNull null)
            scores.values.takeIf { it.isNotEmpty() }?.average()
        }
        if (turnAverages.size < 2) return "flat"
        val delta = turnAverages.last() - turnAverages.first()
        return when {
            delta > 0.4 -> "improving"
            delta < -0.4 -> "declining"
            else -> "flat"
        }
    }

    private fun overviewJsonOrFallback(
        overviewText: String?,
        averages: Map<String, Double>,
        turnCount: Int,
    ): JSONObject {
        val parsed = runCatching {
            overviewText?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
        }.getOrNull()
        if (parsed != null) return parsed

        val lowest = averages.minByOrNull { it.value }?.key ?: "fluency"
        return JSONObject().apply {
            put(
                "overall_takeaway",
                if (turnCount > 0) {
                    "Session complete. Review the turn reports for measured delivery feedback."
                } else {
                    "Session saved without completed turn reports."
                },
            )
            put("priority_focus", lowest)
            put("trend_note", "Trend is based only on saved measured scores.")
            put("next_step", "Open the lowest-scoring turn and repeat its drill once.")
        }
    }

    private fun scoresJsonObject(report: SpeechReport?): JSONObject =
        runCatching { if (report == null) JSONObject() else JSONObject(report.scoresJson) }.getOrDefault(JSONObject())

    private fun parseScoreMap(raw: String): Map<String, Int> {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val result = linkedMapOf<String, Int>()
        obj.keys().forEach { key ->
            val value = obj.optInt(key, Int.MIN_VALUE)
            if (value != Int.MIN_VALUE) result[key] = value
        }
        return result
    }

    private fun sendConversationHistory(history: JSONArray) {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onConversationHistory($history);")
    }

    private fun sendConversationDetail(detail: JSONObject) {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onConversationDetail($detail);")
    }

    private fun sendSettings(settings: JSONObject) {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onSettings($settings);")
    }

    private fun sendConversationHistoryError(message: String) {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onConversationHistoryError(${JSONObject.quote(message)});")
    }

    private fun sendConversationDetailError(message: String) {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onConversationDetailError(${JSONObject.quote(message)});")
    }

    private fun sendSettingsError(message: String) {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onSettingsError(${JSONObject.quote(message)});")
    }

    private fun startRecordSession() {
        if (sessionRunning) return
        if (!ensureModelsReadyForSession()) return
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }

        sessionRunning = true
        recordingStopMode = RecordingStopMode.NONE
        recordingElapsedSeconds = 0
        sendSessionStarted("recording")
        lifecycleScope.launch {
            try {
                val onProgress: suspend (String, Int) -> Unit = { msg, pct ->
                    if (msg.startsWith("Recording")) {
                        recordingElapsedSeconds = parseRecordingElapsedSeconds(msg)
                    }
                    runOnUiThread { sendProgress(msg, pct) }
                }
                val samples = analyzer.record(onProgress) {
                    recordingStopMode != RecordingStopMode.NONE
                }
                if (recordingStopMode == RecordingStopMode.DISCARD) {
                    runOnUiThread {
                        sessionRunning = false
                        recordingStopMode = RecordingStopMode.NONE
                        sendSessionCancelled()
                    }
                    return@launch
                }
                runAnalysis(samples, onProgress)
            } catch (e: Exception) {
                Log.e(TAG, "Record session failed", e)
                runOnUiThread { sendError(e.userMessage()) }
            } finally {
                recordingStopMode = RecordingStopMode.NONE
            }
        }
    }

    private fun startFileSession(uri: Uri) {
        if (sessionRunning) return
        if (!ensureModelsReadyForSession()) return

        // Validate MIME type
        val mime = contentResolver.getType(uri) ?: ""
        if (mime.isNotBlank() && !mime.startsWith("audio/")) {
            sendError("Please pick an audio file (this one is $mime).")
            return
        }

        // Validate size — cap at 100 MB to prevent OOM
        val size = runCatching {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull() ?: -1L
        if (size in 1..Long.MAX_VALUE && size > 100L * 1024 * 1024) {
            sendError("Audio file is too large (${size / (1024 * 1024)} MB). Maximum supported is 100 MB.")
            return
        }

        sessionRunning = true
        recordingStopMode = RecordingStopMode.NONE
        sendSessionStarted("file")
        lifecycleScope.launch {
            try {
                val onProgress: suspend (String, Int) -> Unit = { msg, pct ->
                    runOnUiThread { sendProgress(msg, pct) }
                }
                val samples = analyzer.decodeAudioFile(uri, onProgress)
                runAnalysis(samples, onProgress)
            } catch (e: Exception) {
                Log.e(TAG, "File session failed", e)
                runOnUiThread { sendError(e.userMessage()) }
            } finally {
                sessionRunning = false
                recordingStopMode = RecordingStopMode.NONE
            }
        }
    }

    private fun ensureModelsReadyForSession(): Boolean {
        val status = ModelDownloadService.currentStatus(this)
        downloadInProgress = status.downloadInProgress
        if (status.allReady && !status.downloadInProgress) return true
        sendModelStatus(status, showSetup = true)
        return false
    }

    private fun startModelDownload() {
        if (sessionRunning) return
        if (shouldRequestNotificationPermission()) {
            pendingModelDownloadAfterNotificationPermission = true
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_POST_NOTIFICATIONS,
            )
            return
        }
        startModelDownloadAfterNotificationPrompt()
    }

    private fun startModelDownloadAfterNotificationPrompt() {
        val initialStatus = ModelDownloadService.currentStatus(this)
        if (initialStatus.allReady) {
            sendModelStatus(initialStatus)
            return
        }

        downloadInProgress = true
        sendModelStatus(initialStatus, showSetup = true)
        ModelDownloadService.start(this)
    }

    private fun shouldRequestNotificationPermission(): Boolean =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    private suspend fun runAnalysis(
        audio: CapturedAudio,
        onProgress: suspend (String, Int) -> Unit,
    ) {
        analysisCancelled = false
        val result = analyzer.analyze(audio, onProgress)
        runOnUiThread {
            sessionRunning = false
            if (analysisCancelled) {
                analysisCancelled = false
                return@runOnUiThread
            }
            if (result.isSuccess) {
                sendReport(result.getOrNull()!!)
            } else {
                val err = result.exceptionOrNull()
                Log.e(TAG, "Analysis failed", err)
                val message = err.userMessage()
                if (message.startsWith("No speech detected")) {
                    sendNoSpeech(message, audio)
                } else {
                    sendError(message)
                }
            }
        }
    }

    private fun sendSessionStarted(kind: String) {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onSessionStarted(${JSONObject.quote(kind)});")
    }

    private fun sendProgress(message: String, percent: Int) {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onProgress(${JSONObject.quote(message)}, ${percent.coerceIn(0, 100)});")
    }

    private fun sendModelStatus(
        status: ModelDownloadStatus = ModelDownloadService.currentStatus(this),
        showSetup: Boolean = false,
    ) {
        val payload = status.toJson().apply {
            put("showSetup", showSetup)
            put("downloadInProgress", downloadInProgress)
        }
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onModelStatus($payload);")
    }

    private fun sendModelDownloadStarted(modelKey: String, label: String) {
        val payload = JSONObject().apply {
            put("model", modelKey)
            put("label", label)
            put("percent", 0)
        }
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onModelDownloadStarted($payload);")
    }

    private fun sendModelDownloadProgress(
        modelKey: String,
        label: String,
        downloadedMb: Float,
        totalMb: Float,
        percent: Int,
    ) {
        val payload = JSONObject().apply {
            put("model", modelKey)
            put("label", label)
            put("downloadedMb", downloadedMb.toDouble())
            put("totalMb", totalMb.toDouble())
            put("percent", percent.coerceIn(0, 100))
        }
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onModelDownloadProgress($payload);")
    }

    private fun sendModelDownloadComplete(status: ModelDownloadStatus) {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onModelDownloadComplete(${status.toJson()});")
    }

    private fun sendModelDownloadError(message: String, status: ModelDownloadStatus) {
        val payload = status.toJson().apply {
            put("message", message)
        }
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onModelDownloadError($payload);")
    }

    private fun sendReport(report: CoachingReport) {
        val json = report.toJson()
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onReport($json);")
        getSharedPreferences(sessionPrefsName, Context.MODE_PRIVATE)
            .edit()
            .putString(lastReportJsonKey, json.toString())
            .apply()
    }

    private fun restoreUiRoute() {
        val prefs = getSharedPreferences(sessionPrefsName, Context.MODE_PRIVATE)
        val route = prefs.getString(uiRouteKey, null)?.takeIf { it.isNotBlank() } ?: return
        val payload = JSONObject().apply {
            put("route", route)
            val selectedHistoryId = prefs.getString(uiRouteHistoryIdKey, null)
            put("selectedHistoryId", selectedHistoryId ?: JSONObject.NULL)
            val conversationId = prefs.getString(uiRouteConversationIdKey, null)
            put("conversationId", conversationId ?: JSONObject.NULL)
            put("selectedTurn", prefs.getInt(uiRouteTurnKey, 0).coerceAtLeast(0))
        }
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onUiRouteRestored($payload);")
    }

    private fun restoreLastReport() {
        val json = getSharedPreferences(sessionPrefsName, Context.MODE_PRIVATE)
            .getString(lastReportJsonKey, null) ?: return
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onReportRestored($json);")
    }

    private fun checkAndSendInterruptedNotice() {
        val prefs = getSharedPreferences(sessionPrefsName, Context.MODE_PRIVATE)
        if (prefs.getBoolean(pendingInterruptedNoticeKey, false)) {
            prefs.edit().remove(pendingInterruptedNoticeKey).apply()
            evaluate(
                "if (window.VoiceCoachApp && window.VoiceCoachApp.onPendingInterruptedNotice)" +
                " window.VoiceCoachApp.onPendingInterruptedNotice(true);"
            )
        }
    }

    private fun sendSessionCancelled() {
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onSessionCancelled();")
    }

    private fun sendError(message: String) {
        sessionRunning = false
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onError(${JSONObject.quote(message)});")
    }

    private fun sendNoSpeech(message: String, audio: CapturedAudio) {
        sessionRunning = false
        val payload = JSONObject().apply {
            put("message", message)
            put("createdAtMs", System.currentTimeMillis())
            put("durationSec", if (audio.sampleRate > 0) audio.samples.size.toDouble() / audio.sampleRate else 0.0)
        }
        evaluate("if (window.VoiceCoachApp) window.VoiceCoachApp.onNoSpeech($payload);")
    }

    private fun parseRecordingElapsedSeconds(message: String): Int =
        Regex("""(\d+)s\s*/""").find(message)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: recordingElapsedSeconds

    private fun refreshModelStatus() {
        val status = ModelDownloadService.currentStatus(this)
        if (status.downloadInProgress && !status.allReady) {
            ModelDownloadService.start(this)
        }
        handleModelDownloadStatus(status)
    }

    private fun handleModelDownloadStatus(status: ModelDownloadStatus) {
        downloadInProgress = status.downloadInProgress
        sendModelStatus(
            status,
            showSetup = status.showSetup || status.downloadInProgress || !status.allReady,
        )
        when (status.event) {
            ModelDownloadService.EVENT_STARTED -> {
                sendModelDownloadStarted(status.model, status.label)
            }
            ModelDownloadService.EVENT_PROGRESS -> {
                sendModelDownloadProgress(
                    status.model,
                    status.label,
                    status.downloadedMb,
                    status.totalMb,
                    status.percent,
                )
            }
            ModelDownloadService.EVENT_COMPLETE -> {
                sendModelDownloadComplete(status)
            }
            ModelDownloadService.EVENT_ERROR -> {
                sendModelDownloadError(status.message, status)
            }
        }
    }

    private fun evaluate(script: String) {
        webView.post { webView.evaluateJavascript(script, null) }
    }

    private fun CoachingReport.toJson(): JSONObject {
        val report = this
        return JSONObject().apply {
            put("createdAtMs", System.currentTimeMillis())
            put("durationSec", report.sentences.let { s ->
                if (s.isEmpty()) 0L else (s.last().endMs - s.first().startMs) / 1000L
            })
            put("overallWpm", report.overallWpm.toDouble())
            put("speechSegments", report.speechSegments)
            put("avgPauseMs", report.avgPauseMs)
            put("longPauseCount", report.longPauseCount)
            put("processingMs", report.processingMs)
            put("scores", JSONObject(report.scores))
            put("scoreReasons", JSONObject(report.scoreReasons))
            put("scoreConfidences", JSONObject(report.scoreConfidences))
            put("audioProcessing", report.audioProcessing.toJson())
            put("priorityDimension", report.priorityDimension)
            put("synthesis", report.observations)
            put("coachingText", report.recommendation)
            put("exercise", report.exercise)
            put("fillers", JSONObject(report.fillers))
            put("sentences", JSONArray().apply { report.sentences.forEach { put(it.toJson()) } })
            put("transcript", report.transcript)
        }
    }

    private fun com.voicecoach.pipeline.AudioProcessingDiagnostics.toJson(): JSONObject = JSONObject().apply {
        put("inputSampleRate", inputSampleRate)
        put("inputSamples", inputSamples)
        put("analysisSampleRate", analysisSampleRate)
        put("analysisSamples", analysisSamples)
        put("asrSampleRate", asrSampleRate)
        put("signalToNoiseDb", signalToNoiseDb.toDouble())
    }

    private fun SentenceResult.toJson(): JSONObject = JSONObject().apply {
        put("index", index)
        put("text", text)
        put("startMs", startMs)
        put("endMs", endMs)
        put("pauseBeforeMs", pauseBeforeMs)
        put("pitchMean", pitchMean.toDouble())
        put("pitchVar", pitchIqr.toDouble())
        put("rms", rms.toDouble())
        put("energyFade", energyFade.toDouble())
        put("wpm", wpm.toDouble())
    }

    private fun ModelDownloadStatus.toJson(): JSONObject = JSONObject().apply {
        put("gemmaReady", gemmaReady)
        put("asrReady", asrReady)
        put("allReady", allReady)
        put("showSetup", showSetup)
        put("downloadInProgress", downloadInProgress)
        put("event", event)
        put("model", model)
        put("label", label)
        put("downloadedMb", downloadedMb.toDouble())
        put("totalMb", totalMb.toDouble())
        put("percent", percent.coerceIn(0, 100))
        put("message", message)
    }

    private fun Throwable?.userMessage(): String =
        this?.message?.takeIf { it.isNotBlank() } ?: "The analysis could not finish. No audio left this phone."

    override fun onDestroy() {
        super.onDestroy()
        recordingStopMode = RecordingStopMode.DISCARD
        if (conversationActive) {
            // Unbind from the service but do NOT stop it. The foreground service must survive
            // transient Activity destroys (lock, config change) so inference can complete.
            // teardownConversationService() is reserved for explicit user end/cancel paths.
            conversationStateJob?.cancel()
            conversationStateJob = null
            if (conversationBound) {
                try { unbindService(conversationConnection) } catch (t: Throwable) {
                    Log.w(TAG, "unbindService threw during onDestroy", t)
                }
                conversationBound = false
            }
            conversationBinder = null
            // sessionManager reference is stale after unbind; the service still owns it.
            sessionManager = null
        }
        webView.removeJavascriptInterface("VoiceCoachAndroid")
        analyzer.close()
    }

    private companion object {
        const val MIN_PARTIAL_RECORDING_SECONDS = 5
        const val CONVERSATION_MIN_RECORDING_SECONDS = 10
        const val REQUEST_POST_NOTIFICATIONS = 2
        const val ASSET_HOST = "voicecoach.local"
        const val CONVERSATION_TURN_SECONDS = 60
        const val MAX_CONVERSATION_STARTER_CHARS = 240
        const val WARM_LOAD_TIMEOUT_MS = 30_000L
        // Runs the crash-recovery DB sweep at most once per process lifetime.
        val sweepDone = AtomicBoolean(false)
    }

    private inner class AssetWebViewClient : WebViewClient() {
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse? {
            val uri = request.url ?: return null
            if (uri.scheme != "https" || uri.host != ASSET_HOST) return null
            val assetPath = uri.path?.removePrefix("/")?.takeIf { it.isNotBlank() } ?: return null
            return try {
                WebResourceResponse(
                    mimeTypeForAsset(assetPath),
                    charsetForAsset(assetPath),
                    assets.open(assetPath),
                )
            } catch (_: FileNotFoundException) {
                null
            }
        }

        private fun mimeTypeForAsset(path: String): String = when {
            path.endsWith(".html", ignoreCase = true) -> "text/html"
            path.endsWith(".js", ignoreCase = true) || path.endsWith(".jsx", ignoreCase = true) -> "text/javascript"
            path.endsWith(".css", ignoreCase = true) -> "text/css"
            path.endsWith(".png", ignoreCase = true) -> "image/png"
            path.endsWith(".jpg", ignoreCase = true) || path.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
            path.endsWith(".svg", ignoreCase = true) -> "image/svg+xml"
            else -> "application/octet-stream"
        }

        private fun charsetForAsset(path: String): String? = when {
            path.endsWith(".html", ignoreCase = true) ||
                path.endsWith(".js", ignoreCase = true) ||
                path.endsWith(".jsx", ignoreCase = true) ||
                path.endsWith(".css", ignoreCase = true) -> "UTF-8"
            else -> null
        }
    }
}
