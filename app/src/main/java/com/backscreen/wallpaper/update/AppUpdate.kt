package com.backscreen.wallpaper.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

class UpdateFileProvider : FileProvider()

internal data class UpdateRelease(
    val version: String,
    val notes: String,
    val bytes: Long,
    val sha256: String,
    val apkUrl: URI,
)

internal object AppUpdate {
    private const val REPOSITORY = "luojisama/mi-back-screen"
    const val RELEASES = "https://github.com/$REPOSITORY/releases"
    private const val MANIFEST = "$RELEASES/latest/download/update.json"
    private const val LATEST = "https://api.github.com/repos/$REPOSITORY/releases/latest"
    private const val MAX_METADATA = 256 * 1024
    private const val MAX_APK = 100L * 1024 * 1024
    private val tagPattern = Regex("v?(\\d{1,5})\\.(\\d{1,5})-zh\\.(\\d{1,5})")
    private val digestPattern = Regex("sha256:[a-f0-9]{64}")
    private val hosts = setOf("github.com", "api.github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

    fun installed(context: Context): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))

    fun check(installed: String): UpdateRelease? {
        val metadata = try {
            readRelease(MANIFEST, "application/json")
        } catch (error: IOException) {
            if (Thread.currentThread().isInterrupted) throw error
            readRelease(LATEST, "application/vnd.github+json")
        }
        return parse(metadata, installed)
    }

    private fun readRelease(url: String, mime: String): JSONObject = request(URI(url), mime) {
        val bytes = it.readNBytes(MAX_METADATA + 1)
        if (bytes.size > MAX_METADATA) throw IOException("Oversized release metadata")
        JSONObject(bytes.toString(Charsets.UTF_8))
    }

    internal fun parse(json: JSONObject, installed: String): UpdateRelease? {
        if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
        val tag = json.getString("tag_name")
        if (!isNewer(tag, installed)) return null
        val version = tag.removePrefix("v")
        val name = "MiBackScreen-$version.apk"
        val source = "$RELEASES/download/$tag/$name"
        val assets = json.getJSONArray("assets")
        for (index in 0 until assets.length()) {
            val asset = assets.getJSONObject(index)
            if (asset.optString("name") != name || asset.optString("state") != "uploaded") continue
            val bytes = asset.optLong("size")
            val digest = asset.optString("digest")
            if (bytes !in 1..MAX_APK || !digestPattern.matches(digest) ||
                asset.optString("browser_download_url") != source) continue
            return UpdateRelease(version, json.optString("body").trim().take(3500), bytes, digest.substringAfter(':'), URI(source))
        }
        throw IOException("No verified APK for this release")
    }

    private fun isNewer(tag: String, installed: String): Boolean {
        val candidate = tagPattern.matchEntire(tag)?.groupValues?.drop(1)?.map(String::toInt) ?: return false
        val current = tagPattern.matchEntire(installed)?.groupValues?.drop(1)?.map(String::toInt) ?: return false
        return candidate.zip(current).firstOrNull { (a, b) -> a != b }?.let { (a, b) -> a > b } == true
    }

    fun download(context: Context, release: UpdateRelease, progress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apk = File(dir, "MiBackScreen-${release.version}.apk")
        if (apk.isFile) {
            val valid = runCatching {
                if (apk.length() != release.bytes || apk.inputStream().buffered().use(::sha256) != release.sha256) {
                    throw IOException("Cached APK checksum mismatch")
                }
                verify(context, apk, release)
            }.isSuccess
            if (valid) return apk
            apk.delete()
        }
        val temp = File.createTempFile("apk-", ".part.apk", dir)
        try {
            val digest = request(release.apkUrl, "application/octet-stream") { stream ->
                val sha = MessageDigest.getInstance("SHA-256")
                var total = 0L
                var reported = -1
                temp.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkInterrupted()
                        val count = stream.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > release.bytes) throw IOException("APK exceeded its declared size")
                        output.write(buffer, 0, count)
                        sha.update(buffer, 0, count)
                        val percent = (total * 100 / release.bytes).toInt()
                        if (percent > reported) {
                            progress(percent)
                            reported = percent
                        }
                    }
                }
                if (total != release.bytes) throw IOException("Incomplete APK")
                sha.digest().hex()
            }
            if (digest != release.sha256) throw IOException("APK checksum mismatch")
            verify(context, temp, release)
            checkInterrupted()
            Files.move(temp.toPath(), apk.toPath(), StandardCopyOption.REPLACE_EXISTING)
            dir.listFiles()?.filter { it != apk && it.name.startsWith("MiBackScreen-") }?.forEach { it.delete() }
            return apk
        } finally {
            temp.delete()
        }
    }

    internal fun verify(context: Context, apk: File, release: UpdateRelease) {
        val current = installed(context)
        val candidate = context.packageManager.getPackageArchiveInfo(
            apk.absolutePath, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        ) ?: throw IOException("Invalid APK")
        val signers = current.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        if (candidate.packageName != context.packageName || candidate.longVersionCode <= current.longVersionCode ||
            candidate.versionName != release.version || signers.isEmpty() ||
            signers != candidate.signingInfo?.apkContentsSigners?.toSet()
        ) throw IOException("Unexpected application, version, or signing certificate")
    }

    private fun sha256(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            checkInterrupted()
            val count = stream.read(buffer)
            if (count < 0) return digest.digest().hex()
            digest.update(buffer, 0, count)
        }
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw IOException("Update cancelled")
    }

    private fun <T> request(initial: URI, mime: String, consume: (InputStream) -> T): T {
        var url = initial
        repeat(5) {
            checkInterrupted()
            if (url.scheme != "https" || url.host !in hosts || url.userInfo != null ||
                (url.port != -1 && url.port != 443)
            ) throw IOException("Unexpected update host")
            val connection = url.toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept", mime)
                connection.setRequestProperty("User-Agent", "MiBackScreen-Android")
                when (val status = connection.responseCode) {
                    200 -> return connection.inputStream.buffered().use(consume)
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: throw IOException("Missing redirect")
                        url = url.resolve(location)
                    }
                    else -> throw IOException("HTTP $status")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }
}
