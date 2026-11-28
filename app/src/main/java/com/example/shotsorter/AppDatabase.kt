package com.example.shotsorter

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** 사용자 카테고리. position 순서가 곧 화면 표시 순서 (상위 4개 = 정리 화면 버튼) */
@Entity(tableName = "category")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
)

/** MediaStore 이미지 id -> 카테고리 id */
@Entity(tableName = "screenshot_tag")
data class TagEntity(
    @PrimaryKey val mediaId: Long,
    val categoryId: Long,
)

/** "나중에": 카테고리를 줄 만하지 않아 따로 빼둔 이미지 */
@Entity(tableName = "deferred_shot")
data class DeferredEntity(@PrimaryKey val mediaId: Long)

/** 삭제 대기 중인 이미지 (나중에 한 번에 휴지통으로 이동) */
@Entity(tableName = "pending_delete")
data class PendingDeleteEntity(@PrimaryKey val mediaId: Long)

@Dao
abstract class ShotDao {

    // ---- 관찰 ----
    @Query("SELECT * FROM category ORDER BY position, id")
    abstract fun observeCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM screenshot_tag")
    abstract fun observeTags(): Flow<List<TagEntity>>

    @Query("SELECT * FROM deferred_shot")
    abstract fun observeDeferred(): Flow<List<DeferredEntity>>

    @Query("SELECT * FROM pending_delete")
    abstract fun observePendingDeletes(): Flow<List<PendingDeleteEntity>>

    // ---- 카테고리 ----
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM category")
    abstract suspend fun nextCategoryPosition(): Int

    @Insert
    abstract suspend fun insertCategory(category: CategoryEntity): Long

    @Query("UPDATE category SET name = :name WHERE id = :id")
    abstract suspend fun renameCategory(id: Long, name: String)

    @Query("UPDATE category SET position = :position WHERE id = :id")
    abstract suspend fun setCategoryPosition(id: Long, position: Int)

    @Query("DELETE FROM category WHERE id = :id")
    abstract suspend fun deleteCategoryRow(id: Long)

    @Query("DELETE FROM screenshot_tag WHERE categoryId = :categoryId")
    abstract suspend fun deleteTagsOfCategory(categoryId: Long)

    // ---- 태그 / 나중에 / 삭제 대기 (저수준) ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertTags(tags: List<TagEntity>)

    @Query("DELETE FROM screenshot_tag WHERE mediaId IN (:ids)")
    abstract suspend fun removeTags(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertDeferred(items: List<DeferredEntity>)

    @Query("DELETE FROM deferred_shot WHERE mediaId IN (:ids)")
    abstract suspend fun removeDeferred(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertPendingDeletes(items: List<PendingDeleteEntity>)

    @Query("DELETE FROM pending_delete WHERE mediaId IN (:ids)")
    abstract suspend fun removePendingDeletes(ids: List<Long>)

    // ---- 상태 전이 (한 파일은 항상 하나의 상태) ----
    @Transaction
    open suspend fun addCategory(name: String): Long =
        insertCategory(CategoryEntity(name = name, position = nextCategoryPosition()))

    @Transaction
    open suspend fun deleteCategoryAndUnassign(id: Long) {
        deleteTagsOfCategory(id)
        deleteCategoryRow(id)
    }

    @Transaction
    open suspend fun reorderCategories(orderedIds: List<Long>) {
        orderedIds.forEachIndexed { index, id -> setCategoryPosition(id, index) }
    }

    @Transaction
    open suspend fun assignCategory(ids: List<Long>, categoryId: Long) {
        upsertTags(ids.map { TagEntity(it, categoryId) })
        ids.chunked(500).forEach { removeDeferred(it) }
    }

    @Transaction
    open suspend fun markDeferred(ids: List<Long>) {
        upsertDeferred(ids.map { DeferredEntity(it) })
        ids.chunked(500).forEach { removeTags(it) }
    }

    @Transaction
    open suspend fun markUnsorted(ids: List<Long>) {
        ids.chunked(500).forEach {
            removeTags(it)
            removeDeferred(it)
        }
    }

    @Transaction
    open suspend fun markPendingDelete(ids: List<Long>) {
        upsertPendingDeletes(ids.map { PendingDeleteEntity(it) })
    }

    /** 휴지통 이동이 끝난 이미지의 흔적을 모두 정리 */
    @Transaction
    open suspend fun clearAfterTrash(ids: List<Long>) {
        ids.chunked(500).forEach {
            removePendingDeletes(it)
            removeTags(it)
            removeDeferred(it)
        }
    }

    /** 삭제 대기를 취소하고 미분류로 되돌린다. */
    @Transaction
    open suspend fun restoreToUnsorted(ids: List<Long>) {
        ids.chunked(500).forEach {
            removePendingDeletes(it)
            removeTags(it)
            removeDeferred(it)
        }
    }
}

@Database(
    entities = [
        CategoryEntity::class,
        TagEntity::class,
        DeferredEntity::class,
        PendingDeleteEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): ShotDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        private val defaultCategories = listOf("영수증", "대화", "정보", "쇼핑")

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS pending_delete " +
                        "(mediaId INTEGER NOT NULL, PRIMARY KEY(mediaId))",
                )
            }
        }

        /** 카테고리를 이름 키에서 id + 순서 구조로 바꾸고, "기타"는 "나중에"로 옮긴다. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE category RENAME TO category_old")
                db.execSQL("ALTER TABLE screenshot_tag RENAME TO screenshot_tag_old")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS category " +
                        "(id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL, position INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS screenshot_tag " +
                        "(mediaId INTEGER NOT NULL, categoryId INTEGER NOT NULL, " +
                        "PRIMARY KEY(mediaId))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS deferred_shot " +
                        "(mediaId INTEGER NOT NULL, PRIMARY KEY(mediaId))",
                )
                db.execSQL(
                    "INSERT OR REPLACE INTO deferred_shot(mediaId) " +
                        "SELECT mediaId FROM screenshot_tag_old WHERE category = '기타'",
                )
                db.execSQL(
                    "INSERT INTO category(name, position) " +
                        "SELECT name, rowid FROM category_old " +
                        "WHERE name <> '기타' ORDER BY rowid",
                )
                db.execSQL(
                    "INSERT INTO screenshot_tag(mediaId, categoryId) " +
                        "SELECT t.mediaId, c.id FROM screenshot_tag_old t " +
                        "INNER JOIN category c ON c.name = t.category",
                )
                db.execSQL("DROP TABLE screenshot_tag_old")
                db.execSQL("DROP TABLE category_old")
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "shotsorter.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            defaultCategories.forEachIndexed { index, name ->
                                db.execSQL(
                                    "INSERT INTO category(name, position) VALUES ('$name', $index)",
                                )
                            }
                        }
                    })
                    .build()
                    .also { instance = it }
            }
    }
}
