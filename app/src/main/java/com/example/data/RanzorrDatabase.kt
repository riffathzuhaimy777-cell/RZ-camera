package com.example.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "hardware_reports")
data class HardwareReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val generatedAtIso: String,
    val deviceModel: String,
    val processingTier: String,
    val cameraCount: Int,
    val reportJson: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "capture_records")
data class CaptureRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val mode: String,
    val format: String,
    val colorProfile: String,
    val lutName: String,
    val iso: Int,
    val shutterNs: Long,
    val kelvin: Int,
    val evIndex: Int,
    val width: Int,
    val height: Int,
    val timestampMs: Long = System.currentTimeMillis(),
    val notes: String = "",
    val portraitApertureF: Float = 0f
)

@Entity(tableName = "custom_luts")
data class CustomLutEntity(
    @PrimaryKey val id: String,
    val name: String,
    val filePath: String,
    val cubeSize: Int,
    val inputColorSpace: String,
    val outputColorSpace: String,
    val inputTransfer: String,
    val outputTransfer: String,
    val importedAtMs: Long = System.currentTimeMillis()
)

@Dao
interface HardwareReportDao {
    @Query("SELECT * FROM hardware_reports ORDER BY createdAtMs DESC LIMIT 1")
    fun observeLatestReport(): Flow<HardwareReportEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: HardwareReportEntity)
}

@Dao
interface CaptureRecordDao {
    @Query("SELECT * FROM capture_records ORDER BY timestampMs DESC")
    fun observeAllCaptures(): Flow<List<CaptureRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCapture(record: CaptureRecordEntity): Long

    @Query("UPDATE capture_records SET portraitApertureF = :apertureF WHERE id = :id")
    suspend fun updatePortraitAperture(id: Long, apertureF: Float)

    @Query("DELETE FROM capture_records WHERE id = :id")
    suspend fun deleteCapture(id: Long)
}

@Dao
interface CustomLutDao {
    @Query("SELECT * FROM custom_luts ORDER BY importedAtMs DESC")
    fun observeCustomLuts(): Flow<List<CustomLutEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLut(lut: CustomLutEntity)

    @Query("DELETE FROM custom_luts WHERE id = :id")
    suspend fun deleteLut(id: String)
}

@Database(
    entities = [HardwareReportEntity::class, CaptureRecordEntity::class, CustomLutEntity::class],
    version = 1,
    exportSchema = false
)
abstract class RanzorrDatabase : RoomDatabase() {
    abstract fun hardwareReportDao(): HardwareReportDao
    abstract fun captureRecordDao(): CaptureRecordDao
    abstract fun customLutDao(): CustomLutDao
}
