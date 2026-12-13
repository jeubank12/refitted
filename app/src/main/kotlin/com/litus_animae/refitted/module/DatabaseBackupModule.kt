package com.litus_animae.refitted.module

import com.litus_animae.refitted.data.DatabaseBackup
import com.litus_animae.refitted.room.RoomDatabaseBackup
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DatabaseBackupModule {

    @Binds
    abstract fun bindDatabaseBackup(impl: RoomDatabaseBackup): DatabaseBackup
}
