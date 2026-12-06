# Mikasa AI for Android

Mikasa AI is a Kotlin Android voice assistant with a dark neon interface, hands-free conversation while the app is active, Gemini chat, selectable speech output, local memory controls, and an optional floating launcher.

The home screen's **Modules** page lists current features and the requested roadmap with honest Ready, Limited, and Planned states. It includes app opening, calls, WhatsApp drafts, YouTube voice search, memory, live call mode, incoming calls, photo analysis, camera vision, floating mode, and custom voices. Tap **IMAGE** to choose a photo, take a one-shot photo, or open the CameraX preview. Live Vision sends one frame about every 12 seconds only after you explicitly start it; closing the screen stops the camera and uploads.

**Modules → AGENTS** opens the persistent workforce task screen. Mikasa can ask Gemini for a bounded plan, assign text-only reasoning/drafting steps to the MIKASA or EREN role, save outputs in Room, and show them as unverified. The agent runner does not invoke external tools; supported browser, Home Assistant, and project workspace modules are separate user-operated features. The Room 1→2 migration adds the task table and keeps existing memory rows.

**Modules → In-App Browser** opens an HTTPS-only WebView browser with up to five tabs, encrypted local bookmark/history lists, uploads through Android's file picker, downloads through Android DownloadManager, and persistent WebView cookies. It blocks insecure HTTP, TLS certificate bypasses, web camera/microphone/geolocation requests, and external schemes except mail/tel/SMS. Some providers (including sites that block embedded browsers) must be opened with **OPEN OUT**.

**Modules → Smart Home · Home Assistant** uses Home Assistant's REST API over HTTPS. Add the server URL and a long-lived access token in Settings; both are encrypted at rest. Mikasa shows entity states and can send confirmed turn-on/turn-off requests only for lights, switches, fans, and input booleans. Other entities are read-only. Matter, MQTT, cameras, locks, manufacturer APIs, and voice-triggered device control are not connected.

**Modules → Cloud Workspace · Projects & Tasks** uses the signed-in Supabase user's existing owner-only project/task tables. It can create projects, add tasks, and toggle completion. This is a project tracker, not a remote computer or terminal.

The main-screen companion button switches between MIKASA and EREN. They have distinct response instructions, separate signed-in cloud conversation histories and cloud memories, and separate ElevenLabs voice IDs (EREN's is optional; the app falls back to the configured MIKASA voice if it is blank). Android System TTS lowers its pitch for EREN.

## Open and build

Open this `MikasaAI` folder in Android Studio and let Gradle sync. The project uses Android Gradle Plugin 8.5.2, Kotlin 1.9.24, JDK 17, compile SDK 34, and minimum Android 8.0 (API 26). Install and launch the `app` configuration.

## First run

1. Open **Settings** and either add a Gemini API key or configure the optional Supabase cloud account.
2. Choose a voice provider. ElevenLabs needs its API key and Voice ID. Android System TTS works without a network voice key. A custom provider needs an HTTPS endpoint that accepts JSON with `text` and optional `voice_id`, and returns audio bytes.
3. Start conversation and grant microphone permission. Android's speech recognition service provides STT; availability and language support depend on the device.
4. The **FLOAT** button requests Android's overlay permission. The floating orb opens Mikasa and starts voice recognition when tapped. Android may restrict microphone use in the background; the app does not claim an always-on wake word.

Gemini, ElevenLabs, custom-provider, and Supabase settings are separate and stored using Android encrypted preferences. Keys are not included in the source. If a user configures the Supabase project URL and publishable key and signs in, MIKASA uses the existing JWT-protected mikasa-gemini-chat Edge Function and saves completed turns into the existing owner-restricted conversations/chat_messages tables. The server must have its GEMINI_API_KEY secret configured. If no Supabase session is active, the existing direct Gemini API key path remains available. Local memory is optional and stored in Room; explicitly stated facts/preferences can be suggested by Gemini and saved while memory is enabled. Settings can show and delete individual local entries or clear all local memory.

To enable the cloud path, use the URL and publishable key from the existing Supabase project settings, then sign in with an account enabled for that project. Never put a service-role key in the Android app. Account creation may require email confirmation depending on the Supabase Auth settings. Cloud memory sync is a separate opt-in switch in Settings and is off by default; the same screen can view/delete individual memories and conversations or clear the selected companion's cloud records.

## Supported actions and boundaries

The modular command router can open installed apps and YouTube search, open Settings/floating mode, prepare WhatsApp messages in a composer, open a phone number in the dialer, and route photo/camera analysis. Sending a message and placing a call remain user-confirmed actions. Contact lookup requests Contacts permission only when needed. Image analysis uses Android's photo picker or a lifecycle-bound CameraX preview. Live frames are opt-in and user-visible. Background microphone behavior depends on Android's restrictions; there is no always-on wake word.

Incoming-call assistance is opt-in under **Settings → Enable Incoming Call Assistant**. Android prompts before Mikasa can become the default phone app; the app declares an `InCallService`, dial screen, and incoming/ongoing call screen for that role. The assistant asks before answering and requires an explicit spoken yes or a button tap. If the role or microphone permission is declined, the normal system dialer remains in control.

## Termux feature development

The installed APK cannot rewrite its own signed code. For developer-requested changes, the repository includes `tools/mikasa_improve.py`: it asks Gemini for a patch limited to Mikasa source/resources, creates a feature branch and pull request, and GitHub Actions builds an APK for that branch. The generated patch is not merged or installed automatically; review and merge the pull request, then install the new APK. No Termux shell permission is granted to the app.

One-time Termux setup (run from the repository checkout):

```sh
pkg install python git gh
python tools/mikasa_improve.py --configure
gh auth login
```

Then request a feature from Termux:

```sh
python tools/mikasa_improve.py "Add a Bengali language selector to voice settings"
```

Keep the Git working tree clean before each request. Gemini credentials are stored in Termux home with owner-only file permissions, separately from the installed app. GitHub authentication is handled by `gh`; generated changes are pushed to a feature branch and submitted as a pull request for review. Android's signing and installation checks still apply.

Source is organized under `app/src/main/java/com/mikasa/ai/`: `ui`, `voice`, `ai`, `commands`, `actions`, `memory`, `security`, and `floating`. Manifest permissions and Android components are in `app/src/main/AndroidManifest.xml`; screens and theme are under `app/src/main/res/`.

See [ECOSYSTEM_AUDIT.md](ECOSYSTEM_AUDIT.md) for the inspected starting architecture and the remaining cloud integrations required for the larger roadmap.

## Progressive integrations

The Modules screen now includes an **Integration Center**. It is the safe place to add provider account details over time (GitHub, Vercel, Render, Cloudflare, stores, social APIs, payments, and storage are catalogued there). Values are stored in the encrypted preferences store and secrets are masked in the UI. Existing providers continue to use their dedicated Settings fields.

The catalog is deliberately adapter-driven: saving a future provider does not pretend that API access, OAuth review, Android permissions, or a backend worker already exists. A provider becomes executable only when its official adapter, scopes, approval flow, and tests are added. Arbitrary downloaded code is never executed by the app.
