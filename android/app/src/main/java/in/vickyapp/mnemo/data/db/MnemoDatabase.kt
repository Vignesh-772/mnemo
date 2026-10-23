package `in`.vickyapp.mnemo.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [EntryEntity::class, AudioClipEntity::class, EntryFts::class],
    version = 1,
    exportSchema = true,
)
abstract class MnemoDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao

    companion object {
        const val FILE_NAME = "mnemo.db"
    }
}
