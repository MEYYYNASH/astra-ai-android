# Architecture — Astra AI Answer

Astra AI Answer follows Clean Architecture + MVVM with Constructor Injection (`AstraAppContainer`) so OCR, question parsing, AI providers, verification, and persistence can be tested independently of Android platform services.

## Pipeline Data Flow

```
ScreenCaptureManager / Photo Picker
  -> ImagePreprocessor (resize, contrast enhancement, perceptual hash)
  -> MLKitTextRecognizer (text blocks + ScreenBounds)
  -> QuestionRegionDetector & QuestionParser (choices, QuestionType, completeness)
  -> QuestionFingerprinter (SHA-256 change/duplicate detection)
  -> AIProviderManager (Keystore BYOK lock check, PII redaction, live model discovery)
  -> AnswerVerificationEngine (choice ID mapping, uniqueness, 90%/70% policy)
  -> HistoryRepository (Room 6-entity local persistence)
  -> Manual UI / SelectionCoordinator -> AstraAccessibilityService (optional verified click)
```

## Module Packages (`com.example`)

- `core.design` — Material 3 theme (`Outfit` + `Inter`), colors, `AiLockedBanner`, `AnswerResultCard`.
- `core.security` — `EncryptedKeystoreVault` (Android Keystore AES-256-GCM) and `SensitiveDataRedactor`.
- `core.permissions` — Runtime & system Settings permission helpers.
- `core.update` — `GitHubReleaseRepository`, `UpdateChecker`, `ApkDownloader`, `ApkInstaller`.
- `domain.model` & `domain.verification` — Immutable domain models and `AnswerVerificationEngine`.
- `data.local`, `data.preferences`, `data.repository` — Room (`QuestionEntity`, `AnswerEntity`, `AnswerChoiceEntity`, `AIProviderEntity`, `SessionEntity`, `SettingsEntity`), DataStore, and Repositories.
- `ocr` — `ImagePreprocessor`, `MLKitTextRecognizer`, `QuestionRegionDetector`, `QuestionParser`, `QuestionFingerprinter`, `OCRManager`.
- `ai` — `AIProvider`, `GeminiProvider` (`x-goog-api-key`, `v1beta/models` live listing, low-latency & high-thinking), `OpenAICompatibleProvider`, `ClaudeProvider`, `CustomProvider`, `AIResponseParser`, `AIProviderManager`.
- `capture` — `ScreenCaptureManager` & `ScreenCaptureForegroundService`.
- `overlay` — `FloatingAssistantController` & `FloatingAssistantService`.
- `accessibility` — `AstraAccessibilityService` & `SelectionCoordinator`.
- `assistant` — `AssistantController`.
- `feature.*` & `navigation` — `HomeScreen`, `AssistantScreen`, `HistoryScreen`, `SettingsScreen`, `LocalTestQuizScreen`, adaptive `AstraAppShell`.
