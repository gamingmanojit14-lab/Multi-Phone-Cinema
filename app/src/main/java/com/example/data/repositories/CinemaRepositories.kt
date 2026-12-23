package com.example.data.repositories

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.database.CalibrationDao
import com.example.data.database.CalibrationEntity
import com.example.data.database.RecentMovieDao
import com.example.data.database.RecentMovieEntity
import com.example.domain.models.AppPreferences
import com.example.domain.models.AspectRatioMode
import com.example.domain.models.AudioRoutingMode
import com.example.domain.models.CalibrationSettings
import com.example.domain.models.VideoMetadata
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.cinemaDataStore: DataStore<Preferences> by preferencesDataStore(name = "cinema_prefs")

class RecentMoviesRepository(private val dao: RecentMovieDao) {
    val recentMovies: Flow<List<VideoMetadata>> = dao.observeRecentMovies().map { list ->
        list.map {
            VideoMetadata(
                uriString = it.uriString,
                fileName = it.fileName,
                mimeType = it.mimeType,
                fileSizeBytes = it.fileSizeBytes,
                durationMs = it.durationMs,
                width = it.width,
                height = it.height,
                frameRate = it.frameRate,
                bitrateBps = it.bitrateBps,
                rotationDegrees = it.rotationDegrees,
                videoCodec = it.videoCodec,
                audioCodec = it.audioCodec,
                hasAudio = it.hasAudio
            )
        }
    }

    suspend fun recordMovie(metadata: VideoMetadata) {
        dao.upsertMovie(
            RecentMovieEntity(
                uriString = metadata.uriString,
                fileName = metadata.fileName,
                mimeType = metadata.mimeType,
                fileSizeBytes = metadata.fileSizeBytes,
                durationMs = metadata.durationMs,
                width = metadata.width,
                height = metadata.height,
                frameRate = metadata.frameRate,
                bitrateBps = metadata.bitrateBps,
                rotationDegrees = metadata.rotationDegrees,
                videoCodec = metadata.videoCodec,
                audioCodec = metadata.audioCodec,
                hasAudio = metadata.hasAudio,
                lastPlayedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun removeMovie(uriString: String) = dao.deleteByUri(uriString)
    suspend fun clearHistory() = dao.clearAll()
}

class CalibrationRepository(private val dao: CalibrationDao) {
    val calibration: Flow<CalibrationSettings> = dao.observeCalibration().map { entity ->
        entity?.toDomain() ?: CalibrationSettings()
    }

    suspend fun loadOnce(): CalibrationSettings = dao.getCalibrationOnce()?.toDomain() ?: CalibrationSettings()

    suspend fun save(settings: CalibrationSettings) {
        dao.saveCalibration(
            CalibrationEntity(
                id = 1,
                aspectRatioMode = settings.aspectRatioMode.name,
                verticalZoom = settings.verticalZoom,
                horizontalZoom = settings.horizontalZoom,
                bezelCompensationPercent = settings.bezelCompensationPercent,
                cropBoundaryOffset = settings.cropBoundaryOffset,
                verticalAlignment = settings.verticalAlignment,
                horizontalAlignment = settings.horizontalAlignment,
                blackBarOpacity = settings.blackBarOpacity,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun resetDefaults() = save(CalibrationSettings())

    private fun CalibrationEntity.toDomain(): CalibrationSettings = CalibrationSettings(
        id = id,
        aspectRatioMode = runCatching { AspectRatioMode.valueOf(aspectRatioMode) }.getOrDefault(AspectRatioMode.FIT),
        verticalZoom = verticalZoom,
        horizontalZoom = horizontalZoom,
        bezelCompensationPercent = bezelCompensationPercent,
        cropBoundaryOffset = cropBoundaryOffset,
        verticalAlignment = verticalAlignment,
        horizontalAlignment = horizontalAlignment,
        blackBarOpacity = blackBarOpacity
    )
}

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val DEFAULT_SCREEN_COUNT = intPreferencesKey("default_screen_count")
        val AUDIO_MODE = stringPreferencesKey("audio_mode")
        val KEEP_AWAKE = booleanPreferencesKey("keep_screen_awake")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
    }

    val preferences: Flow<AppPreferences> = context.cinemaDataStore.data.map { prefs ->
        val defaultName = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Cinema Phone"
        AppPreferences(
            deviceName = prefs[Keys.DEVICE_NAME] ?: defaultName,
            defaultScreenCount = (prefs[Keys.DEFAULT_SCREEN_COUNT] ?: 2).coerceIn(2, 4),
            audioRoutingMode = runCatching {
                AudioRoutingMode.valueOf(prefs[Keys.AUDIO_MODE] ?: AudioRoutingMode.HOST_ONLY.name)
            }.getOrDefault(AudioRoutingMode.HOST_ONLY),
            keepScreenAwake = prefs[Keys.KEEP_AWAKE] ?: true,
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true
        )
    }

    suspend fun setDeviceName(name: String) {
        val sanitized = name.trim().take(32).ifEmpty { "Cinema Phone" }
        context.cinemaDataStore.edit { it[Keys.DEVICE_NAME] = sanitized }
    }

    suspend fun setDefaultScreenCount(count: Int) {
        context.cinemaDataStore.edit { it[Keys.DEFAULT_SCREEN_COUNT] = count.coerceIn(2, 4) }
    }

    suspend fun setAudioRoutingMode(mode: AudioRoutingMode) {
        context.cinemaDataStore.edit { it[Keys.AUDIO_MODE] = mode.name }
    }

    suspend fun setKeepScreenAwake(enabled: Boolean) {
        context.cinemaDataStore.edit { it[Keys.KEEP_AWAKE] = enabled }
    }

    suspend fun setAutoReconnect(enabled: Boolean) {
        context.cinemaDataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }
}
