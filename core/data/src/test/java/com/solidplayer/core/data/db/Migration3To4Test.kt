package com.solidplayer.core.data.db

import android.content.ContentValues
import android.database.Cursor
import android.os.CancellationSignal
import android.util.Pair
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.SupportSQLiteStatement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * 校验 DB v3 → v4 迁移 SQL 与导出的 Room schema (`4.json`) 严格一致。
 */
class Migration3To4Test {

    @Test
    fun `MIGRATION_3_4 添加 matchState 与 matchCheckedAt 并回填已匹配行`() {
        val executed = mutableListOf<String>()
        val db = RecordingSqliteDatabase(executed)

        MIGRATION_3_4.migrate(db)

        assertEquals(3, executed.size)
        assertTrue(
            executed.any {
                it.contains("ADD COLUMN matchState TEXT NOT NULL DEFAULT 'pending'")
            },
        )
        assertTrue(
            executed.any {
                it.contains("ADD COLUMN matchCheckedAt INTEGER NOT NULL DEFAULT 0")
            },
        )
        assertTrue(
            executed.any {
                it.contains("UPDATE media_file SET matchState = 'matched' WHERE episodeId IS NOT NULL")
            },
        )
    }

    @Test
    fun `导出的 4_json schema 包含 v4 版本与一致的列默认值`() {
        // Gradle 单测工作目录为模块根（core/data），同时兼容从仓库根运行
        val candidates = listOf(
            File("schemas/com.solidplayer.core.data.db.SolidPlayerDatabase/4.json"),
            File("core/data/schemas/com.solidplayer.core.data.db.SolidPlayerDatabase/4.json"),
        )
        val schemaFile = candidates.firstOrNull { it.exists() }
            ?: error("未找到导出的 Room v4 schema 文件")

        val root = Json.parseToJsonElement(schemaFile.readText()).jsonObject
        val database = root["database"]!!.jsonObject
        assertEquals(4, database["version"]!!.jsonPrimitive.content.toInt())

        val mediaFileTable = database["entities"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["tableName"]!!.jsonPrimitive.content == "media_file" }
        val fieldsByName = mediaFileTable["fields"]!!.jsonArray
            .map { it.jsonObject }
            .associateBy { it["columnName"]!!.jsonPrimitive.content }

        val matchState = fieldsByName["matchState"]!!
        assertEquals("TEXT", matchState["affinity"]!!.jsonPrimitive.content)
        assertEquals("true", matchState["notNull"]!!.jsonPrimitive.content)
        assertEquals("'pending'", matchState["defaultValue"]!!.jsonPrimitive.content)

        val matchCheckedAt = fieldsByName["matchCheckedAt"]!!
        assertEquals("INTEGER", matchCheckedAt["affinity"]!!.jsonPrimitive.content)
        assertEquals("true", matchCheckedAt["notNull"]!!.jsonPrimitive.content)
        assertEquals("0", matchCheckedAt["defaultValue"]!!.jsonPrimitive.content)
    }

    /** 只记录 `execSQL` 的轻量桩实现，避免引入 Android SQLite 运行时。 */
    private class RecordingSqliteDatabase(
        private val statements: MutableList<String>,
    ) : SupportSQLiteDatabase {
        override fun execSQL(sql: String) {
            statements += sql
        }

        override fun execSQL(sql: String, bindArgs: Array<out Any?>) {
            statements += sql
        }

        override fun compileStatement(sql: String): SupportSQLiteStatement = unsupported()
        override fun beginTransaction() = unsupported()
        override fun beginTransactionNonExclusive() = unsupported()
        override fun beginTransactionWithListener(transactionListener: android.database.sqlite.SQLiteTransactionListener) = unsupported()
        override fun beginTransactionWithListenerNonExclusive(transactionListener: android.database.sqlite.SQLiteTransactionListener) = unsupported()
        override fun endTransaction() = unsupported()
        override fun setTransactionSuccessful() = unsupported()
        override fun inTransaction(): Boolean = false
        override val isDbLockedByCurrentThread: Boolean get() = false
        override fun yieldIfContendedSafely(): Boolean = false
        override fun yieldIfContendedSafely(sleepAfterYieldDelayMillis: Long): Boolean = false
        override var version: Int = 3
        override val maximumSize: Long get() = 0L
        override fun setMaximumSize(numBytes: Long): Long = 0L
        override var pageSize: Long = 0L
        override fun query(query: String): Cursor = unsupported()
        override fun query(query: String, bindArgs: Array<out Any?>): Cursor = unsupported()
        override fun query(query: SupportSQLiteQuery): Cursor = unsupported()
        override fun query(query: SupportSQLiteQuery, cancellationSignal: CancellationSignal?): Cursor = unsupported()
        override fun insert(table: String, conflictAlgorithm: Int, values: ContentValues): Long = unsupported()
        override fun delete(table: String, whereClause: String?, whereArgs: Array<out Any?>?): Int = unsupported()
        override fun update(table: String, conflictAlgorithm: Int, values: ContentValues, whereClause: String?, whereArgs: Array<out Any?>?): Int = unsupported()
        override val isReadOnly: Boolean get() = false
        override val isOpen: Boolean get() = true
        override fun needUpgrade(newVersion: Int): Boolean = true
        override val path: String? get() = null
        override fun setLocale(locale: Locale) = Unit
        override fun setMaxSqlCacheSize(cacheSize: Int) = Unit
        override fun setForeignKeyConstraintsEnabled(enabled: Boolean) = Unit
        override fun enableWriteAheadLogging(): Boolean = false
        override fun disableWriteAheadLogging() = Unit
        override val isWriteAheadLoggingEnabled: Boolean get() = false
        override val attachedDbs: List<Pair<String, String>>? get() = null
        override val isDatabaseIntegrityOk: Boolean get() = true
        override fun close() = Unit
        private fun unsupported(): Nothing = throw UnsupportedOperationException()
    }
}
