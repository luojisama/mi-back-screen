package com.backscreen.wallpaper.update

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, manifest = Config.NONE)
class AppUpdateTest {
    private val digest = "0123456789abcdef".repeat(4)
    private val link = "${AppUpdate.RELEASES}/download/v2.1-zh.15/MiBackScreen-2.1-zh.15.apk"

    private fun release(assetUrl: String = link, checksum: String = "sha256:$digest") = JSONObject()
        .put("tag_name", "v2.1-zh.15")
        .put("body", "Release notes")
        .put("assets", JSONArray()
            .put(JSONObject().put("name", "unrelated.apk"))
            .put(JSONObject().put("name", "MiBackScreen-2.1-zh.15.apk")
                .put("state", "uploaded").put("size", 13370L).put("digest", checksum)
                .put("browser_download_url", assetUrl)))

    @Test
    fun locatesTheSingleSignedDistributionAssetAndComparesNumericVersions() {
        val found = AppUpdate.parse(release(), "2.1-zh.9")!!
        assertEquals("2.1-zh.15", found.version)
        assertEquals(digest, found.sha256)
        assertEquals(link, found.apkUrl.toString())
        assertEquals(13370L, found.bytes)
        assertNull(AppUpdate.parse(release(), "2.1-zh.15"))
        assertNull(AppUpdate.parse(release(), "2.1-zh.20"))
        assertNull(AppUpdate.parse(release(), "2.2-zh.1"))
    }

    @Test
    fun rejectsUntrustedLocationsAndMissingDigests() {
        assertThrows(IOException::class.java) { AppUpdate.parse(release("https://example.com/update.apk"), "2.1-zh.14") }
        assertThrows(IOException::class.java) { AppUpdate.parse(release(checksum = ""), "2.1-zh.14") }
        assertNull(AppUpdate.parse(release().put("prerelease", true), "2.1-zh.14"))
        assertNull(AppUpdate.parse(release().put("draft", true), "2.1-zh.14"))
    }
}
