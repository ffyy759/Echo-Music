package echo.music.iad1tya.echomusic.updater.downloadmanager

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.os.Environment
import android.util.Base64
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import echo.music.iad1tya.BuildConfig
import echo.music.iad1tya.R
import echo.music.iad1tya.echomusic.updater.OxmiReleaseRepository
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class UpdateDownloadWorker(private val context: Context, workerParams: WorkerParameters) :
  CoroutineWorker(context, workerParams) {

  override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
    val apkUrl = inputData.getString(KEY_APK_URL) ?: return@withContext Result.failure()
    val versionName = inputData.getString(KEY_VERSION_NAME) ?: return@withContext Result.failure()
    val expectedVersionCode = inputData.getLong(KEY_VERSION_CODE, -1L)
    val expectedSha256 = inputData.getString(KEY_SHA256)?.lowercase()
    val expectedSize = inputData.getLong(KEY_FILE_SIZE, -1L)
    val targetApplicationId = inputData.getString(KEY_APPLICATION_ID)

    val root = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
    val downloadDirectory = File(root, "oxmi_updates")
    val partialFile = File(downloadDirectory, "oxmi-$expectedVersionCode.apk.part")
    val finalFile = File(downloadDirectory, "oxmi-$expectedVersionCode.apk")

    try {
      DownloadNotificationManager.initialize(context)
      validateInputs(apkUrl, expectedVersionCode, expectedSha256, expectedSize, targetApplicationId)
      if (!downloadDirectory.exists() && !downloadDirectory.mkdirs()) {
        throw IOException("Could not create the private update download folder")
      }

      val fileSizeLabel = String.format("%.1f MB", expectedSize / (1024.0 * 1024.0))
      val startingNotification = DownloadNotificationManager.getDownloadStartingNotification(versionName, fileSizeLabel)
      val foregroundInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ForegroundInfo(
          DownloadNotificationManager.NOTIFICATION_ID,
          startingNotification,
          android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
      } else {
        ForegroundInfo(DownloadNotificationManager.NOTIFICATION_ID, startingNotification)
      }
      setForeground(foregroundInfo)

      val connection = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "Oxmi-Music-Android")
        setRequestProperty("Accept", "application/vnd.android.package-archive")
      }

      try {
        val responseCode = connection.responseCode
        if (responseCode != HttpURLConnection.HTTP_OK) {
          if (responseCode >= 500 || responseCode == 429) {
            throw IOException("GitHub APK download temporarily failed (HTTP $responseCode)")
          }
          throw InvalidUpdateException("GitHub APK download failed (HTTP $responseCode)")
        }
        if (connection.url.protocol != "https" || !isAllowedRedirectHost(connection.url.host)) {
          throw InvalidUpdateException("APK download redirected to an untrusted host")
        }

        val contentLength = connection.contentLengthLong
        if (contentLength <= 0 || contentLength != expectedSize || contentLength > MAX_APK_BYTES) {
          throw InvalidUpdateException("APK size does not match the release metadata")
        }

        partialFile.delete()
        connection.inputStream.use { input ->
          FileOutputStream(partialFile).use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var totalBytes = 0L
            var lastProgress = -1
            var lastNotificationAt = 0L
            while (true) {
              if (isStopped) throw InterruptedIOException("Update download was interrupted")
              val count = input.read(buffer)
              if (count < 0) break
              totalBytes += count
              if (totalBytes > expectedSize || totalBytes > MAX_APK_BYTES) {
                throw InvalidUpdateException("APK exceeded its expected size")
              }
              output.write(buffer, 0, count)
              val progress = ((totalBytes * 100L) / expectedSize).toInt().coerceIn(0, 100)
              val now = System.currentTimeMillis()
              if (progress != lastProgress && now - lastNotificationAt >= 700L) {
                lastProgress = progress
                lastNotificationAt = now
                DownloadNotificationManager.showProgress(progress, versionName)
                setProgress(workDataOf("progress" to progress / 100f))
              }
            }
            output.fd.sync()
            if (totalBytes != expectedSize) {
              throw IOException("APK download ended before all bytes arrived")
            }
          }
        }
        if (partialFile.length() != expectedSize) {
          throw IOException("Downloaded APK length does not match its declared size")
        }

        val actualSha256 = sha256(partialFile)
        if (!MessageDigest.isEqual(actualSha256.toByteArray(), expectedSha256!!.toByteArray())) {
          throw InvalidUpdateException("Downloaded APK SHA-256 did not match release metadata")
        }

        verifyApkIdentity(partialFile, expectedVersionCode)
        if (finalFile.exists() && !finalFile.delete()) {
          throw IOException("Could not replace the staged APK")
        }
        if (!partialFile.renameTo(finalFile)) {
          throw IOException("Could not finalize the staged APK")
        }

        DownloadNotificationManager.showDownloadComplete(versionName, finalFile.absolutePath)
        Result.success(workDataOf("file_path" to finalFile.absolutePath, "version_code" to expectedVersionCode))
      } finally {
        connection.disconnect()
      }
    } catch (error: Exception) {
      partialFile.delete()
      DownloadNotificationManager.initialize(context)
      DownloadNotificationManager.showDownloadFailed(
        versionName,
        error.message ?: context.getString(R.string.download_failed),
      )
      if (error is IOException && error !is InvalidUpdateException) Result.retry() else Result.failure()
    }
  }

  private fun validateInputs(
    apkUrl: String,
    versionCode: Long,
    sha256: String?,
    fileSize: Long,
    applicationId: String?,
  ) {
    if (!OxmiReleaseRepository.isOfficialReleaseAssetUrl(apkUrl)) {
      throw InvalidUpdateException("APK URL is not from the official Oxmi GitHub Releases repository")
    }
    if (versionCode <= BuildConfig.VERSION_CODE.toLong()) {
      throw InvalidUpdateException("The release versionCode is not newer than the installed app")
    }
    if (applicationId != BuildConfig.APPLICATION_ID || applicationId != OxmiReleaseRepository.APPLICATION_ID) {
      throw InvalidUpdateException("This APK is not intended for this app variant")
    }
    if (sha256 == null || !sha256.matches(Regex("[0-9a-f]{64}"))) {
      throw InvalidUpdateException("Release SHA-256 metadata is invalid")
    }
    if (fileSize <= 0 || fileSize > MAX_APK_BYTES) {
      throw InvalidUpdateException("Release APK size is invalid")
    }
  }

  private fun isAllowedRedirectHost(host: String): Boolean =
    host.equals("github.com", ignoreCase = true) ||
      host.equals("release-assets.githubusercontent.com", ignoreCase = true) ||
      host.equals("objects.githubusercontent.com", ignoreCase = true)

  @Suppress("DEPRECATION")
  private fun verifyApkIdentity(apkFile: File, expectedVersionCode: Long) {
    val packageManager = context.packageManager
    val archiveFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      PackageManager.GET_SIGNING_CERTIFICATES
    } else {
      PackageManager.GET_SIGNATURES
    }
    val archiveInfo = packageManager.getPackageArchiveInfo(apkFile.absolutePath, archiveFlags)
      ?: throw InvalidUpdateException("Downloaded file is not a valid Android APK")
    if (archiveInfo.packageName != BuildConfig.APPLICATION_ID) {
      throw InvalidUpdateException("APK package name does not match the installed application")
    }
    val archiveVersionCode = archiveInfo.longVersionCodeCompat()
    if (archiveVersionCode != expectedVersionCode) {
      throw InvalidUpdateException("APK versionCode does not match the release metadata")
    }

    val installedInfo = getInstalledPackageInfo(packageManager, archiveFlags)
    val installedSigner = signerFingerprints(installedInfo)
    val downloadedSigner = signerFingerprints(archiveInfo)
    if (installedSigner.isEmpty() || downloadedSigner.isEmpty() || installedSigner != downloadedSigner) {
      throw InvalidUpdateException("APK signing certificate does not match the installed Oxmi Music app")
    }
  }

  @Suppress("DEPRECATION")
  private fun getInstalledPackageInfo(packageManager: PackageManager, flags: Int): PackageInfo =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      packageManager.getPackageInfo(BuildConfig.APPLICATION_ID, PackageManager.PackageInfoFlags.of(flags.toLong()))
    } else {
      packageManager.getPackageInfo(BuildConfig.APPLICATION_ID, flags)
    }

  @Suppress("DEPRECATION")
  private fun PackageInfo.longVersionCodeCompat(): Long =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()

  @Suppress("DEPRECATION")
  private fun signerFingerprints(packageInfo: PackageInfo): Set<String> {
    val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      packageInfo.signingInfo?.apkContentsSigners
    } else {
      packageInfo.signatures
    }
    return signatures?.map { Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP) }?.toSet().orEmpty()
  }

  private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
      while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }

  private class InvalidUpdateException(message: String) : Exception(message)

  companion object {
    const val KEY_APK_URL = "apk_url"
    const val KEY_VERSION_NAME = "version"
    const val KEY_VERSION_CODE = "version_code"
    const val KEY_SHA256 = "sha256"
    const val KEY_FILE_SIZE = "file_size"
    const val KEY_APPLICATION_ID = "application_id"
    private const val MAX_APK_BYTES = 500L * 1024L * 1024L
  }
}
