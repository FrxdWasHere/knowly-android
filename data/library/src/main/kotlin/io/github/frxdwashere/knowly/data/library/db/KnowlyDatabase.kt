package io.github.frxdwashere.knowly.data.library.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Knowly local database, schema version 1.
 *
 * exportSchema is false for this staging slice to avoid a schema-directory
 * requirement; the coordinator flips it on (with the schema dir checked in)
 * before schema freeze, per blueprint section 4.2. No destructive fallback
 * is ever configured: a failed migration must leave the last known-good
 * generation intact and reach a named recovery path.
 */
@Database(
    entities = [
        ProfileEntity::class,
        GenerationEntity::class,
        ProfilePointerEntity::class,
        DeckEntity::class,
        QuestionEntity::class,
        SrsCardEntity::class,
        ProgressEntity::class,
        AnswerHistoryEntity::class,
        SessionSummaryEntity::class,
        SettingsEntity::class,
        OpaqueBlobEntity::class,
        SearchDocumentEntity::class,
        SearchFtsEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class KnowlyDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun generationDao(): GenerationDao
    abstract fun deckDao(): DeckDao
    abstract fun questionDao(): QuestionDao
    abstract fun srsDao(): SrsDao
    abstract fun progressDao(): ProgressDao
    abstract fun settingsDao(): SettingsDao
    abstract fun searchDao(): SearchDao
}

/**
 * Construction seam for the coordinator's DI wiring (no Hilt module here).
 * The database is purely local: building it constructs no network client,
 * which is what makes the demo profile's zero-network boundary structural.
 */
object KnowlyDatabaseFactory {
    const val DATABASE_NAME: String = "knowly.db"

    fun create(context: Context, name: String = DATABASE_NAME): KnowlyDatabase =
        Room.databaseBuilder(context.applicationContext, KnowlyDatabase::class.java, name)
            .build()

    /** In-memory variant for instrumentation tests; never used in production. */
    fun createInMemory(context: Context): KnowlyDatabase =
        Room.inMemoryDatabaseBuilder(
            context.applicationContext,
            KnowlyDatabase::class.java,
        ).build()
}
