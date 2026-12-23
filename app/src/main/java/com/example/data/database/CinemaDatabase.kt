package com.example.data.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "recent_movies")
data class RecentMovieEntity(
    @PrimaryKey val uriString: String,
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Float,
    val bitrateBps: Long,
    val rotationDegrees: Int,
    val videoCodec: String,
    val audioCodec: String,
    val hasAudio: Boolean,
    val lastPlayedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "calibration_settings")
data class CalibrationEntity(
    @PrimaryKey val id: Int = 1,
    val aspectRatioMode: String,
    val verticalZoom: Float,
    val horizontalZoom: Float,
    val bezelCompensationPercent: Float,
    val cropBoundaryOffset: Float,
    val verticalAlignment: Float,
    val horizontalAlignment: Float,
    val blackBarOpacity: Float,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Dao
interface RecentMovieDao {
    @Query("SELECT * FROM recent_movies ORDER BY lastPlayedAtMs DESC LIMIT 20")
    fun observeRecentMovies(): Flow<List<RecentMovieEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMovie(movie: RecentMovieEntity)

    @Query("DELETE FROM recent_movies WHERE uriString = :uriString")
    suspend fun deleteByUri(uriString: String)

    @Query("DELETE FROM recent_movies")
    suspend fun clearAll()
}

@Dao
interface CalibrationDao {
    @Query("SELECT * FROM calibration_settings WHERE id = 1")
    fun observeCalibration(): Flow<CalibrationEntity?>

    @Query("SELECT * FROM calibration_settings WHERE id = 1")
    suspend fun getCalibrationOnce(): CalibrationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCalibration(entity: CalibrationEntity)
}

@Database(
    entities = [RecentMovieEntity::class, CalibrationEntity::class],
    version = 1,
    exportSchema = false
)
abstract class CinemaDatabase : RoomDatabase() {
    abstract fun recentMovieDao(): RecentMovieDao
    abstract fun calibrationDao(): CalibrationDao

    companion object {
        @Volatile
        private var instance: CinemaDatabase? = null

        fun getInstance(context: Context): CinemaDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CinemaDatabase::class.java,
                    "multiphone_cinema.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
