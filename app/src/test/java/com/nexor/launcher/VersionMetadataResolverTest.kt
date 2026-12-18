package com.nexor.launcher

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionMetadataResolverTest {
    @Test
    fun childLibrariesOverrideParentCoordinatesWithoutLosingStableOrder() {
        val parent = JSONObject(
            """
            {
              "type":"release",
              "libraries":[
                {"name":"org.example:shared:1.0","url":"https://repo.example/","marker":"parent"},
                {"name":"org.example:parent-only:1.0"}
              ]
            }
            """.trimIndent()
        )
        val child = JSONObject(
            """
            {
              "type":"snapshot",
              "libraries":[
                {"name":"org.example:shared:1.0","url":"https://mirror.example/","marker":"child"},
                {"name":"org.example:child-only:1.0"}
              ]
            }
            """.trimIndent()
        )

        val merged = VersionMetadataResolver.mergeLauncherProfile(parent, child)
        val libraries = merged.getJSONArray("libraries")

        assertEquals("snapshot", merged.getString("type"))
        assertEquals(3, libraries.length())
        assertEquals("org.example:shared:1.0", libraries.getJSONObject(0).getString("name"))
        assertEquals("child", libraries.getJSONObject(0).getString("marker"))
        assertEquals("https://mirror.example/", libraries.getJSONObject(0).getString("url"))
        assertEquals("org.example:parent-only:1.0", libraries.getJSONObject(1).getString("name"))
        assertEquals("org.example:child-only:1.0", libraries.getJSONObject(2).getString("name"))
    }

    @Test
    fun inheritedJvmAndGameArgumentsAreConcatenatedParentFirst() {
        val parent = JSONObject(
            """
            {
              "arguments":{
                "jvm":["-Xmx2G","-Dparent=true"],
                "game":["--username","Player"]
              }
            }
            """.trimIndent()
        )
        val child = JSONObject(
            """
            {
              "arguments":{
                "jvm":["-Dchild=true"],
                "game":["--version","custom-profile"]
              }
            }
            """.trimIndent()
        )

        val merged = VersionMetadataResolver.mergeLauncherProfile(parent, child)
        val arguments = merged.getJSONObject("arguments")

        assertEquals(
            listOf("-Xmx2G", "-Dparent=true", "-Dchild=true"),
            arguments.getJSONArray("jvm").toStringList()
        )
        assertEquals(
            listOf("--username", "Player", "--version", "custom-profile"),
            arguments.getJSONArray("game").toStringList()
        )
    }

    @Test
    fun mergesNestedDownloadMetadataWithoutDiscardingParentEntries() {
        val parent = JSONObject(
            """
            {
              "downloads":{
                "client":{"url":"https://example.invalid/client.jar"},
                "server":{"url":"https://example.invalid/server.jar"}
              }
            }
            """.trimIndent()
        )
        val child = JSONObject(
            """
            {
              "downloads":{
                "client":{"url":"https://example.invalid/child-client.jar","sha1":"abc"}
              }
            }
            """.trimIndent()
        )

        val merged = VersionMetadataResolver.mergeLauncherProfile(parent, child)
        val downloads = merged.getJSONObject("downloads")

        assertEquals("https://example.invalid/child-client.jar", downloads.getJSONObject("client").getString("url"))
        assertEquals("abc", downloads.getJSONObject("client").getString("sha1"))
        assertNotNull(downloads.optJSONObject("server"))
        assertEquals("https://example.invalid/server.jar", downloads.getJSONObject("server").getString("url"))
    }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { getString(it) }
}
