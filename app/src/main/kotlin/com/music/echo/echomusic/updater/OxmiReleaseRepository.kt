package echo.music.iad1tya.echomusic.updater

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.regex.Pattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Release source for Oxmi Music. This client deliberately makes unauthenticated HTTPS requests. */
object OxmiReleaseRepository {
  const val REPOSITORY = "ffyy759/Echo-Music"
  const val RELEASES_API = "https://api.github.com/repos/$REPOSITORY/releases"
  const val LATEST_RELEASE_API = "$RELEASES_API/latest"
  const val LATEST_RELEASE_PAGE = "https://github.com/$REPOSITORY/releases/latest"
  const val APPLICATION_ID = "com.oxmi.music"
  const val UPDATE_METADATA_ASSET = "oxmi-update.json"

  private const val MAX_METADATA_BYTES = 64 * 1024
  private const val MAX_API_RESPONSE_BYTES = 2 * 1024 * 1024
  private const val MAX_APK_BYTES = 500L * 1024L * 1024L
  private val semver = Pattern.compile("^[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][0-9A-Za-z.-]+)?$")
  private val sha256Pattern = Pattern.compile("^[0-9a-fA-F]{64}$")

  data class Release(
    val versionName: String,
    val versionCode: Int,
    val applicationId: String,
    val apkAssetName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val sha256: String,
    val releaseNotes: String,
    val publishedAt: String,
    val releasePageUrl: String,
  )

  data class PublishedRelease(
    val tagName: String,
    val title: String,
    val publishedAt: String,
    val releaseNotes: String,
  )

  suspend fun fetchLatestRelease(): Release = withContext(Dispatchers.IO) {
    fetchLatestReleaseBlocking()
  }

  suspend fun fetchPublishedReleases(): List<PublishedRelease> = withContext(Dispatchers.IO) {
    val releases = requestJsonArray("$RELEASES_API?per_page=30", MAX_API_RESPONSE_BYTES)
    buildList {
      for (index in 0 until releases.length()) {
        val item = releases.optJSONObject(index) ?: continue
        if (item.optBoolean("draft", false) || item.optBoolean("prerelease", false)) continue
        val tag = item.optString("tag_name").takeIf(String::isNotBlank) ?: continue
        val publishedAt = item.optString("published_at")
        add(
          PublishedRelease(
            tagName = tag,
            title = item.optString("name").takeIf(String::isNotBlank) ?: tag,
            publishedAt = publishedAt,
            releaseNotes = item.optString("body"),
          )
        )
      }
    }
  }

  suspend fun fetchReleaseNotes(tagName: String): PublishedRelease? = withContext(Dispatchers.IO) {
    require(tagName.matches(Regex("[A-Za-z0-9._+-]{1,80}"))) { "Invalid release tag" }
    val release = requestJsonObject("$RELEASES_API/tags/$tagName", MAX_API_RESPONSE_BYTES)
    if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) return@withContext null
    PublishedRelease(
      tagName = release.optString("tag_name", tagName),
      title = release.optString("name").takeIf(String::isNotBlank) ?: tagName,
      publishedAt = release.optString("published_at"),
      releaseNotes = release.optString("body"),
    )
  }

  fun isNewerVersionCode(remoteVersionCode: Int, installedVersionCode: Int): Boolean =
    remoteVersionCode > installedVersionCode

  private fun fetchLatestReleaseBlocking(): Release {
    val release = requestJsonObject(LATEST_RELEASE_API, MAX_API_RESPONSE_BYTES)
    if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) {
      throw IOException("GitHub did not return a published stable release")
    }

    val tagName = release.optString("tag_name").takeIf(String::isNotBlank)
      ?: throw IOException("Latest release has no tag")
    val publishedAt = release.optString("published_at")
    val releasePageUrl = release.optString("html_url").takeIf(::isOfficialReleasePage)
      ?: throw IOException("Latest release URL is not from the official Oxmi repository")

    val assets = release.optJSONArray("assets") ?: throw IOException("Latest release has no assets")
    val metadataAsset = (0 until assets.length())
      .mapNotNull(assets::optJSONObject)
      .firstOrNull { it.optString("name") == UPDATE_METADATA_ASSET }
      ?: throw IOException("Latest release is missing $UPDATE_METADATA_ASSET")

    val metadataUrl = metadataAsset.optString("browser_download_url")
    if (!isOfficialReleaseAssetUrl(metadataUrl)) {
      throw IOException("Release metadata asset URL is not from the official Oxmi repository")
    }
    val metadata = JSONObject(requestText(metadataUrl, "application/json", MAX_METADATA_BYTES))

    val versionName = metadata.optString("versionName").trim()
    if (!semver.matcher(versionName).matches()) {
      throw IOException("Release metadata contains an invalid semantic version")
    }
    if (normalizeTag(tagName) != versionName) {
      throw IOException("Release tag and versionName do not match")
    }

    val versionCode = metadata.optInt("versionCode", -1)
    if (versionCode <= 0) throw IOException("Release metadata contains an invalid versionCode")

    val applicationId = metadata.optString("applicationId")
    if (applicationId != APPLICATION_ID) {
      throw IOException("Release metadata is not for $APPLICATION_ID")
    }

    val apkAssetName = metadata.optString("apkAsset").trim()
    if (
      apkAssetName.isBlank() || apkAssetName != apkAssetName.substringAfterLast('/') ||
        !apkAssetName.endsWith(".apk", ignoreCase = true) ||
        apkAssetName.contains("debug", ignoreCase = true)
    ) {
      throw IOException("Release metadata contains an invalid APK asset name")
    }

    val apkAsset = (0 until assets.length())
      .mapNotNull(assets::optJSONObject)
      .firstOrNull { it.optString("name") == apkAssetName }
      ?: throw IOException("Latest release is missing the declared APK asset")
    val apkUrl = apkAsset.optString("browser_download_url")
    if (!isOfficialReleaseAssetUrl(apkUrl)) {
      throw IOException("APK URL is not from the official Oxmi repository")
    }

    val apkSizeBytes = apkAsset.optLong("size", -1L)
    if (apkSizeBytes <= 0 || apkSizeBytes > MAX_APK_BYTES) {
      throw IOException("APK asset has an invalid or unsupported size")
    }

    val sha256 = metadata.optString("sha256").lowercase(Locale.ROOT)
    if (!sha256Pattern.matcher(sha256).matches()) {
      throw IOException("Release metadata contains an invalid SHA-256 checksum")
    }

    return Release(
      versionName = versionName,
      versionCode = versionCode,
      applicationId = applicationId,
      apkAssetName = apkAssetName,
      apkUrl = apkUrl,
      apkSizeBytes = apkSizeBytes,
      sha256 = sha256,
      releaseNotes = release.optString("body"),
      publishedAt = publishedAt,
      releasePageUrl = releasePageUrl,
    )
  }

  fun isOfficialReleaseAssetUrl(value: String): Boolean = try {
    val url = URL(value)
    url.protocol == "https" &&
      url.host.equals("github.com", ignoreCase = true) &&
      url.path.startsWith("/$REPOSITORY/releases/download/") &&
      url.userInfo == null
  } catch (_: Exception) {
    false
  }

  private fun isOfficialReleasePage(value: String): Boolean = try {
    val url = URL(value)
    url.protocol == "https" &&
      url.host.equals("github.com", ignoreCase = true) &&
      url.path.startsWith("/$REPOSITORY/releases/") &&
      url.userInfo == null
  } catch (_: Exception) {
    false
  }

  private fun normalizeTag(tag: String): String = tag.removePrefix("v").removePrefix("V")

  private fun requestJsonObject(url: String, maxBytes: Int): JSONObject =
    JSONObject(requestText(url, "application/vnd.github+json", maxBytes))

  private fun requestJsonArray(url: String, maxBytes: Int): JSONArray =
    JSONArray(requestText(url, "application/vnd.github+json", maxBytes))

  private fun requestText(url: String, accept: String, maxBytes: Int): String {
    val requestUrl = URL(url)
    val apiRequest =
      requestUrl.protocol == "https" &&
        requestUrl.host.equals("api.github.com", ignoreCase = true) && requestUrl.userInfo == null
    val metadataAssetRequest = isOfficialReleaseAssetUrl(url)
    if (!apiRequest && !metadataAssetRequest) {
      throw IOException("Release requests must use the trusted GitHub API or Oxmi release asset URL")
    }
    val connection = (requestUrl.openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      connectTimeout = 12_000
      readTimeout = 20_000
      instanceFollowRedirects = true
      setRequestProperty("Accept", accept)
      setRequestProperty("User-Agent", "Oxmi-Music-Android")
    }
    try {
      val responseCode = connection.responseCode
      if (responseCode != HttpURLConnection.HTTP_OK) {
        val message = when (responseCode) {
          HttpURLConnection.HTTP_FORBIDDEN -> "GitHub rate limit reached or releases are unavailable (HTTP 403)"
          HttpURLConnection.HTTP_NOT_FOUND -> "Oxmi GitHub Releases are unavailable (HTTP 404)"
          else -> "GitHub Releases request failed (HTTP $responseCode)"
        }
        throw IOException(message)
      }
      if (
        connection.url.protocol != "https" ||
          (apiRequest && !connection.url.host.equals("api.github.com", ignoreCase = true)) ||
          (metadataAssetRequest && !isAllowedReleaseAssetHost(connection.url.host))
      ) {
        throw IOException("GitHub redirected away from the trusted API or release asset host")
      }
      if (connection.contentLengthLong > maxBytes) throw IOException("GitHub response exceeds the allowed size")
      val bytes = ByteArrayOutputStream()
      connection.inputStream.use { input ->
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
          val count = input.read(buffer)
          if (count < 0) break
          total += count
          if (total > maxBytes) throw IOException("GitHub response exceeds the allowed size")
          bytes.write(buffer, 0, count)
        }
      }
      return bytes.toString(Charsets.UTF_8.name())
    } finally {
      connection.disconnect()
    }
  }

  private fun isAllowedReleaseAssetHost(host: String): Boolean =
    host.equals("github.com", ignoreCase = true) ||
      host.equals("release-assets.githubusercontent.com", ignoreCase = true) ||
      host.equals("objects.githubusercontent.com", ignoreCase = true)
}
