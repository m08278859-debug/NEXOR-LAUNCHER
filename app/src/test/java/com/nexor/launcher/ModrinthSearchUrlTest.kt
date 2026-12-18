package com.nexor.launcher

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class ModrinthSearchUrlTest {
    @Test
    fun createsVersionAndLoaderFilteredModSearchWithPagination() {
        val url = ModrinthApi.buildSearchUrl(
            query = "Sodium mod",
            gameVersion = "1.20.1",
            loader = "fabric",
            offset = 20
        )
        val encodedFacets = url.substringAfter("facets=").substringBefore("&")
        val facets = JSONArray(URLDecoder.decode(encodedFacets, "UTF-8"))

        assertEquals("project_type:mod", facets.getJSONArray(0).getString(0))
        assertEquals("versions:1.20.1", facets.getJSONArray(1).getString(0))
        assertEquals("categories:fabric", facets.getJSONArray(2).getString(0))
        assertTrue(url.contains("limit=20"))
        assertTrue(url.contains("index=relevance"))
        assertTrue(url.contains("offset=20"))
        assertTrue(URLDecoder.decode(url, "UTF-8").contains("query=Sodium mod"))
    }

    @Test
    fun blankQueryLoadsPopularModsWithoutQueryParameter() {
        val url = ModrinthApi.buildSearchUrl("", "1.20.1", "forge", 0)

        assertTrue(url.contains("index=downloads"))
        assertTrue(url.contains("categories%3Aforge"))
        assertFalse(url.contains("&query="))
    }

    @Test
    fun rejectsInvalidLoaderVersionAndOffset() {
        assertTrue(runCatching {
            ModrinthApi.buildSearchUrl("", "../outside", "fabric", 0)
        }.isFailure)
        assertTrue(runCatching {
            ModrinthApi.buildSearchUrl("", "1.20.1", "unknown", 0)
        }.isFailure)
        assertTrue(runCatching {
            ModrinthApi.buildSearchUrl("", "1.20.1", "fabric", -20)
        }.isFailure)
    }
}
