# Build & Release Guide — Astra AI Answer

## Prerequisites

- Android Studio (Ladybug / Meerkat or newer)
- JDK 21
- Android SDK 36 (`compileSdk = 36`, `minSdk = 24`, `targetSdk = 36`)

## Local Build & Tests

```bash
# Compile debug APK
./gradlew :app:assembleDebug

# Run JVM & Robolectric unit/integration tests
./gradlew :app:testDebugUnitTest
```

## API Keys (Zero Secrets in APK)

Astra AI Answer intentionally ships with **zero hardcoded API keys**. End users enter their own Gemini, OpenAI, Claude, or Custom HTTPS API key inside **Settings -> AI Provider & Personal API Key**, where it is encrypted at rest using Android Keystore (`AES/GCM/NoPadding`).

## GitHub Actions Signed Release Pipeline

Workflow file: `.github/workflows/android-release.yml`

Configure these **GitHub Actions Repository Secrets**:

1. `ANDROID_KEYSTORE_BASE64` — Base64-encoded `.jks` upload keystore (`base64 -w0 my-upload-key.jks`).
2. `STORE_PASSWORD` — Keystore password.
3. `KEY_PASSWORD` — Key alias (`upload`) password.

Push a semantic version tag (e.g., `git tag v1.1.0 && git push origin v1.1.0`) to trigger unit tests, signed release APK generation, SHA-256 checksum creation, and GitHub Release publication.
