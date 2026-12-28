# Privacy

LastTap has no servers and no accounts. Here is everything it does with your data.

## What stays on your phone

- Your Claude and Gemini API keys, encrypted with a key held in the Android Keystore. They are excluded from backups and device transfers.
- Your settings (AI provider, model, language).
- The activity log of the current task, in memory only. It is gone when the app closes.

## What is sent, and where

While a task runs, and only then, LastTap sends to the AI provider you picked in Settings,
the **Claude API** (Anthropic) or the **Gemini API** (Google):

- your request, e.g. "cheapest cab to the airport";
- the text labels on screen in the app being checked, e.g. `[7] button "Auto ₹142"`.

Before sending, it masks **phone numbers, emails, OTPs and long card or account numbers** on the phone.
Addresses you ask for (like "airport") and places shown on screen are sent, because the task needs them.

Nothing is sent to anyone else. See [Anthropic's privacy policy](https://www.anthropic.com/legal/privacy) or the
[Gemini API terms](https://ai.google.dev/gemini-api/terms) for how the API handles data. With a **free**
Gemini key, Google may use what is sent to improve its products, human reviewers may read it, and Google's terms do
not allow sending personal information. Google does not use what paid keys send to improve its products.

## What LastTap can see

The accessibility service is limited in its configuration to **Uber, Ola, Rapido, Swiggy and Zomato**. Android does not
give it the screens of any other app.

## What it never does

- Press the final book / confirm / pay button.
- Type passwords or OTPs, or solve captchas.
- Change payment methods, apply wallets or subscribe to anything.
