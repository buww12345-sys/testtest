package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [RecipeEntity::class, RoastBatchEntity::class],
    version = 2,
    exportSchema = false
)
abstract class RoastDatabase : RoomDatabase() {
    abstract fun recipeDao(): RecipeDao
    abstract fun roastBatchDao(): RoastBatchDao

    companion object {
        @Volatile
        private var INSTANCE: RoastDatabase? = null

        fun getInstance(context: Context): RoastDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RoastDatabase::class.java,
                    "roastlink_local.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
