package com.example.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.example.modbus.RoastBatchRecord
import com.example.modbus.TelemetrySample
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "roast_batches")
data class RoastBatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchName: String,
    val recipeName: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val totalSeconds: Int,
    val dropTempCelsius: Double,
    val yellowingSeconds: Int?,
    val yellowingTempCelsius: Double?,
    val firstCrackSeconds: Int?,
    val firstCrackTempCelsius: Double?,
    val dtrPercent: Double?,
    val samplesPayload: String = "" // "sec,bt,sv,air;..."
) {
    fun toDomain(): RoastBatchRecord {
        val samples = if (samplesPayload.isBlank()) {
            emptyList()
        } else {
            samplesPayload.split(";").mapNotNull { chunk ->
                val parts = chunk.split(",")
                if (parts.size < 4) return@mapNotNull null
                val sec = parts[0].toIntOrNull() ?: return@mapNotNull null
                val bt = parts[1].toDoubleOrNull() ?: return@mapNotNull null
                val sv = parts[2].toIntOrNull() ?: 0
                val air = parts[3].toIntOrNull() ?: 0
                TelemetrySample(
                    elapsedSeconds = sec,
                    btCelsius = bt,
                    sv = sv,
                    actualSv = sv,
                    airflow = air,
                    timestampMs = createdAtMs + sec * 1000L
                )
            }
        }
        return RoastBatchRecord(
            id = id,
            batchName = batchName,
            recipeName = recipeName,
            createdAtMs = createdAtMs,
            totalSeconds = totalSeconds,
            dropTempCelsius = dropTempCelsius,
            yellowingSeconds = yellowingSeconds,
            yellowingTempCelsius = yellowingTempCelsius,
            firstCrackSeconds = firstCrackSeconds,
            firstCrackTempCelsius = firstCrackTempCelsius,
            dtrPercent = dtrPercent,
            samplesSummary = samples
        )
    }

    companion object {
        fun fromDomain(record: RoastBatchRecord): RoastBatchEntity {
            // Keep up to 240 points evenly sampled across the full roast for crisp local storage
            val source = record.samplesSummary
            val compact = if (source.size <= 240) source else {
                val stride = (source.size - 1).toDouble() / 239.0
                (0 until 240).map { i -> source[(i * stride).toInt().coerceAtMost(source.lastIndex)] }
            }
            val payload = compact.joinToString(";") { s ->
                "${s.elapsedSeconds},${"%.1f".format(s.btCelsius)},${s.actualSv},${s.airflow}"
            }
            return RoastBatchEntity(
                id = record.id,
                batchName = record.batchName,
                recipeName = record.recipeName,
                createdAtMs = record.createdAtMs,
                totalSeconds = record.totalSeconds,
                dropTempCelsius = record.dropTempCelsius,
                yellowingSeconds = record.yellowingSeconds,
                yellowingTempCelsius = record.yellowingTempCelsius,
                firstCrackSeconds = record.firstCrackSeconds,
                firstCrackTempCelsius = record.firstCrackTempCelsius,
                dtrPercent = record.dtrPercent,
                samplesPayload = payload
            )
        }
    }
}

@Dao
interface RoastBatchDao {
    @Query("SELECT * FROM roast_batches ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<RoastBatchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: RoastBatchEntity): Long

    @Query("DELETE FROM roast_batches WHERE id = :id")
    suspend fun deleteById(id: Long)
}
