# NEXUS — Your Personal AI Universe

Nexus is a Bengali-first Android personal AI assistant. This repository is the clean v1.0 project; the legacy DARK NEXUS repository is not modified.

## Initial foundation
- Jetpack Compose dark-purple app shell
- Home, Chat, Voice, History and Settings navigation
- Dedicated areas planned for AI providers, phone permissions, creative tools and build automation

## Product roadmap
1. Stable app shell, chat engine, provider/key management and persistent history.
2. Bengali live voice, interruption handling and carefully permissioned wake-word experiments.
3. Screen understanding, OCR/text selection, copy, writing and editing workflows.
4. Image editing and reference-image workflows.
5. Video editing plans and export workflows, with CapCut handoff where direct editing APIs are unavailable.
6. Accessibility-based phone actions with clear consent, confirmation and audit history.
7. App/Game/Website Studio, GitHub Actions APK builds and authorized social-media integrations.
8. Security, privacy, performance, accessibility and Play Store readiness.

## Platform boundaries
Nexus will use Android-supported APIs and user-granted permissions. Background microphone/wake-word behavior depends on Android version, device vendor, battery policy and foreground-service rules. It cannot promise unrestricted control of other apps. CapCut and social platforms may not expose APIs for every editing or publishing action; Nexus will use supported handoff/export paths and ask for user confirmation before consequential actions.

## Build
The GitHub Actions workflow builds a debug APK on pushes to main and manual dispatch. This is an engineering preview, not a Play Store release. Release signing and Play policy review are separate steps.


Hands-free wake acknowledgement: saying “Hey NEXUS” alone makes NEXUS respond “হ্যাঁ, বলো—আমি শুনছি।” Neural voice generation uses bounded network timeouts (8s connect / 15s read) so a slow TTS request falls back to the phone's Bengali TTS instead of waiting indefinitely.
