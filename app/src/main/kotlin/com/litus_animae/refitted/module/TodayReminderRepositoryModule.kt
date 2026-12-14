package com.litus_animae.refitted.module

import com.litus_animae.refitted.data.reminder.TodayReminderRepository
import com.litus_animae.refitted.reminder.RoomTodayReminderRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class TodayReminderRepositoryModule {

  @Binds
  abstract fun bindRepository(
    repositoryImpl: RoomTodayReminderRepository
  ): TodayReminderRepository
}
