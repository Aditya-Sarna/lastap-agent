# Contributing to LastTap

Thanks for helping. The single most useful thing right now is **running LastTap on your own phone and telling us
what broke**: every phone and app version is a little different.

## Set up

1. Install [Android Studio](https://developer.android.com/studio). It brings the JDK and Android SDK.
2. Clone and open the project. Let Gradle sync.
3. Run the tests: `./gradlew testDebugUnitTest` (no phone needed).
4. Run the app on an Android 8+ phone with at least one of Uber, Ola, Rapido, Swiggy or Zomato signed in.
5. In LastTap: **Settings** → pick Claude or Gemini and paste its API key, then turn on the accessibility service.

## Where things are

| Path | What it does |
|---|---|
| `core/` | All the logic, plain Kotlin, unit-tested. Start here. |
| `core/AgentLoop.kt` | Screen → model → safety check → action loop |
| `core/SafetyGuard.kt` | Hard block on money-spending buttons |
| `core/Redactor.kt` | Masks personal data before it leaves the phone |
| `core/Prompts.kt` | Everything the model is told |
| `llm/ClaudeBrain.kt` | Claude API calls |
| `llm/GeminiBrain.kt` | Gemini API calls |
| `device/` | Accessibility service and floating bubble |
| `ui/` | Compose screens |

More in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Ground rules

- **Never weaken `SafetyGuard`.** The agent must never press a book, confirm, request, order or pay button. Pull requests
  that loosen it are closed. Adding patterns (with tests) is always welcome.
- **No personal data in the repo.** No API keys, phone numbers, addresses, or unblurred screenshots.
- **Tests for logic changes.** Anything in `core/` comes with a unit test. `FakeDevice` and `ScriptedBrain` make this easy.
- **One change per pull request.** Small and finished beats large and half done.
- **Talk first for big changes.** Comment on the issue so two people don't build the same thing.
- **AI tools:** allowed, but you own every line. Be ready to explain your change in review.
- **Strings:** user-facing text goes in `res/values/strings.xml` *and* `res/values-hi/strings.xml`.

## Pull requests

Fill in the template, make sure `./gradlew testDebugUnitTest lintDebug` passes, and say how you tested it (which phone,
which app versions, what you asked). Maintainers aim to review within three working days.

## Good first issues

Look for the [`good first issue`](https://github.com/Aditya-Sarna/lastap-agent/labels/good%20first%20issue) label.
