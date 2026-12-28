package de.koehntopp.streamcast.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Podcast::class, Episode::class, Chapter::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        fun instance(context: Context): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "streamcast.db",
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()

        /** Adds the star. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE episodes ADD COLUMN starred INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Prefixes episode ids with their feed and adds the chapter file URL. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE episodes ADD COLUMN chaptersUrl TEXT")
                // Chapters first: they look their feed up through the old id.
                db.execSQL("DELETE FROM chapters WHERE episodeId NOT IN (SELECT id FROM episodes)")
                db.execSQL(
                    "UPDATE chapters SET episodeId = (SELECT e.podcastFeedUrl || '|' || e.id " +
                        "FROM episodes e WHERE e.id = chapters.episodeId)",
                )
                db.execSQL("UPDATE episodes SET id = podcastFeedUrl || '|' || id")
            }
        }
    }
}