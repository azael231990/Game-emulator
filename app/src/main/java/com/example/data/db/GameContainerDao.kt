package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface GameContainerDao {
    @Query("SELECT * FROM game_containers ORDER BY isBuiltInSample DESC, lastPlayedAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<GameContainerEntity>>

    @Query("SELECT * FROM game_containers WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<GameContainerEntity?>

    @Query("SELECT * FROM game_containers WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): GameContainerEntity?

    @Query("SELECT COUNT(*) FROM game_containers")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: GameContainerEntity): Long

    @Update
    suspend fun update(entity: GameContainerEntity)

    @Query("DELETE FROM game_containers WHERE id = :id")
    suspend fun deleteById(id: Long)
}
