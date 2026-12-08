# Oxmi Music Independent Distribution — Implementation Report

**Review date:** 2026-12-06  
**Source:** existing `Echo-Music-main` project  
**GitHub repository:** `ffyy759/Echo-Music`  
**Publishing status:** no commit or push was performed.

## Summary

The existing Android music-player project was prepared for independent Oxmi Music distribution without replacing the app or removing its playback architecture. Its release application ID is `com.oxmi.music`; the Kotlin namespace remains `echo.music.iad1tya` by design. An unauthenticated GitHub Releases updater, validated APK download and Android installer handoff are in place. A build workflow and a separate manual signed-release workflow are present, with signing material read only from repository secrets.

The implementation has **not** produced a verified APK. The first build attempt with AGP 9.0.0 failed during Android SDK target resolution. After updating to AGP 9.3.0 and the API 37.0 platform package, that error no longer recurred, but the local build failed when the x86-64 AAPT2 process could not execute in the ARM64 sandbox. No APK was produced. App installation and a live update/download/install cycle have not been tested. See [Build and test verification](#build-and-test-verification).

## Application identity and configuration

- Release ID: `com.oxmi.music`.
- Debug ID: `com.oxmi.music.debug` (the normal `.debug` application ID suffix).
- Existing namespace and Kotlin package declarations: `echo.music.iad1tya`; these were intentionally not globally renamed.
- Manifest provider authorities are derived from `${applicationId}`, so the release/debug IDs receive distinct authorities. The update installer Activity is non-exported. The Discord OAuth callback class and redirect scheme were inspected; the confirmed manifest class mismatch was corrected.
- The former package and new package are distinct Android apps. Existing installation/data migration is not automatic.
- `app/google-services.json` was removed from the distributable source because it described the old package. No replacement Firebase project configuration was supplied. Firebase/Crashlytics configuration is optional in the GMS build; register `com.oxmi.music` (and `com.oxmi.music.debug` for debug) and configure the Actions secret if those services are wanted.

## Independent update system

The update code is separate from music playback and uses only the configured Oxmi repository:

`https://api.github.com/repos/ffyy759/Echo-Music/releases/latest`

`OxmiReleaseRepository.kt` requests GitHub over HTTPS without an embedded token. It accepts published stable releases, obtains the release notes from GitHub, and requires an `oxmi-update.json` asset. It validates the version/tag relationship, semantic version name, integer version code, `com.oxmi.music` application ID, APK asset name, official repository asset URL, asset size, and SHA-256 format. API and asset response sizes are bounded; GitHub rate-limit/unavailable responses are surfaced as updater errors. Draft and prerelease releases are not offered.

At app startup, the existing startup path checks when automatic checking is enabled. It compares the release's integer `versionCode` to the installed code. An available version is prompted once per version code; update notifications have a separate preference and de-duplication code. No forced-update path was found or added. The settings update screen also offers a manual check and displays published release notes.

The WorkManager download worker checks the official release URL, network response, expected byte count, downloaded size and SHA-256, then parses the APK and checks its package ID and version code. It also compares the downloaded APK signing certificate with the installed app's certificate before staging the file. Progress, failure and completion are reported through notifications. `UpdateInstallActivity` requests “install unknown apps” permission only when Android requires it, then hands the file to Android's package installer; the user must approve installation. Silent installation is not attempted.

**Public access constraint:** the app is unauthenticated. GitHub does not expose releases from a private repository to unauthenticated clients. If `ffyy759/Echo-Music` remains private, in-app release checks cannot retrieve the release. Use a publicly readable repository/release or a public endpoint that follows the validated metadata/asset format. No token is embedded and repository visibility was not changed.

## Signing and release workflow

There is no release keystore in the source tree and no signing identity has been verified. The first signed Oxmi release establishes the update signing identity; keep one keystore and use it for every later APK. The release Gradle configuration reads:

- `OXMI_RELEASE_KEYSTORE_PATH`
- `OXMI_RELEASE_STORE_PASSWORD`
- `OXMI_RELEASE_KEY_ALIAS`
- `OXMI_RELEASE_KEY_PASSWORD`

The manual GitHub Actions release workflow requires the corresponding encrypted repository secrets, including base64-encoded `OXMI_RELEASE_KEYSTORE_BASE64`. It validates version inputs, builds `:app:assembleUniversalGmsRelease`, verifies the APK signature, and uploads an APK, `oxmi-update.json`, and `SHA256SUMS` as an artifact. Creating a GitHub Release is optional and explicitly gated; if requested, it creates a **draft**. Publishing the release remains a manual review/publish action. A normal push does not publish an app release.

Version defaults are `1.4.6` / `167`; use a semantic `versionName` and strictly increasing integer `versionCode`. The workflow accepts version inputs for each signed build and checks for progression against the latest Oxmi metadata when present. Step-by-step keystore backup, encrypted secret setup, Firebase setup, manual release and metadata instructions are in [OXMI_RELEASE_GUIDE.md](OXMI_RELEASE_GUIDE.md).

## Branding, attribution and preserved services

The visible app name is Oxmi Music. The About description matches the required copy:

> Oxmi Music is your personal music companion. Discover music, explore your favourite tracks and enjoy a smooth listening experience with a beautifully designed music player.  
>  
> Developed by Arman  
> Powered by Oxmi.

Instagram and Telegram point to `https://www.instagram.com/oxmi_by_arman/` and `https://t.me/oximasura`. Visible localized strings were rebranded across the existing resource files. The explicit upstream `wrapped_special_thanks` acknowledgement, contributor/license credits, and required open-source notices were retained.

This is an independent app identity and update channel, not a full replacement of every upstream service. Existing music/sharing integrations still contain upstream-hosted endpoints, including `share.echomusic.fun` links and the `320kbps.echomusic.fun` extractor-help reference; ListenTogether/canvas and other integration configuration also retains existing service dependencies. These are not update endpoints and were not removed because doing so could break app functionality. Review/replace them separately if fully independent service hosting is required. Upstream extension references and legal/contributor credits remain in project documentation where appropriate.

The Last.fm API key is public and remains; the embedded Last.fm shared secret was removed. Features requiring that private shared secret may need a server-side proxy. Rotate the old shared secret if it was previously distributed.

## Build and test verification

- JDK 21 and Gradle 9.8.2 were used to run `:app:assembleUniversalGmsDebug`. The app specifies `compileSdk = 37`, `targetSdk = 36`, and NDK `28.2.13676358`.
- AGP was updated to 9.3.0, which supports API 37, and both workflows now request `platforms;android-37.0`. The existing Gradle wrapper 9.8.2 meets AGP 9.3's documented Gradle 9.5 minimum. The earlier `android-37` target-resolution error did not recur.
- The build then failed before producing an APK because the sandbox architecture is ARM64 (`aarch64`), while the SDK and AGP AAPT2 binaries are x86-64. The process exited with `Exec format error` during Android resource processing. This does not establish a successful app compilation; the GitHub-hosted workflow has not been run on its x86-64 runner.
- No emulator/device tests, APK install, release check against GitHub, download, checksum/signature acceptance, installer handoff, or update test was completed.
- `upcomingupdate.json` is byte-identical to the original uploaded archive (SHA-256 `7ac284b5b71875dc807dfa0208111ef3ed3328970f426bbdbf9722f462439aba`).
- The local source tree contains no checked-in keystore, local properties, Firebase config, `.env` file or service-account JSON. The public remote tree still contains an older Firebase client configuration for the former package IDs; it contains no `private_key` or `client_secret` field. A pattern-based scan of current remote files and reachable history found no high-confidence GitHub token, AWS access key or PEM private key.

**Action before a first release:** run the debug workflow on the GitHub-hosted runner and confirm it produces an APK. Configure and preserve the permanent signing keystore secrets before running the signed release workflow. Publish a stable release with both `oxmi-update.json` and the matching APK, then test the update flow using an installed build signed by the same certificate.

## Files and delivery

The full file-by-file change inventory is provided in [OXMI_CHANGED_FILES.txt](OXMI_CHANGED_FILES.txt). The source archive excludes local Gradle/build caches, local machine properties, Firebase config, keystores and other secret-bearing files. The old Firebase JSON is intentionally not included; add a new configuration only after registering the new Android package IDs.
