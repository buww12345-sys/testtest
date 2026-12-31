package com.example.data

import com.example.modbus.RecipeStep
import com.example.modbus.RoastRecipe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RecipeRepository(private val dao: RecipeDao) {
    val recipesFlow: Flow<List<RoastRecipe>> = dao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun ensureStarterPresets() {
        if (dao.count() > 0) return
        val now = System.currentTimeMillis()
        val starters = listOf(
            RoastRecipe(
                name = "淺焙範本 (可編輯)",
                description = "高酸甜度手沖配方：快回溫、穩升溫、一爆前滑行",
                steps = listOf(
                    RecipeStep(1, 185, 75, 45),
                    RecipeStep(2, 165, 75, 50),
                    RecipeStep(3, 176, 80, 55),
                    RecipeStep(4, 188, 80, 65),
                    RecipeStep(5, 196, 70, 70),
                    RecipeStep(6, 202, 60, 80),
                    RecipeStep(7, 206, 45, 85),
                    RecipeStep(8, 208, 30, 90),
                    RecipeStep(9, 0, 0, 0),
                    RecipeStep(10, 0, 0, 0)
                ),
                updatedAtMs = now
            ),
            RoastRecipe(
                name = "中焙範本 (可編輯)",
                description = "均衡焦糖化配方：適合單品與配方豆",
                steps = listOf(
                    RecipeStep(1, 190, 90, 40),
                    RecipeStep(2, 168, 90, 45),
                    RecipeStep(3, 180, 90, 50),
                    RecipeStep(4, 192, 90, 60),
                    RecipeStep(5, 200, 75, 65),
                    RecipeStep(6, 207, 75, 75),
                    RecipeStep(7, 212, 60, 80),
                    RecipeStep(8, 216, 45, 85),
                    RecipeStep(9, 218, 30, 90),
                    RecipeStep(10, 0, 0, 0)
                ),
                updatedAtMs = now - 1000L
            ),
            RoastRecipe(
                name = "深焙範本 (可編輯)",
                description = "義式濃縮配方：飽滿醇厚、二爆前出豆",
                steps = listOf(
                    RecipeStep(1, 195, 90, 40),
                    RecipeStep(2, 170, 90, 45),
                    RecipeStep(3, 184, 95, 50),
                    RecipeStep(4, 196, 95, 55),
                    RecipeStep(5, 205, 90, 65),
                    RecipeStep(6, 214, 80, 70),
                    RecipeStep(7, 220, 70, 75),
                    RecipeStep(8, 224, 60, 80),
                    RecipeStep(9, 227, 45, 85),
                    RecipeStep(10, 229, 30, 90)
                ),
                updatedAtMs = now - 2000L
            )
        )
        starters.forEach { dao.upsert(RecipeEntity.fromDomain(it)) }
    }

    suspend fun saveRecipe(recipe: RoastRecipe): Long {
        return dao.upsert(RecipeEntity.fromDomain(recipe.copy(updatedAtMs = System.currentTimeMillis())))
    }

    suspend fun deleteRecipe(id: Long) {
        dao.deleteById(id)
    }
}
