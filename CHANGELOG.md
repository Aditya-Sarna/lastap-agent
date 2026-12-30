# Changelog

## Unreleased

- Google Gemini as a second AI provider: pick it in Settings, with its own encrypted API key.
- Typing works in Rapido's drop location box on Android 13 and newer.
- Releases are signed with a release key instead of a debug key. If you already have LastTap, uninstall it once before you
  install this version. That deletes your API key and settings. See "Release signature" in SECURITY.md.

## 0.2.0: first preview

- Rebuilt around a pure-Kotlin core with unit tests for the agent loop, safety guard, privacy masking and request parsing.
- New Jetpack Compose interface: big mic button, live progress for each app, results sorted by price, savings shown.
- English and Hindi, for the screens, the voice and "yes / haan" confirmation.
- Floating "LastTap is working · Stop" bubble over other apps.
- Login, OTP and captcha screens are detected on the phone and handed back to you.
- Phone numbers, emails, OTPs and card numbers are masked before anything is sent.
- API key entered in the app and encrypted with the Android Keystore.
- Choice of model: Claude Opus 5.5, Sonnet 5.5 or Haiku 5.5.
- Faster steps: waits for each screen to settle instead of a fixed delay; prompt caching.

## 0.1.0

- First prototype: cab and food comparison through an accessibility service.
