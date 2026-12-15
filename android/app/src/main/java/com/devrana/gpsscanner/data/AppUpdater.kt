package com.devrana.gpsscanner.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.devrana.gpsscanner.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val apkUrl: String,
    val releaseNotes: String,
    val isNewer: Boolean
)

/**
 * Checks GitHub Releases for `vtsim-build-*` releases (branch-isolated from VT Utility)
 * and launches Android's package installer.
 */
object AppUpdater {
    private const val RELEASES_LIST_API =
        "https://api.github.com/repos/devrana778410-arch/Gps-Scanner/releases?per_page=20"
    private const val TAG_PREFIX = "vtsim-build-"

    suspend fun checkLatestRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(RELEASES_LIST_API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "VandeTrackAIS140-Android")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("GitHub API returned HTTP $code")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val releases = JSONArray(body)
                var chosen: org.json.JSONObject? = null
                for (i in 0 until releases.length()) {
                    val rel = releases.getJSONObject(i)
                    if (rel.optBoolean("draft", false)) continue
                    val relTag = rel.optString("tag_name", "")
                    if (relTag.startsWith(TAG_PREFIX, ignoreCase = true)) {
                        chosen = rel
                        break
                    }
                }
                val json = chosen ?: error("No VandeTrack AIS-140 release found yet")
                val tag = json.optString("tag_name", "v0.0.0")
                val notes = json.optString("body", "").ifBlank { "New update available" }
                val assets = json.optJSONArray("assets")
                var apkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "")
                            break
                        }
                    }
                }
                if (apkUrl.isEmpty()) {
                    error("No APK asset attached to release $tag")
                }
                val isNewer = isRemoteNewer(tag, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                ReleaseInfo(tagName = tag, apkUrl = apkUrl, releaseNotes = notes, isNewer = isNewer)
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        onProgress: (Float) -> Unit
    ): Result<Intent> = withContext(Dispatchers.IO) {
        runCatching {
            val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updateDir, "VandeTrackAIS140-update.apk")
            val tmpFile = File(updateDir, "VandeTrackAIS140-update.apk.tmp")

            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 20000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "VandeTrackAIS140-Android")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("Download failed with HTTP $code")
                }
                val total = conn.contentLengthLong.coerceAtLeast(1L)
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                conn.inputStream.use { input ->
                    tmpFile.outputStream().use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
                if (tmpFile.length() < 100_000L) {
                    error("Downloaded file is too small to be a valid APK")
                }
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }

                val apkUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    outFile
                )
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun unknownSourcesIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    internal fun isRemoteNewer(remoteTag: String, currentName: String, currentCode: Int): Boolean {
        val buildMatch = Regex("""build-(\d+)""", RegexOption.IGNORE_CASE).find(remoteTag)
        if (buildMatch != null) {
            val remoteBuild = buildMatch.groupValues[1].toIntOrNull() ?: 0
            return remoteBuild > currentCode
        }
        val remoteParts = remoteTag.trimStart('v', 'V').split('.').mapNotNull { it.toIntOrNull() }
        val localParts = currentName.trimStart('v', 'V').split('.').mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }
}
