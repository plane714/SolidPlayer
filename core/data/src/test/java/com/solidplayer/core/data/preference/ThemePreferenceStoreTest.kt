package com.solidplayer.core.data.preference

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 外观偏好存储单测。
 *
 * 与 [DanmakuPreferenceStoreTest] 同一条理由：这里的 bug 不崩不报错 ——
 * 写进去的模式如果没落盘，用户选完「深色」重启后还是「跟随系统」，界面却已经按深色画过一次。
 * 只有「写完之后再读出来断言」才能拦住它。
 *
 * 存储用真实的 DataStore（临时文件 + okio 实现，纯 JVM），不 mock 掉 `edit`。
 *
 * ### 为什么每个实例只写一次
 * DataStore 1.2.1 的 `atomicMoveTo` 先看 `Build.VERSION.SDK_INT`：≥26 走 `Os.rename`，
 * 否则退化成 `java.io.File.renameTo`。JVM 单测里这个值是 0 → 走后者，而 Windows 上
 * `renameTo` **目标已存在时返回 false**（真机 API ≥26 不受影响）。于是同一个实例的第二次写
 * 会以「Unable to rename …」失败。需要多次写的用例请用 [newStore] 各开一个实例。
 */
class ThemePreferenceStoreTest {

    private val scopes = mutableListOf<CoroutineScope>()
    private val files = mutableListOf<File>()
    private lateinit var store: ThemePreferenceStore

    @Before
    fun setUp() {
        store = newStore()
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        files.forEach { it.delete() }
    }

    /** 一个全新的 DataStore 实例（独立的临时文件 + 作用域）。 */
    private fun newStore(): ThemePreferenceStore {
        val file = File(
            File(System.getProperty("java.io.tmpdir") ?: "."),
            "theme-prefs-${System.nanoTime()}.preferences_pb",
        )
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        files += file
        scopes += scope
        return ThemePreferenceStore(
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }),
            scope,
        )
    }

    private fun read(from: ThemePreferenceStore = store): ThemePreferences =
        runBlocking { from.preferences.first() }

    @Test
    fun `老版本没有这两个 key 时读出来是默认值`() {
        // 升级路径：没有 theme_mode / theme_dynamic_color 的老用户必须是「跟随系统 + 动态取色开」
        val prefs = read()
        assertEquals(ThemeMode.FOLLOW_SYSTEM, prefs.mode)
        assertTrue(prefs.dynamicColor)
    }

    @Test
    fun `setMode 把新值真正写进 DataStore`() {
        runBlocking { store.setMode(ThemeMode.DARK) }
        assertEquals(ThemeMode.DARK, read().mode)
    }

    @Test
    fun `setDynamicColor 把新值真正写进 DataStore`() {
        runBlocking { store.setDynamicColor(false) }
        assertFalse(read().dynamicColor)
    }

    @Test
    fun `写模式不碰动态取色`() {
        runBlocking { store.setMode(ThemeMode.LIGHT) }
        val prefs = read()
        assertEquals(ThemeMode.LIGHT, prefs.mode)
        assertTrue(prefs.dynamicColor)
    }

    @Test
    fun `写动态取色不碰模式`() {
        runBlocking { store.setDynamicColor(false) }
        val prefs = read()
        assertEquals(ThemeMode.FOLLOW_SYSTEM, prefs.mode)
        assertFalse(prefs.dynamicColor)
    }

    @Test
    fun `三种模式都能原样读回`() {
        ThemeMode.entries.forEach { mode ->
            val fresh = newStore()
            runBlocking { fresh.setMode(mode) }
            assertEquals(mode, read(fresh).mode)
        }
    }

    @Test
    fun `fromTag 遇到未知 tag 时回落到跟随系统`() {
        // 脏数据 / 以后改了 tag 命名，老数据都不能让界面崩或落到一个不存在的模式上
        assertEquals(ThemeMode.FOLLOW_SYSTEM, ThemeMode.fromTag(null))
        assertEquals(ThemeMode.FOLLOW_SYSTEM, ThemeMode.fromTag(""))
        assertEquals(ThemeMode.FOLLOW_SYSTEM, ThemeMode.fromTag("neon"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromTag(" light "))
    }
}
