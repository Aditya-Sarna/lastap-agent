<div align="center">

# LastTap

**Say what you want. LastTap checks every app, finds the cheapest deal and fills it all in.<br>You only press the last button.**

[![CI](https://github.com/Aditya-Sarna/lastap-agent/actions/workflows/ci.yml/badge.svg)](https://github.com/Aditya-Sarna/lastap-agent/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)
![Android 8+](https://img.shields.io/badge/Android-8%2B-3DDC84?logo=android&logoColor=white)
![Languages](https://img.shields.io/badge/speaks-English%20%7C%20हिन्दी-orange)

</div>

> 🗣️ *"Cheapest cab to the airport"*
>
> LastTap opens **Uber**, **Ola** and **Rapido** one after another, reads the real fares in your own accounts,
> and says: *"Cheapest is Rapido Auto, 142 rupees. Shall I set it up?"*
>
> 🗣️ *"Yes"*
>
> Rapido opens with the ride selected and everything filled in. **You press Book.**

Same for food: *"Order a paneer biryani"* compares the **final cart total** on Swiggy and Zomato, fees and taxes included.

## Why

Saving ₹50 on a ride means opening three apps and typing the same address three times. Most people don't bother,
and people who find phones hard, like many parents and grandparents, can't. LastTap does the tapping, in English or Hindi,
and leaves the one decision that matters to you.

## What makes it different

| | |
|---|---|
| 🛑 **It never pays** | Every tap passes through [`SafetyGuard`](app/src/main/java/club/lasttap/agent/core/SafetyGuard.kt), which blocks Book, Confirm, Request, Pay and Place-order buttons in code, whatever the AI says. The phone checks again before it taps. |
| 🔒 **Private by default** | Phone numbers, emails, OTPs and card numbers are [masked on the phone](app/src/main/java/club/lasttap/agent/core/Redactor.kt) before any screen text is sent. Login, OTP and captcha screens are detected without the AI and handed back to you. |
| 👀 **Always visible** | While LastTap works, a bubble floats over the other apps: *"LastTap · checking Ola… Stop"*. One tap takes control back. |
| 🎯 **Real prices** | It works inside your own signed-in apps, so it sees surge pricing, your offers and your saved places, not a scraped estimate. |
| 🇮🇳 **Speaks your language** | Voice in and out, English and हिन्दी, with "haan" accepted as yes. |
| 🔑 **Your key, encrypted** | Bring your own Claude or Gemini API key. It is encrypted with the Android Keystore and excluded from backups. |

## How it works

```mermaid
flowchart LR
    V["🎤 Voice / text"] --> O["DealOrchestrator"]
    O -->|for each app| L["AgentLoop"]
    L -->|screen, masked| B["Claude or Gemini"]
    B -->|tap / type / scroll| G{"SafetyGuard"}
    G -->|allowed| D["Accessibility service"]
    G -->|book / pay| X["Blocked"]
    D -->|new screen| L
    L -->|prices| O
    O -->|cheapest| U["You choose"]
    U --> P["Prefill, stop before payment"]
```

The agent sees each screen as a numbered list of elements, e.g. `[7] button "Auto ₹142" (tap)`, and picks one action per step.
Read [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the full design.

```
app/src/main/java/club/lasttap/agent/
├── core/     Pure Kotlin, no Android: agent loop, safety, privacy, prompts, orchestration (unit-tested)
├── llm/      Claude and Gemini brains behind one interface
├── device/   Accessibility service, screen reading, taps, floating Stop bubble
├── data/     Settings with Keystore-encrypted API keys
├── voice/    Speech in, speech out
└── ui/       Jetpack Compose screens, Material 3, English + Hindi
```

## Try it

**Install:** download the latest APK from [Releases](https://github.com/Aditya-Sarna/lastap-agent/releases) (Android 8 or newer).
It is signed with the LastTap release key. The SHA-256 fingerprint of its certificate:

```text
<release key fingerprint, to be filled in before the merge>
```

[SECURITY.md](SECURITY.md#release-signature) shows how to check it. A build from before this key, or one you made yourself,
has to be [uninstalled once](SECURITY.md#one-time-reinstall) first. That deletes the saved API key and settings.

1. Open LastTap → **Settings** → pick Claude or Gemini and paste a [Claude](https://console.anthropic.com/) or
   [Gemini](https://aistudio.google.com/apikey) API key.
2. Tap **Turn on** to enable the LastTap accessibility service.
3. Make sure you're signed in to the apps you want compared.
4. Tap the mic and say *"cheapest cab to the railway station"*.

**Build from source:** open the project in Android Studio, or run

```bash
./gradlew testDebugUnitTest assembleDebug
```

## Status

LastTap is an early **v0.2** prototype. The core logic is unit-tested, and every push is built and tested in CI. It has not yet been
tested widely on real phones and app versions, and the apps it drives change their screens often. Expect it to
get lost sometimes. When it does, the activity log in the app shows exactly what it tried.

| Works | Next |
|---|---|
| Cab comparison: Uber, Ola, Rapido | Faster: replay known screens without asking the model |
| Food comparison by final cart total: Swiggy, Zomato | Clean up carts left in apps that weren't chosen |
| Prefill the chosen option, stop before payment | More apps: Namma Yatri, Zepto, Blinkit |
| Voice in/out, English and Hindi | More Indian languages |
| Login / OTP / captcha hand-off, privacy masking | Tested on a wide range of phones |

See the [open issues](https://github.com/Aditya-Sarna/lastap-agent/issues) for the full roadmap.

## Contributing

Contributions are very welcome, especially testing on your phone and reporting what broke.
Start with [CONTRIBUTING.md](CONTRIBUTING.md) and the [`good first issue`](https://github.com/Aditya-Sarna/lastap-agent/labels/good%20first%20issue) label.

## Responsible use

LastTap acts for you, in your own accounts, and you always make the final decision. Some apps' terms restrict automated use.
LastTap is a personal assistant, not a scraper: use it on your own accounts, at a human pace, at your own judgement.
See [PRIVACY.md](PRIVACY.md) for exactly what leaves your phone, and [SECURITY.md](SECURITY.md) to report a problem.

## License

[MIT](LICENSE)
