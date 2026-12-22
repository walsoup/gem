# Gem AI proxy

Answers the app's questions with your key, so the key never ships in the APK. Runs on Cloudflare's free plan.

## Deploy

1. Make a release signing key, once. Keep it and its password backed up and out of git: without it you can't update the app.
   ```sh
   keytool -genkeypair -v -keystore release.keystore -alias gemwallet -keyalg RSA -keysize 4096 -validity 10000
   keytool -list -v -keystore release.keystore -alias gemwallet
   ```
2. In `wrangler.jsonc`, set `APP_CERT_SHA256` to the SHA256 line that prints, . It is set up for Meta's `muse-ember-1.1`; for another provider change `UPSTREAM_URL`, `MODEL`, `TOKEN_PARAM` and `REASONING_EFFORT`.
3. ```sh
   npm install
   npx wrangler login
   npx wrangler deploy
   npx wrangler secret put UPSTREAM_KEY
   ```
4. Build the app signed with that key (the `GEMWALLET_KEYSTORE` variables in the main README) and `-Pgemwallet.aiProxyUrl=https://gemwallet-ai.<you>.workers.dev`. On GitHub Actions, use the signing secrets and the repository variable `AI_PROXY_URL`.

If Google Play signs the app for you, use the certificate from Play Console instead, or list both with a comma.

## Who it answers

Only the real app on a real phone. The app makes a key in the phone's secure hardware, which signs a statement, traceable to Google, of which app made it, who signed that app and whether the system is locked and unmodified. The Worker checks that statement, Google's list of revoked keys and a one-off challenge, then gives the app a token for a week. Every question is signed with the hardware key.

Refused: scripts, emulators, modified or re-signed copies of the app, rooted phones and unlocked bootloaders, custom systems such as GrapheneOS, debug builds, and some phones from before Android 8. The app tells those people they can use their own key.

The daily count follows an id Android keeps across reinstalls. A factory reset changes it.

## Limits

Counted per UTC day, in `wrangler.jsonc`:

| Variable | Default | What it limits |
| --- | --- | --- |
| `DEVICE_DAILY` | 15 | Messages from one phone, typed or spoken |
| `GLOBAL_DAILY` | 1000 | All questions, so the most you can be billed for |

Leaked hardware keys do turn up before Google revokes them, so keep `GLOBAL_DAILY` at a number you can afford and set a spending limit with your provider.

`npm test` runs the tests. `test/devices` holds attestations from real phones, from [android/keyattestation](https://github.com/android/keyattestation) (Apache 2.0).
