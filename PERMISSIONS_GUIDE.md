# Permissions & Privacy Guide — Astra AI Answer

## Declared Permissions

| Permission / Capability | Purpose | User Control |
| --- | --- | --- |
| `INTERNET` / `ACCESS_NETWORK_STATE` | Send redacted question payloads to user-configured HTTPS AI providers and check GitHub Releases. | Requires user-supplied API key for AI calls. |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Host user-approved `MediaProjection` capture session with a persistent Stop notification. | Runtime MediaProjection consent prompt every session. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Keep user-initiated floating assistant bubble responsive. | Starts only when user launches bubble; immediate Close action. |
| `POST_NOTIFICATIONS` | Display visible foreground service notifications on Android 13+. | Runtime permission prompt. |
| `SYSTEM_ALERT_WINDOW` | Optional draggable floating bubble (`TYPE_APPLICATION_OVERLAY`). | Requested via system Settings only when user enables floating assistant. |

## Privacy & Play Protect Safeguards

- **Google Play Protect Compatibility**: Astra intentionally does **not** declare `BIND_ACCESSIBILITY_SERVICE`, `BIND_NOTIFICATION_LISTENER_SERVICE`, `READ_SMS`, or `RECEIVE_SMS` so sideloaded APK installations are not blocked by Google Play Protect Enhanced Fraud Protection. Assisted Copy Mode uses standard `ClipboardManager` after answer verification.
- **Zero Storage Permissions**: Screenshot import uses Android's zero-permission Photo Picker (`PickVisualMedia`).
- **No Hidden Recording**: Capture is on-demand by default, pauses cleanly, and terminates immediately when stopped or revoked.
- **PII Redaction & Local Encryption**: Emails, phone numbers, card numbers, and tokens are redacted before outbound AI calls. API keys are encrypted in Android Keystore and never written to Room, DataStore, or Logcat.
- **Complete Local Data Erasure**: Users can delete individual history items or wipe all history, preferences, and encrypted keys from Settings.
