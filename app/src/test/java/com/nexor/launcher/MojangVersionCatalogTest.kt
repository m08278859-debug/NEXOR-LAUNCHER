package com.nexor.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MojangVersionCatalogTest {
    @Test
    fun parsesVersionManifestAndKeepsOnlyValidSha1Values() {
        val versions = MojangVersionCatalog.parseManifest(
            """
            {
              "versions": [
                {
                  "id": "1.20.1",
                  "type": "release",
                  "url": "https://example.invalid/1.20.1.json",
                  "time": "2023-06-12T13:00:00+00:00",
                  "releaseTime": "2023-06-12T13:00:00+00:00",
                  "sha1": "ABCDEF0123456789ABCDEF0123456789ABCDEF01"
                },
                {
                  "id": "b1.7.3",
                  "type": "old_beta",
                  "url": "https://example.invalid/b1.7.3.json",
                  "releaseTime": "2011-07-08T00:00:00+00:00",
                  "sha1": "not-a-sha1"
                },
                {
                  "id": "rd-132211",
                  "type": "old_alpha",
                  "url": "https://example.invalid/rd-132211.json",
                  "releaseTime": "2009-05-13T00:00:00+00:00"
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(3, versions.size)
        assertEquals("1.20.1", versions[0].id)
        assertEquals("release", versions[0].type)
        assertEquals("abcdef0123456789abcdef0123456789abcdef01", versions[0].sha1)
        assertEquals("old_beta", versions[1].type)
        assertNull(versions[1].sha1)
        assertEquals("old_alpha", versions[2].type)
        assertNull(versions[2].sha1)
        assertTrue(versions.all { it.url.startsWith("https://") })
    }
    
    @Test
    fun filtersEveryEraAndCanBrowseFromOldestToNewest() {
        val versions = listOf(
            MinecraftVersion("26.4.1", "release", "https://example.invalid/new.json", "2026-12-17T00:00:00Z"),
            MinecraftVersion("b1.0", "old_beta", "https://example.invalid/beta.json", "2010-12-19T00:00:00Z"),
            MinecraftVersion("rd-132211", "old_alpha", "https://example.invalid/rd.json", "2009-05-13T00:00:00Z"),
            MinecraftVersion("24w01a", "snapshot", "https://example.invalid/snapshot.json", "2024-01-03T00:00:00Z"),
            MinecraftVersion("a1.0.4", "old_alpha", "https://example.invalid/alpha.json", "2010-07-08T00:00:00Z")
        )

        val oldestAlpha = MojangVersionCatalog.filterVersions(
            versions = versions,
            query = "",
            typeFilter = "old_alpha",
            oldestFirst = true
        )
        assertEquals(listOf("rd-132211", "a1.0.4"), oldestAlpha.map { it.id })

        val newestFirst = MojangVersionCatalog.filterVersions(
            versions = versions,
            query = "",
            typeFilter = "all",
            oldestFirst = false
        )
        assertEquals("26.4.1", newestFirst.first().id)
        assertEquals("rd-132211", newestFirst.last().id)

        val search = MojangVersionCatalog.filterVersions(versions, "rd-", "all", true)
        assertEquals(listOf("rd-132211"), search.map { it.id })
    }
}
