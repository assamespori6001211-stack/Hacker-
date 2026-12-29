# MAYA + JARVIS

A native Android app built with Kotlin and Jetpack Compose. It provides two selectable assistant personas, Gemini text chat, encrypted API-key storage, local chat history and search, one-shot voice input, and optional spoken replies.

## Build

Requirements: JDK 17, Android SDK Platform 35, and Gradle 8.9 or newer.

```bash
gradle assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. In Android Studio, open this repository and run the `app` configuration. The included GitHub Actions workflow also builds and uploads the debug APK.

## Configure Gemini

1. Create a Gemini API key in Google AI Studio.
2. Install and open the app, then go to **Settings → Gemini API → Add API key**.
3. Use **Test** to query the models available to that key, then choose a model.

Keys are stored with AndroidX `EncryptedSharedPreferences` backed by Android Keystore and are not included in exports or source. Requests go directly from the app to Google's Gemini API over HTTPS. API access, available models and quota depend on the key, region and Google account.

## Current feature boundaries

Voice capture starts only after the user taps the microphone and grants Android's microphone permission. Speech recognition uses the device's recognition service; recognition may require network access. Replies use the installed Android text-to-speech voices, so exact gender/persona voice selection depends on device support. Chat history is stored in the app's local Room database.

This version does **not** implement wake-word/background listening, accessibility-based screen or app automation, calls, SMS/WhatsApp sending, power/reboot controls, chat export/restore, or cloud memory. Those capabilities require additional Android permissions, services and explicit user flows; the app does not show controls for them or claim to perform them.

## Privacy

Chat prompts and recent conversation context are sent to Gemini when a message is submitted. The app does not continuously record audio. Chat history remains local unless included in a future user-initiated export feature. Clearing app data removes local chats and encrypted API keys.
