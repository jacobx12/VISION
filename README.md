<p align="center">
  <img src="docs/images/banner.svg" alt="VISION — Autonomous Intelligence System" width="100%">
</p>
<p align="center">
  <img src="docs/images/logo.svg" alt="VISION logo" width="110">
</p>
<p align="center">
  <img src="https://img.shields.io/badge/version-8.26.0-2687ff" alt="Version 8.26.0">
  <img src="https://img.shields.io/badge/Android-API%2026%2B-3ddc84" alt="Android API 26+">
  <img src="https://img.shields.io/badge/checks-passing-36e7ad" alt="Build checks passing">
  <img src="https://img.shields.io/badge/languages-EN%20%7C%20SK%20%7C%20CS%20%7C%20DE%20%7C%20PL%20%7C%20HU%20%7C%20ES-408cff" alt="Languages: English, Slovak, Czech, German, Polish, Hungarian, Spanish">
  <img src="https://img.shields.io/badge/status-active%20development-ffbe5a" alt="Active development">
</p>

# VISION — Autonomous Intelligence System

**VISION** is an autonomous AI assistant for Android: a single app with its own identity, memory, voice, tools and the ability to carry out multi-step tasks on its own — understand a request, pick a model and tools, plan the steps, execute them, check the result and hand it back.

> Slovenska verzia: [README-SK.md](README-SK.md)

Current state: **8.26.0** (versionCode 115). The app is under active development. This README describes the state honestly — what works, what is partial and what is only planned.

## Download

The latest phone build is attached to the [v8.26.0 release](https://github.com/jacobx12/VISION/releases/tag/v8.26.0): `VISION-8.26.0.apk` (46,580,959 bytes, SHA-256 `2ac079ad9bf2e8e7cb91326e79f737a05b79d1ee4b7fff92bb9f4f8c88f6a3af`). It is the author's device build (package `sk.jakub.vision`, signed with the project key, installs as the current app); the source tree in this repository uses the neutral package `sk.vision.assistant`.

## Screenshots / UI preview

Vector UI previews drawn from the app's actual layout and colour palette (dark `#040912`, panels `#091321`, blue core `#2687ff`) — illustrative mock-ups, not device screenshots.

<p align="center">
  <img src="docs/images/preview-home.svg" alt="Home — HUD with the blue core" width="240">
  <img src="docs/images/preview-messages.svg" alt="Messages — unified voice and text chat" width="240">
  <img src="docs/images/preview-api.svg" alt="API — provider and model cards" width="240">
</p>

- **Home** — the animated blue core, time-of-day greeting, status and the two-messages report.
- **Messages** — voice and text in one conversation, with a visible plan checklist bound to real tool results.
- **API** — provider cards with key state, verification, model health and the circuit breaker.

## The goal

The long-term goal (internally "9.0") is an assistant that can take one complex assignment — for example: research competitors of a local business, propose a brand, build a professional website with photos, a menu and a booking system, verify everything and remember the project — and complete it end to end on its own. The same principle is meant to extend to programming, documents, research, graphics, automation and phone control.

## Architecture

- **CEREBRO** — the central intelligence layer: orchestrator, structured task plans (`AgentPlan`), agent bus, long-term memory (`CerebroMemory`) and a tool registry with per-tool permissions and approval gates.
- **AI model router** — multiple providers behind one routing layer with a shared pool of verified models, automatic rotation and fallbacks, per-model health history and a circuit breaker (a model that fails repeatedly is benched and re-tested later). Strategy: free services first.
  - Providers: Google Gemini, OpenRouter, NVIDIA, Groq, Cloudflare Workers AI, OpenAI, Anthropic Claude, a custom OpenAI-compatible endpoint, and a local on-device model.
- **Modules** — 21 registered internal modules (weather, news, search, files, reminders, device info, connectors and more) with a status/diagnostic report.
- **Creative Studio** — generates multi-page websites from a business brief: design direction, components, photos, a basic editor, local preview and project storage.
- **Voice** — speech input and spoken replies, a custom wake word, five voice profiles (pitch/rate presets on top of the system TTS), microphone and speech diagnostics.
- **Pilot** — phone/app control with per-step verification, behind an accessibility service the user enables explicitly.
- **PC agent** — control of a computer on the local network from the app.
- **Security** — API keys are stored encrypted (Android KeyStore, AES-GCM), the app PIN uses PBKDF2 with a lockout, system backup excludes the credential store, and exports are allowlist-based with secret redaction.

## Languages

- **Interface:** English, Slovak, Czech, German, Polish, Hungarian and Spanish — switchable in Settings (*Interface language*), independent from the conversation language.
- **Conversation:** English, Slovak, Czech, German, Polish, Hungarian and Spanish — the assistant detects the language and replies in it; speech recognition and spoken replies follow the chosen language.
- More languages are in progress (French next).

## What works

- Android app with its own blue identity, animated core and a unified Messages screen (voice + text chat).
- All providers above integrated; every user enters **their own API keys** in the app — there are no keys in this repository.
- Bulk model verification, a shared pool of verified/enabled models, automatic rotation and fallbacks (including for a manually selected model), unified retry policy (retry only on 429/5xx/timeout, fail-fast on invalid key/quota), and per-model health metrics with a circuit breaker.
- Structured plan execution in chat: steps are bound to real tool results, each step gets one retry, a second failure stops the run with a truthful message, and progress is shown as a checklist.
- Long-term fact memory that can be viewed, corrected (a correction replaces the old record, no duplicates) and deleted; conversation context of 20 messages.
- Weather and news routing for Slovak places (including declined place names and text without diacritics); Slovak news composed from two labelled RSS sources; answers include sources.
- Creative Studio: website projects from a brief, design system and components, photo handling, basic editor, local preview, saved projects.
- Module status report for all 21 modules; bug reporting with a redacted crash record (CrashGuard).
- A Stop button that actually stops the running request; offline ("local only") mode routing.

## What is partial

- **Local on-device model** — models (Qwen2.5 0.5B / 1.5B) download and the offline mode is wired correctly, but a successful on-device run is not yet confirmed on a physical phone.
- **CEREBRO understanding** — complex intent recognition and fully autonomous tool choice are improving but not reliable yet; the plan still originates from model output, not an independent planner, and a chat run is not resumed after an app restart.
- **Search** — search with sources exists; content-level comparison of multiple sources and a universal research agent are missing.
- **Verification** — empty or purely technical replies are retried with another model; a semantic check that an answer actually matches the question is not implemented.
- **Module manager** — the report checks the registry, permissions and tool counts; it is not a live hardware test of each module.
- **Voice conversation** — Slovak speech recognition reliability and perfectly smooth, instantly interruptible conversation are still being worked on. The voice profiles are TTS presets; there is no custom neural voice model yet.
- **Storage** — data still lives in a SharedPreferences JSON store; a safe SQLite migration is designed but deliberately not executed yet.
- **Creative Studio output quality** — professional-level design, automatic visual QA and advanced editing are in progress.

## Planned

- Storage migration to SQLite (shadow-write plan, no data loss).
- Model selection by task type and measured quality (chat / code / research / creation).
- Universal research agent with multi-source comparison.
- Professional Studio tier: visual QA, drag-and-drop editor, AI image generation, backend/CMS, booking systems, publishing.
- Advanced memory: cross-conversation context, learning from user corrections, a knowledge graph.
- More interface and conversation languages.
- Full end-to-end autonomy (the 9.0 goal above).

## Building

Requirements: JDK 21, Bash, Python 3, Android SDK with `platforms/android-34` and `build-tools/34.0.0`.

```bash
export ANDROID_TOOLCHAIN_ROOT="$HOME/android-toolchain"   # folder containing sdk/
bash verify-all.sh
```

`verify-all.sh` checks dependency hashes, builds the unsigned APK into `build/`, and runs the whole check suite in `checks/` (regression tests, simulated HTTP, model pool/fallback tests, message wiring). Signing is done separately by the key owner; no signing keys are in this repository.

**Repository contents:** the third-party dependency binaries (`deps/` — MediaPipe/ML Kit/Kotlin/Guava AARs and JARs), the pinned runtime payload (`release/dependency-runtime/` — prebuilt `classes2–classes4.dex`, arm64 native libraries and model assets), the launcher icons (`res/mipmap-*/ic_launcher.png`), the avatar images (`assets/avatar_face_*.webp`), the prebuilt sherpa-onnx ABI classes (`extras/abiclasses/`) and `extras/gson-2.10.jar` are all included, so the tree builds locally as documented. One file is missing: `deps/tasks-genai-0.10.35.aar` (42 MB) — the GitHub Git Blobs API rejects a blob of that size (HTTP 422), so restore it into `deps/` from the exact name and hash listed in `DEPENDENCIES.sha256` for a full local build.

## Notes

- Automated tests passing does not guarantee behaviour on a physical device; live testing is part of the development loop.
- This public tree uses the neutral package `sk.vision.assistant`.
- License: not specified yet.
