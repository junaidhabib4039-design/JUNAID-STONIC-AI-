# JUNAID AI — Native Android App

- **App Name**: `JUNAID AI`
- **Package Name**: `com.junaid.ai`
- **Project Name**: `JunaidAI`
- **Language**: Kotlin + Jetpack Compose + Material 3
- **SDK**: `minSdk = 29` (Android 10+), `compileSdk = 35`, `targetSdk = 35`
- **Default Gemini Model**: `gemini-3.5-flash-lite` (official `v1beta :generateContent` endpoint with `x-goog-api-key` header)
- **Security**: API key encrypted in Android Keystore (`EncryptedSharedPreferences`, with direct Android Keystore AES-256-GCM fallback). Never hardcoded, logged, or backed up.

## Key Features
- **Home**: Minimal Stonic-inspired emerald & black screen with two primary buttons: **VOICE** and **CHAT**.
- **Settings**:
  - Separate **Direct API Key** and **Backend Proxy** (HTTPS-only) modes.
  - Show/Hide API Key, **Save API Key** (synchronous verified Keystore write), **Clear**, and masked saved key preview.
  - Model ID selector (`gemini-3.5-flash-lite`, `gemini-helium`, `gemini-3.8-flash`, `auto`) with deprecated model blocking.
  - **Test Connection** button that makes a real Gemini API request and reports model + latency + reply preview.
  - Language selector & **Male / Female / Auto** Android TTS voice selection.
- **Chat**: Full multi-turn history (Room), loading indicator, duplicate-send protection, Stop button, readable HTTP/network errors.
- **Voice**: Runtime microphone permission, main-thread safe `SpeechRecognizer`, real Gemini replies, chunked full-answer TTS, Male/Female voice selection, Listening/Thinking/Speaking indicators, Stop & Restart controls.
- **Accessibility & Reminders**: Preserved; Accessibility Service stays disabled until explicitly enabled by the user in Android Settings.

## Build Debug APK via GitHub Actions (No PC Required)
1. Upload the project to your GitHub repository keeping `android-app/` as the Android project folder and `.github/workflows/build-android-apk.yml` at the repository root.
2. Open the **Actions** tab → **Build JUNAID AI Android APK** → **Run workflow** (or push to `main`/`master`).
3. Wait for the green checkmark (typically 3–6 minutes).
4. Scroll to **Artifacts** and download **`JunaidAI-debug-apk`** (`app-debug.apk`).
5. Unzip and install `app-debug.apk` on Android 10+ device.

## First-Time Setup on Phone
1. Open **JUNAID AI** → top-right menu (☰) → **Settings & Privacy**.
2. Paste your Gemini API key from Google AI Studio and tap **Save API Key**.
3. Tap **Test Connection** to confirm a live reply from Gemini.
4. Go back and test **CHAT** (send `hi`) and **VOICE**.
