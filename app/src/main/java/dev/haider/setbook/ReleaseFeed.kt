package dev.haider.setbook

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val repo = "haider-9/kivo"
private const val latest = "https://api.github.com/repos/$repo/releases/latest"
private const val maxApk = 128L * 1024 * 1024
private val versionPattern = Regex("""(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})""")
internal class UpdateError(message: String) : IOException(message)
internal data class Release(val version: String, val url: String, val size: Long, val digest: String?)

internal fun newerVersion(candidate: String, installed: String): Boolean {
    if (!versionPattern.matches(candidate) || !versionPattern.matches(installed)) return false
    return candidate.split('.').zip(installed.split('.')).firstOrNull { it.first != it.second }
        ?.let { (a, b) -> a.toInt() > b.toInt() } ?: false
}

internal fun latestApk(data: JSONObject, installed: String): Release? {
    if (data.getBoolean("draft") || data.getBoolean("prerelease")) return null
    val tag = data.getString("tag_name")
    val version = tag.removePrefix("v")
    if (!versionPattern.matches(version)) throw UpdateError("Expected a release tag like v0.3.1.")
    if (!newerVersion(version, installed)) return null
    val assets = data.getJSONArray("assets")
    val names = listOf("Kivo-$version.apk", "Kivo-v$version.apk", "Kivo.apk", "app-release.apk")
    val files = (0 until assets.length()).map { assets.getJSONObject(it) }
        .filter { it.optString("state") == "uploaded" }
    val apk = names.firstNotNullOfOrNull { name ->
        files.singleOrNull { it.optString("name").equals(name, ignoreCase = true) }
    } ?: throw UpdateError("Release $tag needs a signed Kivo-$version.apk attachment.")
    val size = apk.getLong("size")
    val url = apk.getString("browser_download_url")
    val digest = if (apk.isNull("digest")) null else apk.getString("digest")
    if (size !in 1..maxApk || url != "https://github.com/$repo/releases/download/$tag/${apk.getString("name")}" ||
        digest != null && !Regex("sha256:[a-f0-9]{64}").matches(digest))
        throw UpdateError("Unexpected release attachment. Check the GitHub release.")
    return Release(version, url, size, digest)
}

internal fun trustedDownload(url: URL) = url.protocol == "https" && url.userInfo == null &&
    url.port in listOf(-1, 443) && url.host in setOf("github.com", "release-assets.githubusercontent.com",
        "objects.githubusercontent.com", "github-releases.githubusercontent.com")

// Follow only GitHub release redirects. Never send a token, profile or journal data.
private suspend fun transfer(source: String, limit: Long, out: OutputStream): Long {
    var url = URL(source)
    repeat(5) {
        currentCoroutineContext().ensureActive()
        if (source != latest && !trustedDownload(url)) throw UpdateError("Untrusted APK download address.")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12000
            connection.readTimeout = 20000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "Kivo-Android")
            connection.setRequestProperty("Accept-Encoding", "identity")
            when (connection.responseCode) {
                200 -> Unit
                301, 302, 303, 307, 308 -> {
                    if (source == latest) throw UpdateError("Check the GitHub repository address.")
                    url = URL(url, connection.getHeaderField("Location") ?: throw IOException())
                    return@repeat
                }
                404 -> throw UpdateError("No public Kivo release or APK found on GitHub.")
                403, 429 -> throw UpdateError("GitHub refused the request. Try again later.")
                else -> throw IOException()
            }
            if (connection.contentLengthLong > limit) throw IOException()
            return connection.inputStream.use { input ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val length = input.read(buffer)
                    if (length < 0) break
                    total += length
                    if (total > limit) throw IOException()
                    out.write(buffer, 0, length)
                }
                total
            }
        } finally {
            connection.disconnect()
        }
    }
    throw IOException()
}

internal suspend fun readRelease(installed: String): Release? {
    val data = ByteArrayOutputStream()
    transfer(latest, 2L * 1024 * 1024, data)
    return latestApk(JSONObject(data.toString("UTF-8")), installed)
}

internal suspend fun Release.download(file: File) {
    val sha = MessageDigest.getInstance("SHA-256")
    val count = java.security.DigestOutputStream(file.outputStream().buffered(), sha).use {
        transfer(url, size, it)
    }
    val actual = "sha256:" + sha.digest().joinToString("") { "%02x".format(it) }
    if (count != size || digest != null && actual != digest)
        throw UpdateError("The download was incomplete or damaged. Check again.")
}

internal fun verifyIdentity(
    packageName: String?, installedPackage: String, version: String?, release: String,
    code: Long, installedCode: Long, signers: Set<String>, installedSigners: Set<String>
) {
    if (packageName != installedPackage || version != release)
        throw UpdateError("The APK does not match this app or release tag.")
    if (code <= installedCode) throw UpdateError("This release needs a higher Android versionCode.")
    if (signers.isEmpty() || signers != installedSigners)
        throw UpdateError("The APK was signed with a different key. Your installation is unchanged.")
}
