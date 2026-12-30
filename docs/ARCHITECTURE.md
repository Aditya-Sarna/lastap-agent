# Architecture

LastTap is one Android app module split into layers. The rule is that **all decisions live in `core/`**, which is
plain Kotlin with no Android imports, so it can be tested on any machine in milliseconds.

```
ui/ ──► core/DealOrchestrator ──► core/AgentLoop ──► core/Brain   ◄── llm/ClaudeBrain, llm/GeminiBrain
                                         │
                                         └─────────► core/Device  ◄── device/AgentAccessibilityService
```

## The agent loop

[`AgentLoop`](../app/src/main/java/club/lasttap/agent/core/AgentLoop.kt) drives one app towards one goal.

1. Launch the app and wait until its screen stops changing (no accessibility events for 450 ms, at most 4 s).
2. Check the screen with [`ScreenRules`](../app/src/main/java/club/lasttap/agent/core/ScreenRules.kt). If it is a login,
   OTP or captcha screen, stop and hand over to the user. The model never sees these.
3. Format the screen as numbered elements, with personal data masked by
   [`Redactor`](../app/src/main/java/club/lasttap/agent/core/Redactor.kt), and send it to the model with the task.
4. The model answers with tool calls: `tap`, `type_text`, `scroll`, `press_back`, `wait`, `report_options`, `finish`.
5. Every `tap` goes through [`SafetyGuard`](../app/src/main/java/club/lasttap/agent/core/SafetyGuard.kt). It checks the
   tapped label **and** all text of the clickable card the tap would land on, so a price tag inside a
   "Confirm & Book" card is still blocked. Three blocked taps end the run.
6. Perform the action, read the new screen, tell the model if nothing changed, and repeat (at most 30 steps).

## Safety model

| Threat | Defence |
|---|---|
| The model presses Book / Pay | `SafetyGuard` in `AgentLoop`, and again in the accessibility service before the tap |
| A screen or ad tells the model to do something else (prompt injection) | Same hard block; the model has no tool that can pay, change payment methods or enter passwords |
| Credentials or OTPs are typed | Login/OTP/captcha screens stop the loop before the model is asked |
| Personal data leaves the phone | `Redactor` masks phones, emails, OTPs and long numbers |
| The service reads other apps | `android:packageNames` limits it to the five supported apps |
| The agent runs unnoticed | Floating bubble with a Stop button while it works |
| The API key is stolen from storage | AES-GCM with a non-exportable Android Keystore key; backups disabled |

## The orchestrator

[`DealOrchestrator`](../app/src/main/java/club/lasttap/agent/core/DealOrchestrator.kt) owns the user-visible
state as a `StateFlow<DealState>`: `Idle → Comparing → Results → Preparing → Ready`, or `Error`.
The Compose UI, the voice ([`Speaker`](../app/src/main/java/club/lasttap/agent/voice/Speaker.kt)) and the floating bubble
all just observe that state, so they can never disagree about what is happening.

## The model

[`ClaudeBrain`](../app/src/main/java/club/lasttap/agent/llm/ClaudeBrain.kt) uses the Claude Messages API with a manual
tool-use loop:

- `effort: low`, because each step is a small decision and speed matters on a phone;
- prompt caching, because the system prompt, tools and earlier steps are re-sent every step;
- server-side refusal fallback on the Opus and Sonnet models.

The user picks Opus 5.5 (default), Sonnet 5.5 or Haiku 5.5 in Settings.

[`GeminiBrain`](../app/src/main/java/club/lasttap/agent/llm/GeminiBrain.kt) is the second provider. It calls the Gemini
`generateContent` API. The user picks Gemini 3.5 Flash-Lite (default) or Gemini Helium; both also work with a free key:

- `thinkingLevel: minimal` for Flash-Lite and `low` for Helium, for the same reason as above;
- function calling mode `ANY`, because the loop only understands tool calls;
- the model's turns are sent back unchanged, because Gemini rejects a step whose thought signature is missing;
- blocked prompts and answers become `BrainRefusedException`; there is no refusal fallback;
- rate limits are waited out (at most 60 s at a time, three times), since free keys have a low per-minute limit.

The provider is picked in Settings, and each provider has its own encrypted key.

## Testing

`app/src/test/` holds JVM unit tests. `FakeDevice` plays back a list of screens; `ScriptedBrain` replays fixed tool
calls. Together they test the loop end to end, including the safety guarantees:

```bash
./gradlew testDebugUnitTest
```

## Adding an app

1. Add a `TargetApp` in [`Model.kt`](../app/src/main/java/club/lasttap/agent/core/Model.kt).
2. Add its package to `<queries>` in the manifest and to `android:packageNames` in `res/xml/accessibility_config.xml`.
3. If its flow needs special wording, extend `Prompts.compareGoal`.
