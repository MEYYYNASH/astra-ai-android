# Build & Release Guide — Astra AI Answer

## Prerequisites

- Android Studio (Ladybug / Meerkat or newer)
- JDK 21
- Android SDK 36 (`compileSdk = 36.1`, `minSdk = 24`, `targetSdk = 36`)

## Local Build & Tests

```bash
# Build debug APK
./gradlew :app:assembleDebug

# Run JVM & Robolectric unit/integration tests
./gradlew :app:testDebugUnitTest
```

## GitHub Actions: Automatic APK Build & GitHub Releases

Workflow file: `.github/workflows/android-release.yml`

### Option 1 — Instant Run (Zero Secrets Required)
1. Push this project to your GitHub repository (e.g., `astra-ai-answer`).
2. Go to **Actions → Build APK & GitHub Release → Run workflow**.
3. The workflow runs all tests, builds an installable APK, attaches it as a Workflow Artifact, and publishes a **GitHub Release** with SHA-256 checksums.

### Option 2 — Production-Signed Release APKs
Add these three **Repository Secrets** in GitHub (**Settings → Secrets and variables → Actions**):

1. `ANDROID_KEYSTORE_BASE64` — Base64-encoded `.jks` keystore (`base64 -w0 my-upload-key.jks`).
2. `STORE_PASSWORD` — Keystore password.
3. `KEY_PASSWORD` — Key alias (`upload`) password.

Then push a version tag (or run the workflow manually):
```bash
git tag v1.0.0
git push origin v1.0.0
```
GitHub Actions will run tests, build a production-signed Release APK, attach `SHA256SUMS.txt`, and publish the GitHub Release automatically.
