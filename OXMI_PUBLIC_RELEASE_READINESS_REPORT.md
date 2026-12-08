# Oxmi Music Public Release Readiness Report

**Review date:** 2026-12-06  
**Repository:** [ffyy759/Echo-Music](https://github.com/ffyy759/Echo-Music)  
**Push status at the time of this pre-push audit:** No changes had been pushed.

The local Oxmi updater is configured to use only the public `ffyy759/Echo-Music` GitHub Releases API and does not require or send a GitHub token. The repository is publicly readable, but its latest-release endpoint returned 404 and no real APK/metadata release could be tested. The API 37 configuration has been updated locally; the full build remains unverified because this ARM64 sandbox cannot execute Android's x86-64 AAPT2 binary.

## Public repository and release status

Anonymous repository API access returned HTTP 200 and `private=false`; an anonymous read-only clone also succeeded. The latest-release endpoint returned HTTP 404 twice. GitHub documents that the latest endpoint returns the latest published stable release, excluding drafts and prereleases; a separate release-list request was rate-limited with HTTP 403. With the repository independently confirmed public, there is no published stable release available at the time of this review. I could not inventory draft or prerelease items through the rate-limited list request. A 404 by itself can also hide an inaccessible resource, so the independent visibility checks matter here. [1] [2] [3]

At the time of this pre-push audit, the public repository's source tree was still the earlier Echo Music snapshot: it did not contain the local `OxmiReleaseRepository.kt` implementation or API 37 configuration changes. The local updater and workflow findings below describe the prepared working copy, not code live on GitHub at that earlier point.

The pre-push remote snapshot also had legacy update references to the original `EchoMusicApp/Echo-Music` repository. `app/src/main/kotlin/com/music/echo/ui/screens/settings/UpdateSettings.kt` checked `https://api.github.com/repos/EchoMusicApp/Echo-Music/releases/latest`. `app/src/main/kotlin/com/music/echo/echomusic/updater/echomusicupdater.kt` queried that repository's latest and releases endpoints and constructed an APK URL under `https://github.com/EchoMusicApp/Echo-Music/releases/download/.../echomusic.apk`; it fetched legacy `changelog.json` release assets as well. The remote changelog screen had matching old-repository release references. These endpoints are absent from the prepared Oxmi updater that is being pushed in this task.

## Updater source and release contract

The updater's fixed repository constant is `ffyy759/Echo-Music`. It calls `https://api.github.com/repos/ffyy759/Echo-Music/releases/latest` for updates and the same repository's `/releases` endpoint for release history. Requests use HTTPS, a user-agent and GitHub's JSON `Accept` header, with no `Authorization` header or embedded GitHub token. There is no alternate update server in the updater path. GitHub's release API makes published releases publicly readable. [1] [3]

The signed-release workflow generates the `oxmi-update.json` asset with these fields:

```json
{
  "applicationId": "com.oxmi.music",
  "versionName": "<semantic-version>",
  "versionCode": 168,
  "apkAsset": "Oxmi-Music-<semantic-version>.apk",
  "sha256": "<64 hexadecimal characters>"
}
```

The example version code is illustrative, not a published build. The workflow uses the supplied version for both the release tag (`v<versionName>`) and APK asset name (`Oxmi-Music-<versionName>.apk`), then attaches the APK, `oxmi-update.json`, and `SHA256SUMS` to a draft release when that option is selected. The metadata field names match what the updater parses.

At runtime, the updater checks the release tag and `versionName`, requires `applicationId` to equal `com.oxmi.music`, validates the positive integer `versionCode`, accepts only the declared APK asset, and validates a 64-character SHA-256. Both metadata and APK URLs must be GitHub Release asset URLs under `ffyy759/Echo-Music`; redirects are limited to GitHub's release asset hosts. The generated browser download URL and metadata match this contract by inspection, but no real release asset exists to verify its live redirect chain or download behavior.

## APK integrity and installation checks

Before installation, `UpdateDownloadWorker` checks the APK's HTTPS response, declared and downloaded byte counts, and SHA-256. It parses the APK and requires the package ID and version code to match the installed Oxmi app and metadata. It also compares the downloaded APK signer with the installed app's signer. Installation is handed to Android's user-confirmed package installer; the app does not silently install updates. No forced-update path was found. These checks were verified by source inspection only; no release APK, device installation or end-to-end update was available to test.

## Credential posture

The local working tree contains no keystore, `.env`, `local.properties`, service-account JSON or Firebase configuration file. The release workflow reads the signing keystore and passwords only from encrypted GitHub Actions secret references; no secret values are committed. `gradle.properties` contains `FLOW_NEURO_API_KEY=dummy_key`, a placeholder rather than a usable credential. The Last.fm API key is a public client key and `LASTFM_SECRET` is empty.

A read-only audit of the current public repository and its reachable commit history found no high-confidence GitHub token, AWS access key, PEM private key, `client_secret` assignment or secret-bearing keystore/service-account filename among the scanned text blobs. The public repository does still contain an older `app/google-services.json` for `echo.music.iad1tya` and `echo.music.iad1tya.debug`. It has Firebase client API-key entries but no `private_key` or `client_secret` fields. Firebase states that Firebase-provisioned API keys are public by design when restricted to Firebase services; API restrictions, Firebase Security Rules and App Check still need to be configured. The old file is not included in the local Oxmi source tree and should not be reused for `com.oxmi.music`. Register the new Oxmi package with Firebase and provide the new config through the workflow's encrypted `OXMI_GOOGLE_SERVICES_JSON_BASE64` secret if Firebase is required. [7]

## Android API 37 build status

I changed `gradle/libs.versions.toml` from AGP 9.0.0 to AGP 9.3.0. Android documents AGP 9.0 as supporting API levels only through 36.1, while AGP 9.3 supports API 37 and requires Gradle 9.5.0. The existing Gradle wrapper is 9.8.2, so it meets that minimum. Both Android workflows now request `platforms;android-37.0`, matching the installed platform package name, plus Build-Tools 37.0.0 and NDK 28.2.13676358. [4] [5] [6] [8]

I ran `:app:assembleUniversalGmsDebug` with JDK 21 and Gradle 9.8.2. The earlier `android-37` target-resolution error did not recur; the build progressed to Android resource processing. It then failed before producing an APK because this sandbox reports `aarch64`, while both the SDK and AGP 9.3 AAPT2 executables are x86-64 and exit with `Exec format error`. This is a sandbox architecture mismatch, not evidence of a successful build or a source-code compile. The GitHub Actions workflow has not been run on its x86-64 hosted runner, so the full API 37 build remains unverified.

## Remaining issues before release

1. The local Oxmi updater and workflow changes are not in the public GitHub repository. A real release cannot be tested until the reviewed changes are pushed and a stable GitHub Release with both required assets is published.
2. Run the debug workflow on the GitHub-hosted runner to confirm that the API 37.0 package, AGP 9.3.0 and app sources produce an APK. No APK was created in this sandbox.
3. Configure and preserve the permanent Oxmi release keystore in GitHub Actions secrets before publishing a signed APK. The updater's signer-continuity check requires every update to use the same signing certificate as the installed Oxmi app; no release signer has been established or tested.
4. Do not use the old remote Firebase configuration for Oxmi. If Firebase is needed, register `com.oxmi.music` (and `com.oxmi.music.debug` where applicable), apply appropriate restrictions, and store the new configuration as an encrypted Actions secret.
5. `upcomingupdate.json` remains byte-identical to the original project archive (SHA-256 `7ac284b5b71875dc807dfa0208111ef3ed3328970f426bbdbf9722f462439aba`).

## Local files changed in this review

- `gradle/libs.versions.toml`: AGP 9.3.0.
- `.github/workflows/android-build.yml` and `.github/workflows/oxmi-release-build.yml` (`Oxmi Release Build`): Android platform package `android-37.0`.
- `OXMI_IMPLEMENTATION_REPORT.md`: build status updated with the actual API 37/AAPT2 result.
- `OXMI_CHANGED_FILES.txt`: regenerated against the original archive.
- `OXMI_PUBLIC_RELEASE_READINESS_REPORT.md`: this report.

## References

[1]: https://docs.github.com/en/rest/releases/releases#get-the-latest-release "Get the latest release"
[2]: https://docs.github.com/en/rest/using-the-rest-api/troubleshooting-the-rest-api "REST API troubleshooting"
[3]: https://api.github.com/repos/ffyy759/Echo-Music "Public repository API endpoint"
[4]: https://developer.android.com/build/releases/agp-9-0-0-release-notes "Android Gradle Plugin 9.0 release notes"
[5]: https://developer.android.com/build/releases/agp-9-3-0-release-notes "Android Gradle Plugin 9.3 release notes"
[6]: https://developer.android.com/about/versions/17/setup-sdk "Android 17 SDK setup"
[7]: https://firebase.google.com/docs/projects/api-keys "Learn about and manage API keys for Firebase"
[8]: https://github.com/actions/runner-images/issues/13859 "Android platform 37 package path on GitHub-hosted runners"
