package com.example.upivoice.data

// AppDatabase — Room database definition. Creates SQLite tables for PaymentEvent and DeduplicationRecord. Version 2.

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.upivoice.domain.DeduplicationRecord
import com.example.upivoice.domain.PaymentEvent

@Database(
    entities = [
        PaymentEvent::class,
        DeduplicationRecord::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun paymentEventDao(): PaymentEventDao

    abstract fun deduplicationDao(): DeduplicationDao

    companion object {
        private const val DATABASE_NAME = "upi_voice_assistant.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE payment_events ADD COLUMN senderName TEXT")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
