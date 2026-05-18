package com.voicecoach.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "voicecoach_prefs")

class PreferencesRepository(context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val HOME_SSID          = stringPreferencesKey("home_wifi_ssid")
        val LAPTOP_IP          = stringPreferencesKey("laptop_ip")
        val LAPTOP_HOSTNAME    = stringPreferencesKey("laptop_hostname")
        val LAPTOP_PORT        = intPreferencesKey("laptop_port")
        val SPEAKER_THRESHOLD  = floatPreferencesKey("speaker_threshold")
        val BATTERY_THRESHOLD  = intPreferencesKey("battery_threshold_pct")
        val STORAGE_LIMIT_MB   = intPreferencesKey("storage_limit_mb")
        val CHUNK_DURATION_MIN = intPreferencesKey("chunk_duration_min")
        val AUTO_START_ON_BOOT = booleanPreferencesKey("auto_start_on_boot")
        val SPEAKER_ENROLLED   = booleanPreferencesKey("speaker_enrolled")
        val SHOW_SCORE_REASONS = booleanPreferencesKey("show_score_reasons")
        val HAPTICS_ENABLED    = booleanPreferencesKey("haptics_enabled")
    }

    fun getHomeSsid(): Flow<String?> = appContext.dataStore.data.map { it[Keys.HOME_SSID] }
    fun getLaptopIp(): Flow<String?> = appContext.dataStore.data.map { it[Keys.LAPTOP_IP] }
    fun getLaptopHostname(): Flow<String?> = appContext.dataStore.data.map { it[Keys.LAPTOP_HOSTNAME] }
    fun getLaptopPort(): Flow<Int> = appContext.dataStore.data.map { it[Keys.LAPTOP_PORT] ?: 5005 }
    fun getSpeakerThreshold(): Flow<Float> = appContext.dataStore.data.map { it[Keys.SPEAKER_THRESHOLD] ?: 0.5f }
    fun isSpeakerEnrolled(): Flow<Boolean> = appContext.dataStore.data.map { it[Keys.SPEAKER_ENROLLED] ?: false }
    fun getChunkDurationMin(): Flow<Int> = appContext.dataStore.data.map { it[Keys.CHUNK_DURATION_MIN] ?: 5 }
    fun getShowScoreReasons(): Flow<Boolean> = appContext.dataStore.data.map { it[Keys.SHOW_SCORE_REASONS] ?: true }
    fun getHapticsEnabled(): Flow<Boolean> = appContext.dataStore.data.map { it[Keys.HAPTICS_ENABLED] ?: true }

    suspend fun setHomeSsid(ssid: String) { appContext.dataStore.edit { it[Keys.HOME_SSID] = ssid } }
    suspend fun setLaptopIp(ip: String) { appContext.dataStore.edit { it[Keys.LAPTOP_IP] = ip } }
    suspend fun setLaptopHostname(h: String) { appContext.dataStore.edit { it[Keys.LAPTOP_HOSTNAME] = h } }
    suspend fun setLaptopPort(port: Int) { appContext.dataStore.edit { it[Keys.LAPTOP_PORT] = port } }
    suspend fun setSpeakerThreshold(t: Float) { appContext.dataStore.edit { it[Keys.SPEAKER_THRESHOLD] = t } }
    suspend fun setSpeakerEnrolled(enrolled: Boolean) { appContext.dataStore.edit { it[Keys.SPEAKER_ENROLLED] = enrolled } }
    suspend fun setShowScoreReasons(show: Boolean) { appContext.dataStore.edit { it[Keys.SHOW_SCORE_REASONS] = show } }
    suspend fun setHapticsEnabled(enabled: Boolean) { appContext.dataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled } }
}
