package com.silentzone.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.silentzone.data.model.CategoryRule
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.data.model.ZoneTrackingState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [SilenceZone::class, TravelAlarm::class, CategoryRule::class, com.silentzone.data.model.DeletedPlace::class, ZoneTrackingState::class],
    version = 6,
    exportSchema = false
)
abstract class SilentZoneDatabase : RoomDatabase() {

    abstract fun silenceZoneDao(): SilenceZoneDao
    abstract fun travelAlarmDao(): TravelAlarmDao
    abstract fun categoryRuleDao(): CategoryRuleDao
    abstract fun deletedPlaceDao(): DeletedPlaceDao
    abstract fun zoneTrackingStateDao(): ZoneTrackingStateDao

    companion object {
        @Volatile
        private var INSTANCE: SilentZoneDatabase? = null

        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `deleted_places` (
                        `placeIdentifier` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `deletedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`placeIdentifier`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `travel_alarms` ADD COLUMN `ringtoneUri` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `travel_alarms` ADD COLUMN `ringtoneTitle` TEXT DEFAULT 'Default Alarm Tone'")
            }
        }

        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `zone_tracking_states` (
                        `zoneId` INTEGER NOT NULL,
                        `state` TEXT NOT NULL,
                        `stateSinceEpochMs` INTEGER NOT NULL,
                        `dwellDeadlineEpochMs` INTEGER,
                        `lastVerifiedAtEpochMs` INTEGER,
                        `lastLatitude` REAL,
                        `lastLongitude` REAL,
                        `lastAccuracyMeters` REAL,
                        PRIMARY KEY(`zoneId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_zone_tracking_states_state` ON `zone_tracking_states` (`state`)")
            }
        }

        fun getDatabase(context: Context): SilentZoneDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    SilentZoneDatabase::class.java,
                    "silentzone_database"
                )
                    .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            CoroutineScope(Dispatchers.IO).launch {
                                INSTANCE?.categoryRuleDao()?.insertAll(CategoryRule.defaultRules())
                            }
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
