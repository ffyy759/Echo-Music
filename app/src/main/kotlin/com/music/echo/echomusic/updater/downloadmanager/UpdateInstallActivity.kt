package echo.music.iad1tya.echomusic.updater.downloadmanager

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import echo.music.iad1tya.R
import java.io.File

/** Launches Android's user-confirmed installer; this app never performs a silent install. */
class UpdateInstallActivity : Activity() {
  companion object {
    private const val EXTRA_APK_PATH = "oxmi_update_apk_path"
    private const val REQUEST_UNKNOWN_APP_SOURCE = 8401

    fun createIntent(context: Context, apkFile: File): Intent =
      Intent(context, UpdateInstallActivity::class.java)
        .putExtra(EXTRA_APK_PATH, apkFile.absolutePath)

    fun start(context: Context, apkFile: File) {
      val intent = createIntent(context, apkFile)
      if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      context.startActivity(intent)
    }
  }

  private var waitingForInstallPermission = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    openInstallerOrRequestPermission()
  }

  @Deprecated("Deprecated in Android API; retained for the platform settings result callback")
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    super.onActivityResult(requestCode, resultCode, data)
    if (requestCode == REQUEST_UNKNOWN_APP_SOURCE) {
      waitingForInstallPermission = false
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()) {
        openInstallerOrRequestPermission()
      } else {
        finish()
      }
    }
  }

  private fun openInstallerOrRequestPermission() {
    val path = intent.getStringExtra(EXTRA_APK_PATH)
    if (path.isNullOrBlank()) {
      finish()
      return
    }
    val apkFile = File(path)
    if (!apkFile.isFile || !apkFile.name.endsWith(".apk", ignoreCase = true) || !isAppStagedFile(apkFile)) {
      Toast.makeText(this, R.string.download_failed, Toast.LENGTH_LONG).show()
      finish()
      return
    }

    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !packageManager.canRequestPackageInstalls()
    ) {
      if (!waitingForInstallPermission) {
        waitingForInstallPermission = true
        val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
          data = Uri.parse("package:$packageName")
        }
        startActivityForResult(settingsIntent, REQUEST_UNKNOWN_APP_SOURCE)
      }
      return
    }

    try {
      val contentUri = FileProvider.getUriForFile(this, "$packageName.FileProvider", apkFile)
      val installerIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(contentUri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      startActivity(installerIntent)
    } catch (_: Exception) {
      Toast.makeText(this, R.string.download_failed, Toast.LENGTH_LONG).show()
    } finally {
      finish()
    }
  }

  private fun isAppStagedFile(file: File): Boolean {
    val root = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: filesDir
    val expectedDirectory = File(root, "oxmi_updates").canonicalFile
    return file.canonicalFile.toPath().startsWith(expectedDirectory.toPath())
  }
}
