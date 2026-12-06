# Mikasa AI ecosystem upgrade audit

Audit date: 2026-12-06. The work is on `development/autonomous-ecosystem`; recovery point: `backup/pre-autonomous-20261206`.

## Existing project

- Native Android app: Kotlin, Android Gradle Plugin 8.5.2, Kotlin 1.9.24, compile SDK 34, min SDK 26, target SDK 34. Android 11 / API 30 and ARM64 are within the declared platform range, but the Infinix Hot 11S has not been physically tested here.
- Existing UI: dark Mikasa home screen with animated core, waveform, conversation list, Settings, Modules, floating overlay, CameraX screen, and in-call screens.
- Existing native repository AI: Gemini `generateContent` client using a user-entered key. Separately, the connected Supabase account contains an active `mikasa-ai` project with Supabase Auth, RLS-enabled tables for MIKASA/EREN characters, conversations, chat messages, memories, workspace, projects, tasks, and audit/action logs, plus the JWT-protected `mikasa-gemini-chat` Edge Function. Server Gemini-secret configuration and a working user account were not verifiable from the project metadata.
- Existing backend presence does not mean the native app had been connected to it: before this branch's cloud integration, its Gemini client used only the direct user key and had no Supabase sign-in.
- Existing voice: Android SpeechRecognizer, ElevenLabs, Android System TTS, and configurable custom HTTP TTS. Turn-by-turn continuous listening works while active; full-duplex Gemini Live is absent.
- Existing memory: one Room database at schema version 1, with conversation/fact entries. Settings can view/delete/clear entries and disable memory. Credentials and settings are in EncryptedSharedPreferences.
- Existing actions: Android app launch, YouTube search, contact lookup, dialer handoff, WhatsApp draft, Settings/floating mode, photo analysis, opt-in CameraX frame analysis, and opt-in incoming-call handling behind Android's default dialer role.
- Existing build: GitHub Actions produces a debug APK artifact. GitHub main currently contains the existing app and Termux feature-request helper.

## Not present in the inspected repository

The native app repository does not yet consume the backend's EREN persona table or load prior cloud conversations into the model prompt. There is no task queue, cloud browser/computer, business/e-commerce data model, social platform integration, plugin runtime/marketplace, website-builder service, coding terminal, OTA module loader, financial/HR system, or signed-release/update setup. GitHub integration is repository CI plus the developer helper, not an in-app authenticated coding agent. No user session, server Gemini secret status, or third-party provider accounts were verified.

## Compatibility and data safeguards

- Keep min SDK and existing applicationId unchanged for Android 11 compatibility.
- Preserve `memories` and use explicit Room migrations for any schema additions; do not clear or recreate the database.
- Keep secrets outside source and CI logs. Direct mobile Gemini access is retained for compatibility, but production multi-agent/cloud features should move provider credentials to a backend.
- Native changes continue to need an APK built and installed through Android's supported package installer. Server-driven web content can update remotely only after it has a trusted, authenticated backend and a constrained module format.
- External actions remain permission-gated or user-confirmed. No arbitrary downloaded native code, silent calling/messaging/payment, or Termux shell bridge is introduced.

## Upgrade sequencing

1. Add a persistent, bounded task/agent foundation to the existing app with a backward-compatible Room migration and a reviewable in-app task screen.
2. Add provider/authentication backend only after its hosting and credentials are configured; keep adapters replaceable.
3. Add isolated web modules and official integrations one service at a time, with visible permissions and task audit records.
4. Add cloud execution, business modules, smart home, coding/website builder, and OTA only with real service endpoints, authentication, quotas, and rollback.
5. Run Android build and device-specific checks before describing a feature as complete.

## Added on this development branch

- A bounded Gemini task planner assigns up to six reasoning/drafting steps to MIKASA or EREN role prompts.
- A persistent `agent_tasks` Room table is added by migration 1→2; the existing memories table/data are retained.
- The in-app Agent Workforce screen stores plans/results, allows a foreground run or cancellation, and labels outputs unverified. Interrupted running steps become paused and can be resumed.
- An HTTPS-only in-app WebView browser adds up to five tabs, encrypted bookmark/history lists, file-picker uploads, Android DownloadManager downloads, and handoff to the external browser. TLS errors, insecure HTTP, web media/location permissions, and unneeded URI schemes are blocked.
- A Home Assistant REST adapter reads entity state and supports confirmed tap-to-toggle for light, switch, fan, and input_boolean entities. Its HTTPS URL/token are stored in encrypted preferences; unconfigured servers do not trigger external calls.
- Supabase settings now accept the project URL and publishable key, offer email/password sign-in and account creation, store user access/refresh tokens in encrypted preferences, and revoke the server session on sign-out when online. The existing authenticated `mikasa-gemini-chat` Edge Function is preferred for MIKASA and EREN task-generation calls when a session is active; the pre-existing direct Gemini-key route remains as a fallback when cloud sign-in is not configured. Completed signed-in MIKASA and EREN chat turns are saved to separate companion records in the existing `conversations` and `chat_messages` tables under their owner-only RLS policies; the selected companion's latest history is shown in the chat screen. Cloud history syncing is best-effort and does not block an answer. No service-role key is placed in the app.
- An authenticated Cloud Workspace now creates projects and project tasks, lists them, and toggles task completion through the existing user-owned Supabase tables. It is explicitly a project/task manager, not a remote desktop or shell.
- Cloud memory has a separate opt-in setting (off by default). When enabled and signed in, explicit preference/fact/relationship/task memories sync to separate MIKASA or EREN rows in the existing owner-only `companion_memories` table and can be listed, individually deleted, or cleared from Settings. Cloud memories for the active companion are included in its prompt context; local Room memory continues to work independently.
- Settings also lists, deletes, and clears cloud conversations separately for the active companion. The database's verified cascading foreign key removes associated messages when a conversation is deleted.
- The main screen can switch between MIKASA and EREN response personas. Signed-in cloud conversations and optional cloud memories use their separate `companion_id`; EREN can have a separate ElevenLabs Voice ID, while Android System TTS lowers pitch for EREN. Cloud conversation history for the selected companion is restored in the chat screen.
- The workflow/report does not claim browser use, code edits, deployment, device control, purchases, or any other unsupported external execution.

The Supabase client integration requires the user to provide the publishable key and a valid account. The Edge Function also requires the server-side `GEMINI_API_KEY` secret; its configuration could not be verified here.

The requested ecosystem is larger than the current repo and cannot be truthfully delivered as one app-only code change without configured cloud services and external accounts. This audit records the real starting point and current local/task/browser/Home Assistant integrations. Later phases need real backend endpoints, OAuth/account setup, service-specific permissions, budgets, and rollback before their UI can be described as operational.
