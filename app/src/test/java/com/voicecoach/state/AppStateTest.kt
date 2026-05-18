package com.voicecoach.state

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class AppStateTest {

    @Before
    fun setUp() {
        AppState.reset()
    }

    @Test
    fun `initial recording state is Idle`() {
        assertEquals(RecordingState.Idle, AppState.recordingState.value)
    }

    @Test
    fun `initial sync state is Disconnected`() {
        assertEquals(SyncState.Disconnected, AppState.syncState.value)
    }

    @Test
    fun `initial speaker id state is NotEnrolled`() {
        assertEquals(SpeakerIdState.NotEnrolled, AppState.speakerIdState.value)
    }

    @Test
    fun `todayStats empty has zero values`() {
        val stats = TodayStats.empty()
        assertEquals(0, stats.chunkCount)
        assertEquals(0L, stats.totalDurationMs)
        assertEquals(0, stats.pendingSync)
    }
}
