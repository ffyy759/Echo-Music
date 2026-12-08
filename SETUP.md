# Setup Instructions

This document provides instructions for setting up Oxmi Music for development. The app uses the `com.oxmi.music` release Application ID; Kotlin package names and the Gradle namespace intentionally remain unchanged.

## Prerequisites

- Android Studio (latest version recommended)
- Android SDK (API level as specified in `build.gradle.kts`)
- JDK 21
- Git

## Initial Setup

### 1. Clone the Repository

```bash
   git clone https://github.com/ffyy759/Echo-Music.git
cd Echo-Music
```

### 2. Configure Local Properties

Create a `local.properties` file from the template:

```bash
cp local.properties.template local.properties
```

Edit `local.properties` and set your Android SDK path:

```properties
sdk.dir=/path/to/your/android/sdk
```

**Example paths:**

- macOS: `/Users/username/Library/Android/sdk`
- Linux: `/home/username/Android/sdk`
- Windows: `C:\\Users\\username\\AppData\\Local\\Android\\sdk`

### 3. Configure Firebase for the new package IDs

Firebase is optional for builds. If you want analytics and Crashlytics, register Android apps with both package IDs so debug and release builds can resolve the correct client:

1. Create a Firebase project at [Firebase Console](https://console.firebase.google.com/)
2. Add Android apps `com.oxmi.music` and `com.oxmi.music.debug` to your Firebase project
3. Download the project's `google-services.json` containing both clients
4. Place it in the `app/` directory

Do not reuse the old Echo package configuration. The repository intentionally excludes `google-services.json`; never commit it. Without a config, the project skips applying the Google Services and Crashlytics plugins, so those Firebase features are disabled.

### 4. Configure Release Signing (Optional for local debug builds)

Release signing must use the same persistent private keystore for every version. Follow [OXMI_RELEASE_GUIDE.md](OXMI_RELEASE_GUIDE.md) to create and back it up, and configure encrypted GitHub repository secrets. Never store signing passwords in `gradle.properties`, source files, or chat.

### 5. Build the Project

Open the project in Android Studio or build from the command line.

Oxmi Music builds as a **GMS** variant with Cast and Firebase support.

```bash
# Debug build
./gradlew assembleUniversalGmsDebug

# Release build (requires the persistent Oxmi signing key; Firebase config is optional)
./gradlew assembleUniversalGmsRelease
```

Do not distribute debug APKs as updates. Android update compatibility depends on the same Application ID and signing certificate.

*(On Windows, use `.\gradlew.bat` instead of `./gradlew`)*

### 6. Configure AI Translation (Optional)

Oxmi Music supports AI-powered lyrics translation. You can configure this in **Settings -> AI Settings**.

#### Option A: Using OpenRouter (Default)

This is the recommended setup for most users.

1. Get an API Key from [OpenRouter](https://openrouter.ai/).
2. In the app, go to **Settings -> AI Settings**.
3. Ensure **Provider** is set to **OpenRouter**.
4. Enter your **API Key**.

#### Option B: Using Custom Provider

Use this for other services like OpenAI, Anthropic, or local LLMs.

1. In the app, go to **Settings -> AI Settings**.
2. Select your **Provider** (e.g., ChatGPT, Gemini, or Custom).
3. If using **Custom**, enter your provider's **Base URL**.
4. Enter your **API Key**.

## Important Files

### Confidential Files (Never commit these)

- `local.properties` - Contains your local SDK path
- `app/google-services.json` - Contains Firebase credentials
- `*.keystore` - Contains signing keys for release builds
- `gradle.properties` - May contain signing credentials

These files are already listed in `.gitignore` and should never be committed to version control.

### Template Files (Safe to commit)

- `local.properties.template` - Template for local properties

## Troubleshooting

### Build Fails with "SDK location not found"

Make sure you've created `local.properties` with the correct SDK path.

### Firebase-related Build Errors

If you provide `app/google-services.json`, it must include a client matching the variant. Register `com.oxmi.music` and `com.oxmi.music.debug` in Firebase and download a configuration containing both clients. For GitHub Actions, optionally configure `OXMI_GOOGLE_SERVICES_JSON_BASE64` with the base64-encoded JSON; without it, the workflows build with Firebase features disabled.

### Gradle Sync Issues

Try cleaning and rebuilding:

```bash
./gradlew clean
./gradlew build
```

## Contributing

Please read [CONTRIBUTING.md](CONTRIBUTING.md) for details on our code of conduct and the process for submitting pull requests.

## License

This project is licensed under the GNU General Public License v3.0 - see the [LICENSE](LICENSE) file for details.
