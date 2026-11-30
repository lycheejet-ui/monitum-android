package com.monitum.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.monitum.app.data.local.entity.ScheduledReminderEntity

@Dao
interface ScheduledReminderDao {
    @Query("SELECT * FROM scheduled_reminders WHERE id = :id")
    suspend fun getById(id: String): ScheduledReminderEntity?

    @Query("SELECT * FROM scheduled_reminders WHERE is_active = 1")
    suspend fun getAllActive(): List<ScheduledReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(reminder: ScheduledReminderEntity)

    @Query("UPDATE scheduled_reminders SET is_active = 0 WHERE id = :id")
    suspend fun deactivate(id: String)

    @Query("UPDATE scheduled_reminders SET is_active = 0, last_fired_at = :firedAt WHERE id = :id")
    suspend fun markFired(id: String, firedAt: Long)

    @Query("UPDATE scheduled_reminders SET last_fired_at = NULL WHERE id = :id")
    suspend fun clearLastFiredAt(id: String)

    @Query("DELETE FROM scheduled_reminders")
    suspend fun deleteAll()
}
