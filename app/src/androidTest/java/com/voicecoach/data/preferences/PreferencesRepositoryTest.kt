package com.voicecoach.data.preferences

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreferencesRepositoryTest {

    @Test
    fun practicalSettingsPersistUpdates() = runTest {
        val repo = PreferencesRepository(ApplicationProvider.getApplicationContext())

        repo.setShowScoreReasons(true)
        repo.setHapticsEnabled(true)
        assertTrue(repo.getShowScoreReasons().first())
        assertTrue(repo.getHapticsEnabled().first())

        repo.setShowScoreReasons(false)
        repo.setHapticsEnabled(false)
        assertFalse(repo.getShowScoreReasons().first())
        assertFalse(repo.getHapticsEnabled().first())
    }
}
