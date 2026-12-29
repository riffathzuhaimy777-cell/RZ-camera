package com.example.data

import com.example.core.model.CaptureSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RanzorrRepository(
    private val hardwareReportDao: HardwareReportDao,
    private val captureRecordDao: CaptureRecordDao,
    private val customLutDao: CustomLutDao
) {
    val latestHardwareReport: Flow<HardwareReportEntity?> = hardwareReportDao.observeLatestReport()

    val captures: Flow<List<CaptureSummary>> = captureRecordDao.observeAllCaptures().map { list ->
        list.map {
            CaptureSummary(
                id = it.id,
                uriString = it.uriString,
                displayName = it.displayName,
                mimeType = it.mimeType,
                isVideo = it.isVideo,
                mode = it.mode,
                format = it.format,
                colorProfile = it.colorProfile,
                lutName = it.lutName,
                iso = it.iso,
                shutterNs = it.shutterNs,
                kelvin = it.kelvin,
                evIndex = it.evIndex,
                width = it.width,
                height = it.height,
                timestampMs = it.timestampMs,
                notes = it.notes,
                portraitApertureF = it.portraitApertureF
            )
        }
    }

    val customLuts: Flow<List<CustomLutEntity>> = customLutDao.observeCustomLuts()

    suspend fun saveHardwareReport(entity: HardwareReportEntity) {
        hardwareReportDao.insertReport(entity)
    }

    suspend fun recordCapture(entity: CaptureRecordEntity): Long =
        captureRecordDao.insertCapture(entity)

    suspend fun updatePortraitAperture(id: Long, apertureF: Float) {
        captureRecordDao.updatePortraitAperture(id, apertureF)
    }

    suspend fun deleteCapture(id: Long) {
        captureRecordDao.deleteCapture(id)
    }

    suspend fun saveCustomLut(entity: CustomLutEntity) {
        customLutDao.insertLut(entity)
    }

    suspend fun deleteCustomLut(id: String) {
        customLutDao.deleteLut(id)
    }
}
