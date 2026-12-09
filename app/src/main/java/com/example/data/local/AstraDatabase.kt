package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SessionEntity::class,
        QuestionEntity::class,
        AnswerChoiceEntity::class,
        AnswerEntity::class,
        AIProviderEntity::class,
        SettingsEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AstraDatabase : RoomDatabase() {
    abstract fun questionHistoryDao(): QuestionHistoryDao
    abstract fun aiProviderDao(): AIProviderDao
    abstract fun sessionDao(): SessionDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        const val DATABASE_NAME = "astra_ai_answer.db"

        // Explicit migration registry ready for future schema revisions.
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Reserved for future schema migrations.
            }
        }

        fun create(context: Context): AstraDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AstraDatabase::class.java,
                DATABASE_NAME
            ).build()
    }
}
