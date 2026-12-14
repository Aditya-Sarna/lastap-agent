# Privacy

LastTap has no servers and no accounts. Here is everything it does with your data.

## What stays on your phone

- Your Claude API key, encrypted with a key held in the Android Keystore. It is excluded from backups and device transfers.
- Your settings (model, language).
- The activity log of the current task, in memory only. It is gone when the app closes.

## What is sent, and where

While a task runs, and only then, LastTap sends to the **Claude API** (Anthropic):

- your request, e.g. "cheapest cab to the airport";
- the text labels on screen in the app being checked, e.g. `[7] button "Auto ₹142"`.

Before sending, it masks **phone numbers, emails, OTPs and long card or account numbers** on the phone.
Addresses you ask for (like "airport") and places shown on screen are sent, because the task needs them.

Nothing is sent to anyone else. See [Anthropic's privacy policy](https://www.anthropic.com/legal/privacy) for how the API handles data.

## What LastTap can see

The accessibility service is limited in its configuration to **Uber, Ola, Rapido, Swiggy and Zomato**. Android does not
give it the screens of any other app.

## What it never does

- Press the final book / confirm / pay button.
- Type passwords or OTPs, or solve captchas.
- Change payment methods, apply wallets or subscribe to anything.
