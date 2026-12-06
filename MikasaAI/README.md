# Mikasa AI for Android

Mikasa AI is a Kotlin Android voice assistant with a dark neon interface, hands-free conversation while the app is active, Gemini chat, selectable speech output, local memory controls, and an optional floating launcher.

The home screen's **Modules** page lists current features and the requested roadmap with honest Ready, Limited, and Planned states. It includes app opening, calls, WhatsApp drafts, YouTube voice search, memory, live call mode, incoming calls, photo analysis, camera vision, floating mode, and custom voices.

## Open and build

Open this `MikasaAI` folder in Android Studio and let Gradle sync. The project uses Android Gradle Plugin 8.5.2, Kotlin 1.9.24, JDK 17, compile SDK 34, and minimum Android 8.0 (API 26). Install and launch the `app` configuration.

## First run

1. Open **Settings** and add a Gemini API key.
2. Choose a voice provider. ElevenLabs needs its API key and Voice ID. Android System TTS works without a network voice key. A custom provider needs an HTTPS endpoint that accepts JSON with `text` and optional `voice_id`, and returns audio bytes.
3. Start conversation and grant microphone permission. Android's speech recognition service provides STT; availability and language support depend on the device.
4. The **FLOAT** button requests Android's overlay permission. The floating orb opens Mikasa and starts voice recognition when tapped. Android may restrict microphone use in the background; the app does not claim an always-on wake word.

Gemini, ElevenLabs, and custom-provider credentials are separate and stored using Android encrypted preferences. Keys are not included in the source. Memory is optional and stored locally in Room; Settings can show and delete individual entries or clear all entries.

## Supported actions and boundaries

The modular command router can open installed apps and YouTube search, open Settings/floating mode, prepare WhatsApp messages in a composer, and open a phone number in the dialer. Sending a message and placing a call remain user-confirmed actions. Contact lookup requires Contacts permission. Incoming call answering, background listening, and camera vision are not implemented as active features; Android requires platform roles/permissions or additional UI for those capabilities. The Gemini image request layer accepts image bytes for a future image picker/camera flow, but this app does not currently expose photo capture or selection.

Source is organized under `app/src/main/java/com/mikasa/ai/`: `ui`, `voice`, `ai`, `commands`, `actions`, `memory`, `security`, and `floating`. Manifest permissions and Android components are in `app/src/main/AndroidManifest.xml`; screens and theme are under `app/src/main/res/`.
