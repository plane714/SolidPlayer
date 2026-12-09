package com.solidplayer.core.data.repository

import com.solidplayer.core.data.network.dto.MatchResultV2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MatchCandidateCacheTest {

    @Test
    fun `存取删与空列表清理行为正确`() {
        val cache = MatchCandidateCache()
        val items = listOf(
            MatchResultV2(episodeId = 1001L, animeTitle = "A", episodeTitle = "EP 1"),
            MatchResultV2(episodeId = 1002L, animeTitle = "B", episodeTitle = "EP 1"),
        )

        cache.put(42L, items)
        assertEquals(items, cache.get(42L))

        // 放入空列表等于移除
        cache.put(42L, emptyList())
        assertNull(cache.get(42L))

        cache.put(42L, items)
        cache.remove(42L)
        assertNull(cache.get(42L))
    }
}
