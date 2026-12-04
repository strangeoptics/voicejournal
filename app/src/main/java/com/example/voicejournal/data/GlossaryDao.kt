package com.example.voicejournal.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Dao
interface GlossaryDao {
    @Query("SELECT * FROM glossary_entries ORDER BY normalizedTerm ASC")
    fun getAllGlossaryEntries(): Flow<List<GlossaryEntry>>

    @Query("SELECT * FROM glossary_entries ORDER BY normalizedTerm ASC")
    suspend fun getAllGlossaryEntriesList(): List<GlossaryEntry>

    @Query("SELECT * FROM glossary_entries WHERE id = :id LIMIT 1")
    suspend fun getGlossaryEntryById(id: UUID): GlossaryEntry?

    @Query("SELECT * FROM glossary_entries WHERE normalizedTerm = :normalizedTerm LIMIT 1")
    suspend fun getGlossaryEntryByNormalizedTerm(normalizedTerm: String): GlossaryEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: GlossaryEntry)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<GlossaryEntry>)

    @Update
    suspend fun update(entry: GlossaryEntry)

    @Query("DELETE FROM glossary_entries WHERE id = :id")
    suspend fun deleteById(id: UUID)

    @Delete
    suspend fun delete(entry: GlossaryEntry)
}
