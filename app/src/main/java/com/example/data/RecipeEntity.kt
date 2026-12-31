package com.example.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.example.modbus.ModbusRegisterMap
import com.example.modbus.RecipeStep
import com.example.modbus.RoastRecipe
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "roast_recipes")
data class RecipeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val stepsPayload: String, // Encoded as "sv,time,air;sv,time,air;..." (10 steps)
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toDomain(): RoastRecipe {
        val parsed = stepsPayload.split(";").mapIndexed { index, raw ->
            val parts = raw.split(",")
            RecipeStep(
                stepNumber = index + 1,
                sv = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(ModbusRegisterMap.MIN_SV, ModbusRegisterMap.MAX_SV) ?: 0,
                timeSeconds = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(ModbusRegisterMap.MIN_STEP_TIME, ModbusRegisterMap.MAX_STEP_TIME) ?: 0,
                airPercent = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR) ?: 0
            )
        }
        val normalized = (0 until ModbusRegisterMap.RECIPE_STEP_COUNT).map { i ->
            parsed.getOrNull(i) ?: RecipeStep(stepNumber = i + 1, sv = 0, timeSeconds = 0, airPercent = 0)
        }
        return RoastRecipe(
            id = id,
            name = name,
            description = description,
            steps = normalized,
            updatedAtMs = updatedAtMs
        )
    }

    companion object {
        fun fromDomain(recipe: RoastRecipe): RecipeEntity {
            val encoded = (0 until ModbusRegisterMap.RECIPE_STEP_COUNT).joinToString(";") { i ->
                val step = recipe.steps.getOrNull(i)
                val sv = step?.sv?.coerceIn(ModbusRegisterMap.MIN_SV, ModbusRegisterMap.MAX_SV) ?: 0
                val time = step?.timeSeconds?.coerceIn(ModbusRegisterMap.MIN_STEP_TIME, ModbusRegisterMap.MAX_STEP_TIME) ?: 0
                val air = step?.airPercent?.coerceIn(ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR) ?: 0
                "$sv,$time,$air"
            }
            return RecipeEntity(
                id = recipe.id,
                name = recipe.name,
                description = recipe.description,
                stepsPayload = encoded,
                updatedAtMs = recipe.updatedAtMs
            )
        }
    }
}

@Dao
interface RecipeDao {
    @Query("SELECT * FROM roast_recipes ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<RecipeEntity>>

    @Query("SELECT COUNT(*) FROM roast_recipes")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecipeEntity): Long

    @Query("DELETE FROM roast_recipes WHERE id = :id")
    suspend fun deleteById(id: Long)
}
