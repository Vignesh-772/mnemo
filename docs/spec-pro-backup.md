# Mnemo: Pro, theme store, ads (M5) and Drive backup (M6)

This extends `docs/spec.md`, and the same rules apply. Android ships each milestone
first; iOS mirrors it.

## M5.1 Products and entitlements

| What | Play | App Store |
|---|---|---|
| Pro, monthly | Subscription `pro_monthly`, base plan `monthly` (auto-renewing, 1 month), offer `trial-7d` (7-day free trial, eligibility: new customers) | `in.vickyapp.mnemo.pro_monthly` in subscription group "Mnemo Pro", with a 1-week free introductory offer |
| Exclusive theme | One-time product `theme_<id>`, never consumed | Non-consumable `in.vickyapp.mnemo.theme_<id>` |

**Product ids.** `themes.json` `productId` holds the Play id. The App Store id is
always `in.vickyapp.mnemo.` + that id.

**Suggested prices** (the owner sets them in the consoles): Pro ₹149 / $2.99 a
month; exclusive themes ₹49 / $0.99.

**`Entitlements`** has three fields:
- `isPro`: true while subscribed, in the trial, or in a grace or account-hold period.
- `ownedProducts`: a set of product ids.
- `checkedAt`: when the stores were last asked.

How each platform fills it:
- **Android:**
  - Query purchases (SUBS and INAPP) at launch and on foreground.
  - Acknowledge any unacknowledged `PURCHASED` purchase. Pending purchases grant nothing.
  - Cache the result in DataStore, so Pro keeps working offline. Trust the cache
    for up to 7 days since `checkedAt`; after that it lapses to free until the
    stores answer.
- **iOS:**
  - Read `Transaction.currentEntitlements` (verified transactions only) and
    listen to `Transaction.updates`.
  - StoreKit already works offline, so no extra cache is needed.

**Not wired yet:** server-side verification arrives with M7 and is used only by
server features (insights).

## M5.2 What Pro unlocks

| Feature | Free | Pro |
|---|---|---|
| Themes | `free` tier | `free` and `pro` tiers. `paid` themes need their product, even with Pro |
| Journal fonts | System, Atkinson Hyperlegible | All of `fonts-pro/` |
| Wallpapers | None | All of `wallpapers/`, plus the user's own photo (system photo picker, stored app-private) |
| Notification sound | `chime` | `bell`, `harp`, `marimba`, `wind`, `piano`, `drop` |
| Voice note length | 3 min | 30 min |
| Ads | Shown when enabled | Never |

**Locked items behave like this:** tapping a locked item opens a live preview
(the theme applied to a sample entry) with "Unlock with Pro". That button opens
the paywall.

## M5.3 Paywall

- **Android:** a Compose screen.
  - A hero, then the benefits from `spec.md` §8.
  - The price comes from `ProductDetails`. With the trial offer it reads "Start
    your 7-day free trial, then ₹149/month"; without it, "Subscribe for ₹149/month".
  - Restore purchases, plus links to the terms and the privacy policy.
  - Cancelling is the Play subscription centre:
    `https://play.google.com/store/account/subscriptions?sku=pro_monthly&package=in.vickyapp.mnemo`.
- **iOS:** `SubscriptionStoreView(groupID:)`, with marketing content (hero and
  benefits), `.storeButton(.visible, for: .restorePurchases)` and the policy links.
- **When `paywall_enabled` is false,** locked items still show "Pro is coming
  soon", as in M2.

## M5.4 Theme store

- Settings → Appearance → **Theme Store**. A grid with sections Free · Pro · Exclusive.
- **Each card** shows a wallpaper thumbnail (or the background colour), three
  palette dots, an "Aa" sample in the display font, and the name. Badges: "Pro",
  the price, or "Owned".
- **Buying:** an exclusive theme goes through the platform purchase flow. iOS
  may use `ProductView` inside the card.
- **Rewarded trial:** "Try for 24 h" appears when ads are on and the user isn't Pro.
  - It shows a rewarded ad. On reward, set `theme_trial_until = now + 24h` and
    `theme_trial_id`.
  - When the trial expires, the app falls back to the last theme the user owned.

**Exclusive themes to add to `themes.json`** (tier `paid`):

| id | Name | Wallpaper | Fonts (display / body) | productId |
|---|---|---|---|---|
| `vintage` | Vintage Letter | `kraft` | `courierprime` / `courierprime` | `theme_vintage` |
| `starlight` | Starlight | `starry` | `fraunces` / system | `theme_starlight` |
| `watercolor` | Watercolor | `watercolor` | `caveat` / `nunito` | `theme_watercolor` |
| `notebook` | Lined Notebook | `lined` | `patrickhand` / `patrickhand` | `theme_notebook` |

The Android agent adds these four entries, with token sets derived from the
nearest existing theme. That is the only edit to `themes.json` in M5.

**Wallpapers** sit behind the Timeline and the Editor. Cards keep the `surface`
colour at 92% opacity, so text contrast doesn't depend on the wallpaper.

## M5.5 Sounds

- **Android:** `res/raw/<id>.wav`. Each sound has its own notification channel,
  `reminders_<id>`, created on first use. Channels can't change their sound
  after creation; that is why there is one per sound.
- **iOS:** bundle the `.caf` files and use `UNNotificationSound(named:)`.

## M5.6 Ads (Google Mobile Ads, with UMP consent)

Ads show only when all of these hold:
- `ads_enabled` is true;
- the user isn't Pro;
- at least `ads_grace_days` have passed since first launch;
- the UMP consent flow has completed. Request consent once at launch, after the
  onboarding gate; never during onboarding.

Placements:
- **Native ad card** in the Timeline after every `ads_feed_interval` entries,
  never as the first item. It is styled like an entry card and labelled
  "Sponsored", with the AdChoices icon left in place.
- **Rewarded** only: "Try a premium theme for 24 h".
- Nowhere else. No interstitials, no app-open ads, and no ads in the editor,
  onboarding, lock screen or paywall.

**iOS:** no ATT prompt. Add `GADApplicationIdentifier`, `SKAdNetworkItems`
(Google's list) and `NSUserTrackingUsageDescription` (absent; we never ask).

**Test ids** (Google samples) are used until the AdMob app exists:

| | Android | iOS |
|---|---|---|
| App id | `ca-app-pub-3940256099942544~3347511713` | `ca-app-pub-3940256099942544~1458002511` |
| Native | `ca-app-pub-3940256099942544/2247696110` | `ca-app-pub-3940256099942544/3986624511` |
| Rewarded | `ca-app-pub-3940256099942544/5224354917` | `ca-app-pub-3940256099942544/1712485313` |

Keep these ids in one config object per platform.

**When ads ship,** update `docs/store/declarations.md`: Ads → Yes; Advertising
ID → Yes; and in Data safety, Device or other IDs are shared with AdMob for
advertising.

## M6 Google Drive backup (end-to-end encrypted)

### Storage
Backups live in the user's Drive **appDataFolder** (scope
`https://www.googleapis.com/auth/drive.appdata`). It holds three kinds of file:
- `mnemo-backup.json`, the header, in plaintext.
- `mnemo-entries.bin`, the encrypted entries.
- `audio-<clipId>.bin`, one encrypted file per audio clip. Each is uploaded
  once, skipped when already present, and deleted when its clip is gone.

### Keys
- **BK, the backup key:** 32 random bytes, created when backup is first set up.
  It is kept on the device in the Keystore-wrapped store (Android) or the
  Keychain (iOS, `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`).
- **Password mode:** `KEK = PBKDF2-HMAC-SHA256(password UTF-8, salt 16 B,
  iterations, 32 B)`, with iterations 600000. The password must be at least 8
  characters.
- **Key mode:** the user writes down a 64-hex-digit key, and `KEK = those 32
  bytes` (kdf `"raw"`). This is WhatsApp's "64-digit key".
- **wrappedKey** = `AES-256-GCM(KEK, nonce, BK, aad = "mnemo-backup-v1|key")`.

### Encryption
Every blob is AES-256-GCM with a random 12-byte nonce. The stored form is
`ciphertext ‖ 16-byte tag`. The AAD binds the purpose:
- the entries: `"mnemo-backup-v1|entries"`;
- an audio clip: `"mnemo-backup-v1|audio|<clipId>"`.

### Entries plaintext
`DEFLATE-raw(UTF-8 JSON)` (RFC 1951, no zlib or gzip header: what iOS `NSData.compressed(using: .zlib)` and Android `Deflater(level, true)` produce) of `{"entries": [Entry, …], "settings": {theme_id, font_id,
appearance, reminder_enabled, reminder_time, on_this_day_enabled}}`.
- Entry JSON uses the field names from `spec.md` §3.
- `audio` items carry `{id, fileName, durationMs, createdAt}`.
- Unknown fields are ignored on import, so newer backups restore on older apps.

### Header
```json
{"format": "mnemo-backup", "version": 1, "createdAt": 0, "app": "android|ios", "appVersion": "1.0.0",
 "kdf": {"name": "PBKDF2-HMAC-SHA256|raw", "iterations": 600000, "salt": "<b64>"},
 "wrappedKey": {"nonce": "<b64>", "data": "<b64>"},
 "entries": {"nonce": "<b64>", "sha256": "<hex of the stored blob>"},
 "audio": [{"id": "<clipId>", "nonce": "<b64>", "size": 0}]}
```

### Conformance
`tools/backup_ref.py` generates `shared-assets/backup-vectors.json`: fixed
inputs, and the expected header and blobs. Both apps' unit tests must:
1. derive the vector's KEK and unwrap BK;
2. decrypt and inflate each blob, and compare the JSON **semantically**. The
   two platforms' deflaters and JSON writers produce different bytes, so byte
   equality is never asserted on compressed or serialised data;
3. re-encrypt the vector's exact plaintext bytes with its fixed nonce and get
   the same ciphertext.

Never hand-edit the vectors; change the script and regenerate.

### Flow
- **Settings → Backup:**
  - Connect Google Drive. Android uses `Identity.getAuthorizationClient`; iOS
    uses GoogleSignIn-iOS with `additionalScopes`.
  - Set the password or show the key; the user must type it back once.
  - Frequency: Daily, Weekly (default) or Off; manual "Back up now".
  - "Wi-Fi only" (default on) and "Include voice recordings" (default on).
  - Shows the last backup time and size.
- **Scheduling:** Android uses a WorkManager periodic job (unmetered when Wi-Fi
  only, battery not low). iOS uses a `BGProcessingTask` (best effort), plus a
  backup attempt whenever the app goes to the background and a backup is due.
- **Restore:** offered on onboarding page 1 ("Restore from Google Drive") and
  in Settings.
  1. Sign in and read the header. Ask for the password or key, then verify it by
     unwrapping BK. A wrong password gets a clear error, and nothing is written.
  2. Download, verify the sha256, decrypt and import, merging by `id`; the newer
     `updatedAt` wins.
  3. Fetch audio lazily.
  4. Set `restored = true`, then `onboarding_completed`.
- **Never** log tokens, passwords, keys or content. On sign-out, delete the
  local access token, but keep BK.

### Owner's console steps (from the M6 brief)
- On the OAuth consent screen: External, Testing, scope `drive.appdata`, with the
  owner as a test user.
- An Android OAuth client for package `in.vickyapp.mnemo`, with each SHA-1: debug,
  upload, and Play App Signing.
- An iOS OAuth client for bundle id `in.vickyapp.mnemo`, then re-download the
  `GoogleService-Info.plist`.
