<img src="docs/logo.svg" width="96" alt="">

# Gem

A money tracker for Android. You write down what comes in and what goes out, and it shows you where it went. Your ledger stays on the phone: no account, no bank login, no ads.

**[Download the latest APK](https://github.com/walsoup/gem/releases/latest)** (Android 8.0 and up)

<p>
  <img src="docs/screenshots/home-light.png" width="24%" alt="Home: the balance, this month's totals, and spending as a cluster of stones">
  <img src="docs/screenshots/entry-light.png" width="24%" alt="Adding an expense with the keypad">
  <img src="docs/screenshots/insights-dark.png" width="24%" alt="Insights: this month against last month">
  <img src="docs/screenshots/plan-light.png" width="24%" alt="Plan: monthly limits and savings goals">
</p>
<p>
  <img src="docs/screenshots/welcome-light.png" width="24%" alt="The welcome screen">
  <img src="docs/screenshots/home-dark.png" width="24%" alt="Home in dark mode">
  <img src="docs/screenshots/assistant-dark.png" width="24%" alt="Ask: typing entries in plain words and asking about spending">
  <img src="docs/screenshots/settings-light.png" width="24%" alt="Settings: theme, currency, categories and PIN lock">
</p>

## What it does

- **Home** shows what you can spend, this month in and out, and each category as a stone sized by what it cost you. Tap a stone to see only its entries. Swipe an entry to delete it, with undo.
- **Insights** compares this month with the same point last month, breaks it down by category, and charts six months of money in and out.
- **Plan** holds monthly limits, savings goals and repeating entries. Money you put towards a goal is held back from your balance.
- **Ask** is an assistant you can type or talk to. Tell it about your day and it writes down what you spent; ask it how you're doing, or have it set limits, goals and repeating entries.
- **Settings** covers light, dark, true black, high contrast and wallpaper colours, a PIN with fingerprint or face unlock, hiding amounts, your own categories, and CSV export.

## The assistant

It needs an AI model. What you type or say goes to it, along with your totals, limits, goals and latest 120 entries. New entries are saved straight away with an Undo; anything else waits for your OK. Recordings can be up to 90 seconds. You choose how it connects:

- **Included** (the default): no key needed, 15 messages a day. It goes through a small [proxy](proxy/) to Meta's Model API. It only answers the official app on a phone with a locked, unmodified system.
- **Your own key:** an OpenAI, Gemini or Anthropic-style endpoint and model, with no limit from Gem. Voice needs an OpenAI or Gemini-style model that accepts audio.
- **Off:** nothing leaves the phone.

## Build it

You need JDK 21 and the Android SDK with platform 37.2.

```sh
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug
./gradlew :app:testDebugUnitTest    # logic, database and a run through the whole app
./gradlew :app:recordRoborazziDebug # screenshots of every screen, in app/build/screenshots
```

Release builds are signed with the debug key unless these are set: `GEMWALLET_KEYSTORE`, `GEMWALLET_KEYSTORE_PASSWORD`, `GEMWALLET_KEY_ALIAS`, `GEMWALLET_KEY_PASSWORD`. On GitHub Actions, add the secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

To switch on the included assistant, deploy the Worker in [`proxy/`](proxy/), then build with `-Pgemwallet.aiProxyUrl=https://...` or set `GEMWALLET_AI_PROXY_URL` (on GitHub Actions, the repository variable `AI_PROXY_URL`).

## How it's put together

Kotlin and Jetpack Compose with Material 3 Expressive (material3 1.6, still in alpha), Navigation 3, Room and WorkManager.

| Folder in `app/src/main/kotlin/com/walsoup/gemwallet` | What's in it |
| --- | --- |
| `data` | Room database, the ledger, settings, encrypted secrets, CSV |
| `domain` | Money formatting, monthly reports, schedules, stone packing |
| `ui` | One package per screen, plus shared components and the theme |
| `ai` | The assistant's client, recording and the phone's attestation |
| `work` | Posts repeating entries in the background |

The Worker behind the included assistant is in `proxy/`. Amounts are stored as whole hundredths, never as floating point.

## Licence

[MIT](LICENSE). The typeface is Google Sans Flex under the [SIL Open Font License](app/src/main/res/raw/google_sans_flex_ofl.txt). Icons are Material Symbols, Apache 2.0.
