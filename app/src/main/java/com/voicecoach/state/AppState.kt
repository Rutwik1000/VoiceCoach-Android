package com.voicecoach.state

import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Process-scoped message bus. Each flow is owned by exactly one domain:
 * - RecordingService owns recordingState, droppedFrames, todayStats
 * - SyncManager owns syncState
 * - WifiMonitor owns wifiState
 * - Onboarding/Settings own speakerIdState
 *
 * No other code should write to these flows. Read-only wrappers are
 * intentionally omitted to keep Phase 1 simple; add asStateFlow() views
 * when ViewModels are introduced in a later phase.
 */
object AppState {
    val recordingState = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val syncState      = MutableStateFlow<SyncState>(SyncState.Disconnected)
    val wifiState      = MutableStateFlow<WifiState>(WifiState.Unknown)
    val speakerIdState = MutableStateFlow<SpeakerIdState>(SpeakerIdState.NotEnrolled)
    val todayStats     = MutableStateFlow(TodayStats.empty())
    val droppedFrames  = MutableStateFlow(0)

    @VisibleForTesting
    fun reset() {
        recordingState.value  = RecordingState.Idle
        syncState.value       = SyncState.Disconnected
        wifiState.value       = WifiState.Unknown
        speakerIdState.value  = SpeakerIdState.NotEnrolled
        todayStats.value      = TodayStats.empty()
        droppedFrames.value   = 0
    }
}

sealed class RecordingState {
    object Idle      : RecordingState()
    object Recording : RecordingState()
    object Paused    : RecordingState()
    data class Error(val message: String) : RecordingState()
}

sealed class SyncState {
    object Disconnected  : SyncState()
    object Discovering   : SyncState()
    data class Syncing(val pending: Int, val done: Int) : SyncState()
    object IdleConnected : SyncState()
    object Unreachable   : SyncState()
    data class RetryBackoff(val nextRetryMs: Long) : SyncState()
}

sealed class WifiState {
    object Unknown : WifiState()
    object Home    : WifiState()
    object Away    : WifiState()
    object None    : WifiState()
}

sealed class SpeakerIdState {
    object NotEnrolled : SpeakerIdState()
    object Enrolled    : SpeakerIdState()
}

data class TodayStats(
    val chunkCount: Int,
    val totalDurationMs: Long,
    val pendingSync: Int
) {
    companion object {
        fun empty() = TodayStats(chunkCount = 0, totalDurationMs = 0L, pendingSync = 0)
    }
}
