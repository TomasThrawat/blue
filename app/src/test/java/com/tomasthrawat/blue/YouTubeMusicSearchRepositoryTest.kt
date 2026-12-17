package com.tomasthrawat.blue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeMusicSearchRepositoryTest {
    @Test
    fun parsesSongResultAndVideoId() {
        val payload = """{"contents":{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Example track"}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Example artist"}]}}}],"navigationEndpoint":{"watchEndpoint":{"videoId":"video-123"}}}}}"""
        val results = YouTubeMusicSearchRepository.parseSearchResponse(payload)
        assertEquals(1, results.size)
        assertEquals("Example track", results[0].title)
        assertEquals("Example artist", results[0].subtitle)
        assertEquals("Song", results[0].kind)
        assertEquals("video-123", results[0].videoId)
    }

    @Test
    fun parsesBrowseItemsWithoutTreatingThemAsPlayableVideos() {
        val payload = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Example artist"}]},"subtitle":{"runs":[{"text":"Artist"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"UC123","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}}}"""
        val results = YouTubeMusicSearchRepository.parseSearchResponse(payload)
        assertEquals(1, results.size)
        assertEquals("Artist", results[0].kind)
        assertEquals("UC123", results[0].browseId)
        assertNull(results[0].videoId)
    }

    @Test
    fun emptyResponseProducesNoResults() {
        assertEquals(emptyList<YouTubeMusicSearchResult>(), YouTubeMusicSearchRepository.parseSearchResponse("{}"))
    }
}
