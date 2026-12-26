package com.tunivo.app.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.tunivo.app.database.dao.PlaylistDao
import com.tunivo.app.database.dao.SongDao
import com.tunivo.app.database.entities.PlaylistEntity
import com.tunivo.app.database.entities.PlaylistEntryEntity
import com.tunivo.app.database.entities.SongEntity
import com.tunivo.app.database.migrations.Migrations

@Database(
    entities = [SongEntity::class, PlaylistEntity::class, PlaylistEntryEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class TunivoDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun playlistDao(): PlaylistDao

    companion object {
        const val FILE_NAME = "tunivo.db"

        fun create(context: Context): TunivoDatabase =
            Room.databaseBuilder(context.applicationContext, TunivoDatabase::class.java, FILE_NAME)
                .addMigrations(*Migrations.ALL)
                // User state (playlists, favourites) is the only non-reproducible data. If a migration
                // ever fails, rebuilding the index is safer than crashing on every launch.
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
