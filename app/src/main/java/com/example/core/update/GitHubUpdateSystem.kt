package com.example.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.ai.SafeHttpClientFactory
import com.example.ai.executeCancellable
import com.example.domain.model.ReleaseInfo
import com.example.domain.model.UpdateCheckState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

class GitHubReleaseRepository(
    private val client: OkHttpClient = SafeHttpClientFactory.create(25L)
) {
    private val versionCodeRegex = Regex("(?i)versionCode[^0-9\\r\\n]{1,10}(\\d+)")
    private val repoPattern = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

    fun normalizeOwnerRepo(rawInput: String): String {
        var value = rawInput.trim()
        if (value.isEmpty()) return ""
        value = value
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .removePrefix("github.com/")
            .trim('/')
        val segments = value.split('/').filter { it.isNotBlank() }
        if (segments.size < 2) return value
        val owner = segments[0]
        val repo = segments[1].removeSuffix(".git")
        return "$owner/$repo"
    }

    suspend fun fetchLatestRelease(ownerRepo: String): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        val cleanRepo = normalizeOwnerRepo(ownerRepo)
        if (cleanRepo.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter your GitHub repository (owner/repo or full GitHub URL) above first.")
            )
        }
        if (!repoPattern.matches(cleanRepo)) {
            return@withContext Result.failure(
                IllegalArgumentException("Invalid GitHub repository format. Use owner/repo or https://github.com/owner/repo.")
            )
        }
        runCatching {
            val latestRequest = buildGitHubRequest("https://api.github.com/repos/$cleanRepo/releases/latest")
            client.executeCancellable(latestRequest).use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> return@runCatching parseReleaseJson(body)
                    response.code == 403 -> throw IllegalStateException(
                        "GitHub API rate limit reached (HTTP 403). Wait a few minutes and try again."
                    )
                    response.code != 404 -> throw IllegalStateException(
                        "GitHub Releases returned HTTP ${response.code}."
                    )
                }
            }

            // Fallback: /releases/latest returns 404 when only prereleases exist or no release is marked Latest.
            val listRequest = buildGitHubRequest("https://api.github.com/repos/$cleanRepo/releases?per_page=5")
            client.executeCancellable(listRequest).use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> {
                        val array = JSONArray(body)
                        for (i in 0 until array.length()) {
                            val obj = array.optJSONObject(i) ?: continue
                            if (!obj.optBoolean("draft", false)) {
                                return@runCatching parseReleaseJson(obj.toString())
                            }
                        }
                        throw IllegalStateException(
                            "Repository '$cleanRepo' exists, but has no published GitHub Releases yet."
                        )
                    }
                    response.code == 404 -> throw IllegalStateException(
                        "Repository '$cleanRepo' was not found (HTTP 404). Make sure it is a public repo and check the owner/repo spelling above."
                    )
                    response.code == 403 -> throw IllegalStateException(
                        "GitHub API rate limit reached (HTTP 403). Wait a few minutes and try again."
                    )
                    else -> throw IllegalStateException(
                        "GitHub Releases returned HTTP ${response.code}."
                    )
                }
            }
        }
    }

    private fun buildGitHubRequest(url: String): Request =
        Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "AstraAIAnswer/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

    internal fun parseReleaseJson(rawJson: String): ReleaseInfo {
        val root = JSONObject(rawJson)
        val tagName = root.optString("tag_name").ifBlank { "v1.0.0" }
        val releaseNotes = root.optString("body").ifBlank { "No release notes provided." }
        val htmlUrl = root.optString("html_url")

        val explicitCode = versionCodeRegex.find(releaseNotes)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val parsedCode = explicitCode ?: deriveVersionCodeFromTag(tagName)

        var apkUrl: String? = null
        var apkName: String? = null
        var apkSizeBytes = 0L
        val assets = root.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                val url = asset.optString("browser_download_url")
                if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                    apkName = name
                    apkUrl = url
                    apkSizeBytes = asset.optLong("size", 0L)
                    break
                }
            }
        }

        return ReleaseInfo(
            tagName = tagName,
            versionCode = parsedCode,
            versionName = tagName.removePrefix("v"),
            releaseNotes = releaseNotes,
            htmlUrl = htmlUrl,
            apkDownloadUrl = apkUrl,
            apkFileName = apkName,
            apkSizeBytes = apkSizeBytes
        )
    }

    internal fun deriveVersionCodeFromTag(tag: String): Int {
        val parts = tag.removePrefix("v").split(".").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 10000 + parts[1] * 100 + parts[2]
            2 -> parts[0] * 100 + parts[1]
            1 -> parts[0]
            else -> 1
        }
    }
}

class UpdateChecker(
    private val repository: GitHubReleaseRepository = GitHubReleaseRepository()
) {
    suspend fun checkForUpdates(
        ownerRepo: String,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): UpdateCheckState {
        return repository.fetchLatestRelease(ownerRepo).fold(
            onSuccess = { release ->
                if (release.versionCode > currentVersionCode) {
                    UpdateCheckState.UpdateAvailable(currentVersionName, currentVersionCode, release)
                } else {
                    UpdateCheckState.UpToDate(currentVersionName, currentVersionCode)
                }
            },
            onFailure = { err ->
                UpdateCheckState.Error(err.localizedMessage ?: "Failed to check GitHub Releases.")
            }
        )
    }
}

class ApkDownloader(
    private val client: OkHttpClient = SafeHttpClientFactory.create(60L)
) {
    fun downloadApk(context: Context, release: ReleaseInfo): Flow<Result<DownloadStatus>> = flow {
        val url = release.apkDownloadUrl
        if (url.isNullOrBlank() || !url.startsWith("https://")) {
            emit(Result.failure(IllegalArgumentException("Release does not include a valid HTTPS APK download URL.")))
            return@flow
        }
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeName = (release.apkFileName ?: "astra-${release.versionName}.apk")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val targetFile = File(updatesDir, safeName)

        val request = Request.Builder().url(url).get().build()
        client.executeCancellable(request).use { response ->
            if (!response.isSuccessful) {
                emit(Result.failure(IllegalStateException("Download failed with HTTP ${response.code}")))
                return@flow
            }
            val body = response.body ?: run {
                emit(Result.failure(IllegalStateException("Empty download response.")))
                return@flow
            }
            val totalBytes = body.contentLength().coerceAtLeast(1L)
            var downloaded = 0L
            var lastPercent = -1
            val buffer = ByteArray(8 * 1024)
            body.byteStream().use { input ->
                FileOutputStream(targetFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val percent = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            emit(Result.success(DownloadStatus.Progress(percent)))
                        }
                    }
                }
            }
            emit(Result.success(DownloadStatus.Completed(targetFile.absolutePath)))
        }
    }.flowOn(Dispatchers.IO)

    sealed interface DownloadStatus {
        data class Progress(val percent: Int) : DownloadStatus
        data class Completed(val filePath: String) : DownloadStatus
    }
}

class ApkInstaller {

    data class SignatureVerificationResult(
        val matchesInstalledApp: Boolean,
        val detail: String
    )

    fun verifyApkSigningIdentity(context: Context, apkFilePath: String): SignatureVerificationResult {
        val file = File(apkFilePath)
        if (!file.exists()) {
            return SignatureVerificationResult(false, "Downloaded APK file not found.")
        }
        return runCatching {
            val pm = context.packageManager
            val installedHashes = getInstalledSigningHashes(pm, context.packageName)
            val archiveHashes = getArchiveSigningHashes(pm, apkFilePath)
            if (installedHashes.isEmpty() || archiveHashes.isEmpty()) {
                return SignatureVerificationResult(
                    false,
                    "Could not read APK signing certificate. Open the GitHub Release page to verify manually."
                )
            }
            val matched = installedHashes.any { it in archiveHashes }
            if (matched) {
                SignatureVerificationResult(true, "APK SHA-256 signing identity matches the installed app.")
            } else {
                SignatureVerificationResult(false, "Signing certificate mismatch! Installation blocked for your safety.")
            }
        }.getOrElse { err ->
            SignatureVerificationResult(false, "Signature check error: ${err.localizedMessage}")
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }

    fun createInstallUnknownAppsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun launchSystemInstaller(context: Context, apkFilePath: String): Boolean {
        val file = File(apkFilePath)
        if (!file.exists()) return false
        return runCatching {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openReleasePageInBrowser(context: Context, releaseUrl: String) {
        if (!releaseUrl.startsWith("https://")) return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    @Suppress("DEPRECATION")
    private fun getInstalledSigningHashes(pm: PackageManager, packageName: String): Set<String> {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        }
        return extractCertHashes(info)
    }

    @Suppress("DEPRECATION")
    private fun getArchiveSigningHashes(pm: PackageManager, apkPath: String): Set<String> {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = pm.getPackageArchiveInfo(apkPath, flags) ?: return emptySet()
        return extractCertHashes(info)
    }

    @Suppress("DEPRECATION")
    private fun extractCertHashes(info: android.content.pm.PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo != null) {
                if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
                else signingInfo.signingCertificateHistory
            } else emptyArray()
        } else {
            info.signatures ?: emptyArray()
        }
        return sigs.map { sig ->
            MessageDigest.getInstance("SHA-256")
                .digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
