# ZOYA AI — Native Android Voice Assistant (Kotlin + Jetpack Compose)

ZOYA AI is a futuristic, voice-only female AI assistant powered by Google Gemini, engineered for low memory overhead on 4GB RAM Android phones with native support for **Hindi**, **English**, and **Hinglish**.

## Key Features

- **Voice-Only Interaction**: Zero text boxes—tap the microphone, speak naturally, and interrupt ZOYA mid-sentence at any time.
- **Hindi, English & Hinglish**: Switch voice recognition modes (`Hinglish`, `हिन्दी`, `English`) with automatic Devanagari script detection for natural Hindi female TTS playback.
- **Female Text-to-Speech & Playback Controls**: Prioritizes offline, low-latency female voices (`hi-IN`, `en-IN`, `en-US`) with Play/Replay and Stop controls.
- **Pipeline Debug Mode**: Toggle the bug icon in the header to inspect live Microphone, Recording, Transcription, Gemini, TTS, and Playback status.
- **Animated Purple & Blue AI Orb**: Lightweight Jetpack Compose `Canvas` orb reacting to `Idle`, `Listening` (real mic RMS audio levels), `Thinking`, and `Speaking` states.
- **Secure API Configuration**: Injects `GEMINI_API_KEY` at build time via `local.properties` or CI secrets into `BuildConfig` without committing keys to source control.
- **Lightweight for 4GB RAM Phones**: Zero heavy networking/reflection frameworks, bounded 10-turn conversation memory, R8 full-mode shrinking, and non-allocating Compose Canvas drawing.

---

## How to Build & Install the APK

### Option 1: Build Locally in Android Studio or Terminal

1. **Prerequisites**:
   - JDK 17 (`JAVA_HOME` configured)
   - Android SDK (API 35) & Android Studio Ladybug or newer
   - A Google Gemini API key

2. **Configure Your API Key Securely**:
   Create or open `local.properties` in the project root (already ignored by `.gitignore`) and add:
   ```properties
   sdk.dir=/path/to/Android/sdk
   gemini.api.key=YOUR_GEMINI_API_KEY
   ```

3. **Run Unit Tests**:
   ```bash
   gradle testDebugUnitTest
   ```
   *(Or `./gradlew testDebugUnitTest` after generating the wrapper via `gradle wrapper`.)*

4. **Build the Debug APK**:
   ```bash
   gradle assembleDebug
   ```
   The output APK will be generated at:
   `app/build/outputs/apk/debug/ZOYA-AI-v1.0.0-debug.apk`

5. **Install on Your Android Phone via ADB**:
   - Enable **Developer Options** and **USB Debugging** on your Android phone.
   - Connect via USB and run:
     ```bash
     adb install -r app/build/outputs/apk/debug/ZOYA-AI-v1.0.0-debug.apk
     ```
   - Or transfer the `.apk` file to your phone and tap it to install (allow **Install unknown apps** when prompted).

---

### Option 2: Automated GitHub Actions APK Build & Release

1. Push this repository to GitHub (`main` or `master` branch).
2. In your GitHub repository, open **Settings > Secrets and variables > Actions** and add a repository secret named:
   - `GEMINI_API_KEY`
3. Trigger the **Android Debug APK Build & Release** workflow (runs automatically on push or manually via **Actions > Run workflow**).
4. Once complete:
   - Download directly from the GitHub **Releases** page under **Assets** (`ZOYA-AI-v1.0.0-debug.apk`), or
   - Download from the workflow run's **Artifacts** section (`zoya-ai-debug-apk`), which is always preserved even if release publishing reports a warning.
