# Oxmi Music Release and Signing Guide

This guide covers signed Universal GMS releases for the existing Android project. The release workflow is manual; pushing code does not publish a release. `upcomingupdate.json` is intentionally unrelated and remains unchanged.

## Before the first release

### 1. Create one permanent release keystore

Create the key once on a trusted computer. Keep the resulting keystore offline and encrypted in at least two secure backups. Never regenerate it for a later version: Android accepts an update only when the package ID and signing identity match the installed application.

```bash
keytool -genkeypair -v \
  -keystore oxmi-release.jks \
  -alias oxmi-release \
  -keyalg RSA -keysize 4096 \
  -validity 10000 \
  -dname "CN=Oxmi Music, O=Oxmi"
```

`keytool` prompts for a store password and key password. Do not put those passwords in chat, source files, `gradle.properties`, or a committed shell script. Back up the keystore and passwords separately. Losing the key means future APKs cannot update existing installations under this Application ID.

### 2. Add GitHub Actions secrets

In the `ffyy759/Echo-Music` repository, open **Settings → Secrets and variables → Actions → New repository secret** and add:

- `OXMI_RELEASE_KEYSTORE_BASE64` — the full keystore encoded as one base64 line. Linux: `base64 -w 0 oxmi-release.jks`; macOS: `base64 < oxmi-release.jks | tr -d '\n'`; PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes('oxmi-release.jks'))`.
- `OXMI_RELEASE_STORE_PASSWORD` — the keystore password.
- `OXMI_RELEASE_KEY_ALIAS` — `oxmi-release`, unless you chose another alias.
- `OXMI_RELEASE_KEY_PASSWORD` — the alias/private-key password.
- `OXMI_GOOGLE_SERVICES_JSON_BASE64` — optional. Add a base64-encoded Firebase config if Firebase analytics or Crashlytics is wanted. Register `com.oxmi.music` and `com.oxmi.music.debug` in Firebase and use a config containing both clients. Without this secret, the GMS build omits Firebase/Crashlytics plugin configuration.

The release workflow checks for all four signing secrets, writes the key to the runner's temporary directory, signs the APK, and verifies the APK signature. No keystore or signing password is committed. Do not use a newly generated key on a later release.

### 3. Make sure the update endpoint is publicly readable

The Android app makes unauthenticated HTTPS requests to `https://api.github.com/repos/ffyy759/Echo-Music/releases/latest`. GitHub does not return private-repository releases to unauthenticated callers. The app must never contain a GitHub token. Therefore, the repository's published release metadata and APK must be available through a public endpoint (for example, a public repository/release or another public endpoint with the same validated asset/metadata format). Do not change repository visibility without making that decision yourself. Until a public endpoint is available, in-app update checks will show an unavailable-release/network error; signed APK artifacts can still be built and downloaded by authenticated repository users.

## Release versioning

The checked-in baseline is `versionName 1.4.6` and `versionCode 167`. Use semantic version names and always increase the integer code. For example, the first release after this baseline could be `1.4.7` / `168`, then `1.4.8` / `169`. The workflow rejects a non-semantic version, duplicate tag, out-of-range code, and any code not greater than the latest Oxmi metadata code when that metadata exists.

For a local build, pass Gradle properties explicitly:

```bash
./gradlew --no-daemon :app:assembleUniversalGmsRelease \
  -PoxmiVersionName=1.4.7 \
  -PoxmiVersionCode=168
```

Local release builds also need the same signing variables expected by Gradle: `OXMI_RELEASE_KEYSTORE_PATH`, `OXMI_RELEASE_STORE_PASSWORD`, `OXMI_RELEASE_KEY_ALIAS`, and `OXMI_RELEASE_KEY_PASSWORD`. Keep those values in a private local secret manager/environment, never in the repository.

## Create and publish a release

1. Review the source changes and choose a new semantic version name and higher version code.
2. In GitHub, open **Actions → Oxmi Release Build → Run workflow** on the intended branch. Enter `version_name`, `version_code`, release notes, and set `create_release_draft` to `true` if you want the workflow to make a draft.
3. The workflow builds `:app:assembleUniversalGmsRelease` with JDK 21 and Android SDK Platform 37.0 / Build-Tools 37.0.0 / NDK 28.2.13676358, verifies the signed APK and its `com.oxmi.music` package identity, and uploads an artifact containing:
   - `Oxmi-Music-<version>.apk`
   - `oxmi-update.json`
   - `SHA256SUMS`
4. Review the workflow artifact and, if a draft was requested, review the draft release on GitHub. The app ignores drafts and prereleases. Publish the release manually only after review. Publishing is never triggered by a normal push.
5. For the in-app updater, the published release must include the generated `oxmi-update.json` and the exact APK named in its `apkAsset` field. The app compares integer `versionCode`, shows the published release notes, and downloads only the matching GitHub Release asset. It also verifies APK package ID, version code, file size, SHA-256, and signing certificate before starting Android's user-confirmed Package Installer.

The release metadata schema is:

```json
{
  "applicationId": "com.oxmi.music",
  "versionName": "1.4.7",
  "versionCode": 168,
  "apkAsset": "Oxmi-Music-1.4.7.apk",
  "sha256": "<64-character lowercase SHA-256>"
}
```

Do not upload a debug APK as a release. Do not change `applicationId`, the signing certificate, or version-code progression for an update. The debug build has the separate ID `com.oxmi.music.debug` and is not compatible with release updates.

## Important compatibility and service notes

- The release Application ID is `com.oxmi.music`; the existing Kotlin namespace/package declarations intentionally remain `echo.music.iad1tya`. Android treats the new Application ID as a separate app from the former package. Old app installation/data compatibility is not automatic.
- The original `google-services.json` did not match the new package, so it was removed from the source deliverable. Configure Firebase separately if needed.
- The Last.fm shared secret is not packaged in the APK. Features that require that secret need a secure server-side proxy; rotate the old shared secret if it was previously distributed. The public Last.fm API key remains in the app.
- The app's published-release API access requires a publicly readable endpoint. No access token is embedded or used by the app.
