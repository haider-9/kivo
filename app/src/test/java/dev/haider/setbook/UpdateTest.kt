package dev.haider.setbook

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.URL
import java.time.LocalDate

class UpdateTest {
    private val tag = "v0.10.0"
    private val filename = "Kivo-0.10.0.apk"
    private fun asset(name: String = filename) = JSONObject()
        .put("name", name).put("state", "uploaded").put("size", 5000)
        .put("browser_download_url", "https://github.com/haider-9/kivo/releases/download/$tag/$name")
    private fun release(apk: JSONObject = asset()) = JSONObject().put("tag_name", tag)
        .put("draft", false).put("prerelease", false)
        .put("assets", JSONArray().put(asset("app-release-unsigned.apk")).put(apk))

    @Test fun usesStableNewVersionsAndIgnoresOtherAssets() {
        val current = "0.3.0"
        assertTrue(newerVersion("0.10.0", current))
        assertTrue(newerVersion("1.0.0", "0.99.99"))
        assertFalse(newerVersion("0.10.0-beta", current))
        assertFalse(newerVersion("0.2.99", current))
        assertNull(latestApk(release(), "0.10.0"))
        assertNull(latestApk(release().put("draft", true), current))
        assertNull(latestApk(release().put("prerelease", true), current))
        assertEquals("0.10.0", latestApk(release(), current)?.version)
        assertEquals(latestApk(release(), current)?.url, asset().getString("browser_download_url"))
    }

    @Test fun rejectsMissingOversizedOrRedirectedApks() {
        for (bad in listOf(asset("app-debug.apk"), asset().put("size", 0), asset().put("size", Long.MAX_VALUE),
            asset().put("digest", "wrong"), asset().put("state", "starter"),
            asset().put("browser_download_url", "https://github.com/other/app/releases/download/$tag/$filename"))) {
            assertThrows(UpdateError::class.java) { latestApk(release(bad), "0.3.0") }
        }
        assertTrue(trustedDownload(URL("https://release-assets.githubusercontent.com/path?foo=bar")))
        assertFalse(trustedDownload(URL("http://github.com/file")))
        assertFalse(trustedDownload(URL("https://github.com.example.com/file")))
        assertFalse(trustedDownload(URL("https://other@github.com/file")))
    }

    @Test fun onlyNewBuildsOfSameAppAndSignerAreEligible() {
        fun verify(pkg: String = "kivo", version: String = "0.10.0", code: Long = 5, keys: Set<String> = setOf("key")) =
            verifyIdentity(pkg, "kivo", version, "0.10.0", code, 4, keys, setOf("key"))
        verify()
        assertThrows(UpdateError::class.java) { verify(pkg = "other") }
        assertThrows(UpdateError::class.java) { verify(version = "0.3.0") }
        assertThrows(UpdateError::class.java) { verify(code = 4) }
        assertThrows(UpdateError::class.java) { verify(keys = emptySet()) }
        assertThrows(UpdateError::class.java) { verify(keys = setOf("other")) }
    }

    @Test fun waitsForJournalAndWorkouts() {
        val day = LocalDate.of(2026, 6, 8)
        val book = Book(dates = mapOf(day to routine("Lift", "Squat")))
        assertTrue(canReplaceApp(book, false, false))
        assertFalse(canReplaceApp(null, false, false))
        assertFalse(canReplaceApp(book, true, false))
        assertFalse(canReplaceApp(book, false, true))
        assertFalse(canReplaceApp(book.begin(day, 100L), false, false))
        val run = RunAttempt(recipe = RunPlanGenerator.custom(60, 30, 30, 0, 2, 60), startedAt = 100L, localDate = day)
        for (state in listOf(RunStatus.ACTIVE, RunStatus.PAUSED)) {
            val running = RunData(attempts = listOf(run.copy(status = state)))
            assertFalse(canReplaceApp(book.copy(running = running), false, false))
        }
    }
}
