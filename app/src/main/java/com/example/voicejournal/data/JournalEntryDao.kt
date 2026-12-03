package com.example.voicejournal.data

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID

@Dao
interface JournalEntryDao {
    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL ORDER BY start_datetime DESC, id DESC")
    fun getEntriesWithCategories(): Flow<List<EntryWithCategories>>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL ORDER BY start_datetime DESC, id DESC")
    fun getEntriesPagingSource(): PagingSource<Int, EntryWithCategories>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL AND id IN (SELECT entryId FROM journal_entry_category_cross_ref WHERE categoryId = :categoryId) ORDER BY start_datetime DESC, id DESC")
    fun getEntriesPagingSourceForCategory(categoryId: Int): PagingSource<Int, EntryWithCategories>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC, id DESC")
    fun getDeletedEntriesPagingSource(): PagingSource<Int, EntryWithCategories>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL")
    suspend fun getAllEntriesWithCategories(): List<EntryWithCategories>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL ORDER BY start_datetime DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun getPaginatedEntriesWithCategories(limit: Int, offset: Int): List<EntryWithCategories>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL AND id IN (SELECT entryId FROM journal_entry_category_cross_ref WHERE categoryId = :categoryId) ORDER BY start_datetime DESC, id DESC")
    suspend fun getEntriesForCategory(categoryId: Int): List<EntryWithCategories>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL AND id IN (SELECT entryId FROM journal_entry_category_cross_ref WHERE categoryId = :categoryId) ORDER BY start_datetime DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun getPaginatedEntriesForCategory(categoryId: Int, limit: Int, offset: Int): List<EntryWithCategories>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun getPaginatedDeletedEntries(limit: Int, offset: Int): List<EntryWithCategories>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE id = :entryId AND deletedAt IS NULL")
    suspend fun getEntryById(entryId: UUID): EntryWithCategories?

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE id = :entryId")
    suspend fun getEntryByIdIncludingDeleted(entryId: UUID): EntryWithCategories?

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE id IN (:ids) ORDER BY start_datetime ASC")
    suspend fun getEntriesByIds(ids: Collection<UUID>): List<EntryWithCategories>

    @Transaction
    @Query("""
        SELECT * FROM journal_entries 
        WHERE
            deletedAt IS NULL AND
            stop_datetime IS NOT NULL AND
            (
                -- Entries that start within the window
                (start_datetime >= :startTime AND start_datetime < :endTime) OR
                -- Entries that end within the window
                (stop_datetime > :startTime AND stop_datetime <= :endTime) OR
                -- Entries that span the entire window
                (start_datetime < :startTime AND stop_datetime > :endTime)
            )
        ORDER BY start_datetime ASC
    """)
    fun getEntriesForCalendar(startTime: Long, endTime: Long): Flow<List<EntryWithCategories>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOrIgnore(entry: JournalEntry): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntriesOrIgnore(entries: List<JournalEntry>): List<Long>

    @Update
    suspend fun update(entry: JournalEntry)

    @Update
    suspend fun updateEntries(entries: List<JournalEntry>)

    @Transaction
    suspend fun insert(entry: JournalEntry) {
        if (insertOrIgnore(entry) == -1L) {
            update(entry)
        }
    }

    @Transaction
    suspend fun upsertEntries(entries: List<JournalEntry>) {
        if (entries.isEmpty()) return
        val deduplicated = entries.associateBy { it.id }.values.toList()
        val rowIds = insertEntriesOrIgnore(deduplicated)
        val existingToUpdate = deduplicated.filterIndexed { index, _ -> rowIds[index] == -1L }
        if (existingToUpdate.isNotEmpty()) {
            updateEntries(existingToUpdate)
        }
    }

    @Query("UPDATE journal_entries SET checked = :isChecked WHERE id = :id")
    suspend fun updateChecked(id: UUID, isChecked: Boolean)

    @Query("UPDATE journal_entries SET zoneId = :zoneId WHERE id IN (:ids)")
    suspend fun updateZoneIdByIds(ids: Collection<UUID>, zoneId: String?)

    @Query("UPDATE journal_entries SET deletedAt = :timestamp WHERE id = :id")
    suspend fun softDelete(id: UUID, timestamp: Long)

    @Query("UPDATE journal_entries SET deletedAt = :timestamp WHERE id IN (:ids)")
    suspend fun softDeleteByIds(ids: Collection<UUID>, timestamp: Long)

    @Query("DELETE FROM journal_entries WHERE id IN (:ids)")
    suspend fun hardDeleteByIds(ids: Collection<UUID>)

    @Query("UPDATE journal_entries SET deletedAt = NULL WHERE id = :id")
    suspend fun restoreEntry(id: UUID)

    @Query("UPDATE journal_entries SET deletedAt = NULL WHERE id IN (:ids)")
    suspend fun restoreByIds(ids: Collection<UUID>)

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC LIMIT 1")
    suspend fun getLatestDeletedEntry(): EntryWithCategories?

    @Query("SELECT COUNT(id) FROM journal_entries WHERE deletedAt IS NOT NULL")
    fun getDeletedEntriesCount(): Flow<Int>

    @Query("UPDATE journal_entries SET deletedAt = :timestamp WHERE deletedAt IS NULL")
    suspend fun softDeleteAll(timestamp: Long = System.currentTimeMillis())

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertJournalEntryCategoryCrossRef(crossRef: JournalEntryCategoryCrossRef)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertJournalEntryCategoryCrossRefs(crossRefs: List<JournalEntryCategoryCrossRef>)

    @Query("DELETE FROM journal_entry_category_cross_ref WHERE entryId = :entryId")
    suspend fun deleteCrossRefsForEntry(entryId: UUID)

    @Query("DELETE FROM journal_entry_category_cross_ref WHERE entryId IN (:entryIds)")
    suspend fun deleteCrossRefsForEntries(entryIds: Collection<UUID>)

    suspend fun resolveCategories(
        categories: List<Category>,
        categoryDao: CategoryDao,
        categoryCache: MutableMap<String, Category>
    ): List<Category> {
        if (categories.isEmpty()) return emptyList()
        val resolvedList = ArrayList<Category>(categories.size)
        for (category in categories) {
            if (JournalConstants.isVirtualDeletedCategory(category) || category.category.isBlank()) {
                continue
            }
            val existingById = if (category.id > 0) {
                categoryCache.values.firstOrNull { it.id == category.id }
            } else {
                null
            }
            val existing = existingById ?: categoryCache[category.category]
            if (existing != null) {
                resolvedList.add(existing)
            } else {
                val safeOrderIndex = category.orderIndex.coerceIn(0, Int.MAX_VALUE - 2)
                val newId = categoryDao.insertCategory(category.copy(id = 0, orderIndex = safeOrderIndex))
                val resolved = if (newId != -1L) {
                    category.copy(id = newId.toInt(), orderIndex = safeOrderIndex)
                } else {
                    categoryDao.getCategoryByName(category.category)
                        ?: category.copy(id = newId.toInt(), orderIndex = safeOrderIndex)
                }
                categoryCache[resolved.category] = resolved
                resolvedList.add(resolved)
            }
        }
        return resolvedList.distinctBy { it.id }
    }

    @Transaction
    suspend fun insertWithCategories(
        entry: JournalEntry,
        categories: List<Category>,
        categoryDao: CategoryDao
    ): List<Category> {
        insert(entry)
        val filtered = categories.filterNot {
            JournalConstants.isVirtualDeletedCategory(it) || it.category.isBlank()
        }
        if (filtered.isEmpty()) return emptyList()
        val categoryCache = categoryDao.getAllCategoriesList()
            .associateByTo(LinkedHashMap()) { it.category }
        val resolved = resolveCategories(filtered, categoryDao, categoryCache)
        if (resolved.isNotEmpty()) {
            insertJournalEntryCategoryCrossRefs(
                resolved.map { cat -> JournalEntryCategoryCrossRef(entry.id, cat.id) }
            )
        }
        return resolved
    }

    @Transaction
    suspend fun updateWithCategories(entry: JournalEntry, categories: List<Category>, categoryDao: CategoryDao) {
        update(entry)
        deleteCrossRefsForEntry(entry.id)
        val filtered = categories.filterNot {
            JournalConstants.isVirtualDeletedCategory(it) || it.category.isBlank()
        }
        if (filtered.isEmpty()) return
        val categoryCache = categoryDao.getAllCategoriesList()
            .associateByTo(LinkedHashMap()) { it.category }
        val resolved = resolveCategories(filtered, categoryDao, categoryCache)
        if (resolved.isNotEmpty()) {
            insertJournalEntryCategoryCrossRefs(
                resolved.map { cat -> JournalEntryCategoryCrossRef(entry.id, cat.id) }
            )
        }
    }

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL AND start_datetime >= :startDateMillis AND start_datetime < :endDateMillis AND id IN (SELECT entryId FROM journal_entry_category_cross_ref WHERE categoryId = :categoryId) ORDER BY start_datetime DESC")
    fun getEntriesWithCategoriesInDateRangeForCategory(categoryId: Int, startDateMillis: Long, endDateMillis: Long): Flow<List<EntryWithCategories>>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL AND start_datetime >= :startDateMillis AND start_datetime < :endDateMillis ORDER BY start_datetime DESC")
    fun getEntriesWithCategoriesInDateRange(startDateMillis: Long, endDateMillis: Long): Flow<List<EntryWithCategories>>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NULL ORDER BY start_datetime DESC, id DESC")
    suspend fun getAllEntriesWithCategoriesOrdered(): List<EntryWithCategories>

    @Transaction
    @Query("SELECT * FROM journal_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC, id DESC")
    suspend fun getAllDeletedEntriesOrdered(): List<EntryWithCategories>

    @Transaction
    @Query("""
        SELECT * FROM journal_entries
        WHERE deletedAt IS NULL
          AND LOWER(
              REPLACE(
                  REPLACE(
                      REPLACE(
                          REPLACE(content, 'Ä', 'ä'),
                      'Ö', 'ö'),
                  'Ü', 'ü'),
              'ẞ', 'ß')
          ) LIKE '%' || :normalizedEscapedQuery || '%' ESCAPE '\'
        ORDER BY start_datetime DESC, id DESC
    """)
    fun searchEntriesNormalized(normalizedEscapedQuery: String): Flow<List<EntryWithCategories>>

    @Transaction
    @Query("""
        SELECT * FROM journal_entries
        WHERE deletedAt IS NULL
          AND LOWER(
              REPLACE(
                  REPLACE(
                      REPLACE(
                          REPLACE(content, 'Ä', 'ä'),
                      'Ö', 'ö'),
                  'Ü', 'ü'),
              'ẞ', 'ß')
          ) LIKE '%' || :normalizedEscapedQuery || '%' ESCAPE '\'
        ORDER BY start_datetime DESC, id DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchPaginatedEntriesNormalized(
        normalizedEscapedQuery: String,
        limit: Int,
        offset: Int
    ): List<EntryWithCategories>

    @Transaction
    @Query("""
        SELECT * FROM journal_entries
        WHERE deletedAt IS NULL
          AND id IN (SELECT entryId FROM journal_entry_category_cross_ref WHERE categoryId = :categoryId)
          AND LOWER(
              REPLACE(
                  REPLACE(
                      REPLACE(
                          REPLACE(content, 'Ä', 'ä'),
                      'Ö', 'ö'),
                  'Ü', 'ü'),
              'ẞ', 'ß')
          ) LIKE '%' || :normalizedEscapedQuery || '%' ESCAPE '\'
        ORDER BY start_datetime DESC, id DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchPaginatedEntriesForCategoryNormalized(
        categoryId: Int,
        normalizedEscapedQuery: String,
        limit: Int,
        offset: Int
    ): List<EntryWithCategories>

    @Transaction
    @Query("""
        SELECT * FROM journal_entries
        WHERE deletedAt IS NOT NULL
          AND LOWER(
              REPLACE(
                  REPLACE(
                      REPLACE(
                          REPLACE(content, 'Ä', 'ä'),
                      'Ö', 'ö'),
                  'Ü', 'ü'),
              'ẞ', 'ß')
          ) LIKE '%' || :normalizedEscapedQuery || '%' ESCAPE '\'
        ORDER BY deletedAt DESC, id DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchPaginatedDeletedEntriesNormalized(
        normalizedEscapedQuery: String,
        limit: Int,
        offset: Int
    ): List<EntryWithCategories>

    fun searchEntries(query: String): Flow<List<EntryWithCategories>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return flowOf(emptyList())

        val escapedSqlQuery = JournalConstants.normalizeSearchQueryForSql(trimmed)
        if (escapedSqlQuery == null) {
            return getEntriesWithCategories().map { entries ->
                entries.filter { it.entry.content.contains(trimmed, ignoreCase = true) }
            }
        }
        return searchEntriesNormalized(escapedSqlQuery)
    }

    suspend fun searchPaginatedEntries(
        query: String,
        limit: Int,
        offset: Int
    ): List<EntryWithCategories> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return getPaginatedEntriesWithCategories(limit, offset)

        val escapedSqlQuery = JournalConstants.normalizeSearchQueryForSql(trimmed)
        if (escapedSqlQuery == null) {
            return getAllEntriesWithCategoriesOrdered()
                .filter { it.entry.content.contains(trimmed, ignoreCase = true) }
                .drop(offset)
                .take(limit)
        }
        return searchPaginatedEntriesNormalized(escapedSqlQuery, limit, offset)
    }

    suspend fun searchPaginatedEntriesForCategory(
        categoryId: Int,
        query: String,
        limit: Int,
        offset: Int
    ): List<EntryWithCategories> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return getPaginatedEntriesForCategory(categoryId, limit, offset)

        val escapedSqlQuery = JournalConstants.normalizeSearchQueryForSql(trimmed)
        if (escapedSqlQuery == null) {
            return getEntriesForCategory(categoryId)
                .filter { it.entry.content.contains(trimmed, ignoreCase = true) }
                .drop(offset)
                .take(limit)
        }
        return searchPaginatedEntriesForCategoryNormalized(categoryId, escapedSqlQuery, limit, offset)
    }

    suspend fun searchPaginatedDeletedEntries(
        query: String,
        limit: Int,
        offset: Int
    ): List<EntryWithCategories> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return getPaginatedDeletedEntries(limit, offset)

        val escapedSqlQuery = JournalConstants.normalizeSearchQueryForSql(trimmed)
        if (escapedSqlQuery == null) {
            return getAllDeletedEntriesOrdered()
                .filter { it.entry.content.contains(trimmed, ignoreCase = true) }
                .drop(offset)
                .take(limit)
        }
        return searchPaginatedDeletedEntriesNormalized(escapedSqlQuery, limit, offset)
    }

    @Query("""
        SELECT COUNT(*) FROM journal_entries AS je,
            (SELECT start_datetime, id FROM journal_entries WHERE id = :entryId AND deletedAt IS NULL) AS target
        WHERE je.deletedAt IS NULL
          AND (je.start_datetime > target.start_datetime
               OR (je.start_datetime = target.start_datetime AND je.id > target.id))
    """)
    suspend fun getPositionOfEntry(entryId: UUID): Int

    @Query("""
        SELECT COUNT(*) FROM journal_entries AS je,
            (SELECT start_datetime, id FROM journal_entries WHERE id = :entryId AND deletedAt IS NULL) AS target
        WHERE je.deletedAt IS NULL
          AND je.id IN (SELECT entryId FROM journal_entry_category_cross_ref WHERE categoryId = :categoryId)
          AND (je.start_datetime > target.start_datetime
               OR (je.start_datetime = target.start_datetime AND je.id > target.id))
    """)
    suspend fun getPositionOfEntryInCategory(entryId: UUID, categoryId: Int): Int

    @Query("""
        SELECT COUNT(*) FROM journal_entries AS je,
            (SELECT deletedAt, id FROM journal_entries WHERE id = :entryId AND deletedAt IS NOT NULL) AS target
        WHERE je.deletedAt IS NOT NULL
          AND (je.deletedAt > target.deletedAt
               OR (je.deletedAt = target.deletedAt AND je.id > target.id))
    """)
    suspend fun getPositionOfDeletedEntry(entryId: UUID): Int
}