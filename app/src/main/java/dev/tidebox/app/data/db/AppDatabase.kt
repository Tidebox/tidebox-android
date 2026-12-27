package dev.tidebox.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [UploadEntity::class, OfflinePinEntity::class, OfflineFileEntity::class, BackupMediaEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun uploads(): UploadDao
    abstract fun offline(): OfflineDao
    abstract fun backup(): BackupDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "tidebox.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
