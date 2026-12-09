# Astra AI Answer

Astra AI Answer is an Android on-screen AI question detection, OCR, multi-provider AI solving, and answer verification assistant built with Kotlin, Jetpack Compose, Material 3, Google ML Kit, Room, DataStore, Android Keystore, MediaProjection, WindowManager Overlay, and optional AccessibilityService selection.

## Key Capabilities

- **Bring Your Own API Key (BYOK) + Live Model Discovery**: No API keys are embedded in the APK. Users enter their own Gemini, OpenAI, Anthropic Claude, or Custom HTTPS API key in **Settings**, stored encrypted with **Android Keystore AES-256-GCM**. Astra dynamically queries the provider's model listing endpoint (e.g., Gemini `GET /v1beta/models`) so users can pick any model supported by their own key, including low-latency (`gemini-3.1-flash-lite`) and high-thinking (`gemini-4-carbon` with `ThinkingLevel.HIGH`).
- **Smart AI Lock Gate**: When no API key is configured for the active provider, AI solving is locked with a clear prompt pointing to Settings. On-device OCR, screenshot import, question detection, Room history, and the Local Test Quiz remain unlocked so users can verify OCR quality first.
- **On-Demand Screen Capture & Zero-Permission Photo Picker**: Uses official Android `MediaProjection` + `VirtualDisplay` + `ImageReader` inside a visible `mediaProjection` Foreground Service, plus Android Photo Picker (`PickVisualMedia`) for screenshot imports without storage permissions.
- **On-Device OCR & Question Detection**: Preprocesses low-contrast images, filters OS chrome, parses A–H / 1–8 / radio / checkbox / True–False / Fill-in-the-blank / Math / Grammar questions without assuming 4 choices, preserves screen bounds, and fingerprints questions to prevent duplicate requests.
- **Independent Answer Verification Engine**: Maps returned choice IDs strictly against OCR choices, blocks stale or incomplete screens, and applies the confidence policy (`>= 90%` eligible for auto only when all checks pass, `70–89%` manual confirmation, `< 70%` rescan).
- **Floating Assistant & Optional Auto Mode**: Draggable bubble with expandable panel, Manual Mode by default, and opt-in AccessibilityService auto-selection that verifies question identity, unique clickable nodes, protected-app blocks, and post-click state changes.
- **Local Test Quiz Sandbox & GitHub Release Updater**: Includes a built-in synthetic test quiz and a GitHub Releases update checker with APK SHA-256 signing certificate verification.

## Documentation

- [ARCHITECTURE.md](ARCHITECTURE.md) — Clean Architecture layers, data flow, and Room schema.
- [BUILD_GUIDE.md](BUILD_GUIDE.md) — Gradle setup, testing, and GitHub Actions signed release setup.
- [PERMISSIONS_GUIDE.md](PERMISSIONS_GUIDE.md) — Permissions, disclosures, and Google Play policy notes.
