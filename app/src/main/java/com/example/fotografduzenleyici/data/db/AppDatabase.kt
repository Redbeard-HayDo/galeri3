package com.example.fotografduzenleyici.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PhotoScanEntity::class, FaceEntity::class, PersonEntity::class, PhotoTagEntity::class, MoveLogEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun photoDao(): PhotoDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        /** Yüz ve kişi verileri korunur; daha önce taranmış fotoğraflar yalnızca "tür" analizine alınır. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_scans ADD COLUMN tagged INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS photo_tags (" +
                        "photoId INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY(photoId, tag))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_photo_tags_tag ON photo_tags(tag)")
            }
        }

        /** Kalite ölçümleri (keskinlik, parmak izi) ve taşıma kaydı eklenir; mevcut yüzler/kişiler korunur. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_scans ADD COLUMN analysisVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE photo_scans ADD COLUMN sharpness REAL")
                db.execSQL("ALTER TABLE photo_scans ADD COLUMN dhash INTEGER")
                db.execSQL("ALTER TABLE photo_scans ADD COLUMN pixels INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS move_log (photoId INTEGER NOT NULL, originalPath TEXT NOT NULL, " +
                        "movedPath TEXT NOT NULL, movedAt INTEGER NOT NULL, PRIMARY KEY(photoId))"
                )
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "fotograf_duzenleyici.db",
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                    // Geliştirme aşaması: tanımsız bir şema değişirse veriyi silip baştan taratır.
                    .fallbackToDestructiveMigration()
                    .build().also { instance = it }
            }
    }
}
