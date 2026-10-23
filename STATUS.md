# Status

| When (IST) | Milestone | Result |
|---|---|---|
| 24 Oct 00:05 | M0 guardrails | Usage gate, disk guard (40 GB free), git, XcodeGen. Week 31%. |
| 24 Oct 00:20 | M1 spec | `docs/spec.md`, themes, icon, privacy page, store declarations, Remote Config template. |
| 24 Oct 00:20 | M3 (part) | Firebase `mnemo-vickyapp` + Android/iOS apps; Play upload key in secrets (committed locally, not pushed). Upload SHA-1 `81:39:1D:36:CA:25:F5:E1:60:35:B0:53:49:63:0D:2A:8A:82:80:15`. |
| 24 Oct 00:50 | M3 consoles | Firebase Hosting `https://mnemo-vickyapp.web.app/privacy` + Remote Config v1 live. Play app "Mnemo: Voice & Memory Diary" (Play id 4974237359339115751, account vickyapp.in), testers list "Owner", 9/10 App content sections saved (content rating left: IARC needs the owner's email + terms). App Store Connect app Apple ID 6826364676, SKU `mnemo-ios`; App ID `in.vickyapp.mnemo` registered under Team J52ZSQ2DD2. |
| 24 Oct 01:10 | M3 grants | Play: `play-publisher@chessmate-35e7d` has "Release apps to testing tracks" on Mnemo only (API may 403 for up to 24 h). TestFlight internal group "Owner" (automatic distribution). ASC API key **not created**: needs the Account Holder to click "Request Access" (Apple API terms) — owner step, or sign in to Xcode 26 instead. |
| 24 Oct 01:25 | M2 iOS | SwiftUI app builds on Xcode 16.4 (Firebase 12.19.3; 13.x needs Xcode 26.2). 218 unit tests pass on the iOS 18.6 simulator, 0 skipped. Smoke test passed: onboarding, Skip, relaunch; typed entry with location in timeline, calendar, search; reminder scheduled; min build 999 forces update. `tools/ios_release.sh` written, `--check` passes, not run (needs Xcode 26 and an ASC key). Not verified: microphone capture (the headless simulator's audio times out), tapping a notification banner. |
| 24 Oct 02:00 | M5 iOS | Pro and ads on iOS, test ids only. StoreKit 2 entitlements (`Mnemo.storekit`: $2.99 monthly with 1 week free, four $0.99 themes), `SubscriptionStoreView` paywall, Theme Store (Free, Pro, Exclusive), Pro gating of themes, fonts, wallpapers, sounds and 30-min voice, Google Mobile Ads 13.3.0 + UMP 3.1.0 (newer need Xcode 26.2). 302 tests pass, 0 failed; `ios_release.sh --check` passes. Simulator smoke passed: paywall shows $2.99 and the free week, purchase unlocks Rose Garden, Vintage Letter bought and applied with its wallpaper, test native ad in the timeline, rewarded ad starts the 24 h trial. Not exercised: own-photo picker, mic capture, iOS 26 look. |
| 24 Oct 02:20 | M2 Android | Compose app builds (AGP 9.4.1, Kotlin 2.4.21; compileSdk 37 with targetSdk 36, because the current AndroidX requires API 37). 127 unit tests pass, lint clean. Smoke test passed on an API 37 emulator: onboarding, Skip, relaunch; typed entry with location in timeline, calendar, search; reminder alarm (10 min window); min 999 forces update. Signed AAB versionCode 1 at `android/app/build/outputs/bundle/release/app-release.aab`, upload SHA-1 verified by `tools/android_release.sh 1`. Not verified: speech-to-text with real speech, Play in-app update and review. |
| 24 Oct 02:37 | M3 consoles 2 | Internal testing **not rolled out**: Play has an empty draft release only, because the 11.3 MB AAB is over the 10 MB cap of the browser file-upload tool (owner: drag `app-release.aab` into the draft release, then roll out). Opt-in link: none yet (Copy link stays disabled until the release is live). App signing SHA-1 `B3:70:B4:F3:8F:48:87:30:39:8F:19:FE:69:53:36:1D:71:51:2E:FF`. Firebase: app signing, upload and debug SHA-1s registered; Google sign-in enabled; Cloud: Drive API on, consent screen External/Testing with `drive.appdata`, 3 Android + iOS + Web OAuth clients; config files refreshed (e019564). Play products blocked: Monetize needs a Google Payments merchant account. |
| 24 Oct 02:50 | M3 rollout | Internal testing **rolled out** (supersedes the 02:37 row): `android/mnemo-v1-arm.aab` (ARM only, 9.1 MB, 1 (1.0.0)) is live on the internal track, "Available to internal testers", Not reviewed, temporary app name `in.vickyapp.mnemo (unreviewed)`, testers list "Owner". Opt-in link: https://play.google.com/apps/internaltest/4701571495520576855 . App signing SHA-1 `B3:70:B4:F3:8F:48:87:30:39:8F:19:FE:69:53:36:1D:71:51:2E:FF`. |
| 24 Oct 02:50 | M4 Android | **Live on Play internal testing**: versionCode 1 (1.0.0, ARM-only build of core commit `a6cc298`, 9.09 MB). Opt-in: https://play.google.com/apps/internaltest/4701571495520576855. Play API works for `play-publisher@chessmate-35e7d` (needs `SSL_CERT_FILE=/etc/ssl/cert.pem` with python.org Python); later builds upload by API. |
| 24 Oct 03:25 | M6 iOS | End-to-end encrypted Drive backup, checked against the shared vectors: PBKDF2 (CommonCrypto) and AES-256-GCM (CryptoKit) only, raw DEFLATE, backup key in the Keychain, GoogleSignIn-iOS 10.1.0 with `drive.appdata` and URLSession REST, Settings → Backup, restore from onboarding and Settings, a `BGProcessingTask` plus an attempt on backgrounding. 366 tests pass, 1 skipped (the real Keychain needs a signed host); vectors pass in password and raw-key mode. Simulator smoke passed: Backup screen, password validation, wrong password rejected with nothing written, debug export and import restored the 30 seeded entries. **Not run: the real Drive round trip, Google sign-in to the end and the real Keychain; they need the owner's device.** |
| 24 Oct 03:31 | M5 Android | Pro, Theme Store, sounds, wallpapers and ads, test ids only. Play Billing behind an interface with a fake (`pro_monthly` base plan `monthly` with offer `trial-7d`, one-time `theme_*`; purchase, acknowledge, restore, entitlements cached 7 days, "Pro is not available yet" state), paywall, Pro gating of themes, 8 fonts, 8 wallpapers plus the person's own photo (system Photo Picker, copied app-private), 6 sounds on `reminders_<id>` channels and 30-min voice, Theme Store (Free, Pro, Exclusive) with the 24 h rewarded trial, Google Mobile Ads 25.5.0 + UMP 4.0.0 (native card after every `ads_feed_interval` entries, never first or last; UMP only when ads would show; ad privacy settings row where required). 226 unit tests pass, lint clean. Smoke test on an API 37 arm64 emulator: paywall unavailable state, Pretend Pro unlocks a Pro theme, font, wallpaper, own photo and sound (notification posted on `reminders_harp`), with ads_enabled on and grace 0 a test native ad shows in the Timeline and the test rewarded ad grants the 24 h trial. Not testable off Play: real purchases and the trial offer. ARM-only. Signed AAB versionCode 2 (16 MB) at `android/app/build/outputs/bundle/release/app-release.aab`, signer SHA-1 `81:39:1D:36:CA:25:F5:E1:60:35:B0:53:49:63:0D:2A:8A:82:80:15`. Store declarations updated (Ads yes, Advertising ID yes). |
| 24 Oct 03:54 | M5 Play app content | Play App content updated for the ads build (versionCode 2): Ads = Yes; Advertising ID = Yes (Advertising or marketing). Data safety: added Approximate location and App interactions (collected and shared, required, not ephemeral) and AdMob sharing on Diagnostics and Device or other IDs, purposes Advertising or marketing, Analytics, Fraud prevention (AdMob's disclosure lists all three); existing crash log, diagnostics and device ID collected answers unchanged. Saved in Publishing overview, **not sent for review**. |
| 24 Oct 04:11 | M6 Android | End-to-end encrypted Drive backup, matching iOS: platform crypto only (`SecretKeyFactory` PBKDF2WithHmacSHA256, AES/GCM/NoPadding with AAD, raw `Deflater`/`Inflater`), backup key wrapped by an Android Keystore key beside the DB key, Drive REST v3 over `HttpURLConnection` in `appDataFolder` (no PATCH, no Google API client library), Google authorization via `Identity.getAuthorizationClient` for `drive.appdata`, WorkManager periodic job (unmetered when Wi-Fi only, battery not low), Settings → Backup (password or 64-digit key, Daily/Weekly/Off, Wi-Fi only, include voice, last backup), restore from onboarding page 1 and Settings with lazy audio, another phone's backup never overwritten without confirmation, raw-key header `kdf {raw, 0, ""}`. 312 unit tests pass, lint clean, including the shared vectors (KEK, both unwrap modes, entries and audio decrypt, byte-identical re-encryption, wrong password rejected) and an engine run against a local Drive stand-in. Smoke test on an API 37 arm64 emulator: Backup screen, password validation, debug export then delete-all then import restored 30 entries, a wrong password wrote nothing, and the export decrypts in the Python reference; Google's sign-in prompt appears and cancelling is clean. Not verified: a real Drive round trip (the emulator has no Google account). Signed AAB versionCode 3 (16 MB, not uploaded) at `android/app/build/outputs/bundle/release/app-release.aab`, signer SHA-1 `81:39:1D:36:CA:25:F5:E1:60:35:B0:53:49:63:0D:2A:8A:82:80:15`. |
| 24 Oct 04:10 | M6 Android + upload | Encrypted Drive backup on Android (312 unit tests, shared vectors pass, Android export decrypts in the Python reference). **versionCode 3 live on Play internal testing** (uploaded by API). Secrets repo pushed. Week 44%. |

## Morning report (24 Oct)

**Android: done and live.** Install from https://play.google.com/apps/internaltest/4701571495520576855 (signed in as vigneshsrinivasan772@gmail.com). versionCode 3 has everything through M6: onboarding, typed and voice notes with transcription, places, timeline, calendar, search, reminders and "On this day", app lock, themes, Crashlytics and Remote Config, forced and in-app updates, review prompt, Pro paywall and gating, the Theme Store, wallpapers, fonts and sounds, ads (test ids, off by default in Remote Config) and end-to-end encrypted Google Drive backup.

**iOS: code done, upload tomorrow.** M2, M5 and M6 are built and tested on the simulator (366 tests). Record, reminders, purchases (StoreKit test config), ads (test ids) and backup format are smoke-tested; mic capture and a real Drive round trip need your iPhone.

**Not started: M7** (server `mnemo` app for AI insights and receipt verification). It builds on cook's server work, which is still uncommitted in `chessmate-cook` and edits the same files.

### Your steps
1. **iOS upload**:
   - Update macOS and install Xcode 26.
   - Run `sudo xcodebuild -license accept && sudo xcodebuild -runFirstLaunch`.
   - In App Store Connect → Users and Access → Integrations, click **Request Access** for the API. Then either create a Team key "mnemo-ci" (Admin) or sign in to Xcode with your Apple ID.
   - Then `tools/ios_release.sh` archives and uploads to the TestFlight group "Owner".
2. **Play payments**:
   - Set up the Google Payments merchant account (Play Console → Monetize).
   - Then create `pro_monthly` (base plan `monthly`, offer `trial-7d`) and `theme_vintage`, `theme_starlight`, `theme_watercolor` and `theme_notebook`.
3. **Play listing**:
   - Content rating (IARC asks for your email and terms).
   - Store listing (title, descriptions, 512 icon, feature graphic, screenshots), category and contact details. Until then testers see a temporary name.
4. **App Store**:
   - EU trader status.
   - The Paid Apps Agreement with banking and tax, then the "Mnemo Pro" subscription group and theme products.
5. **AdMob**:
   - Create the AdMob apps.
   - Replace the test ids (Android `AdsConfig` plus the manifest; iOS `AdsConfig` plus `ios/project.yml`).
   - Then set Remote Config `ads_enabled` to true.
6. **Server (M7)**:
   - Commit cook's server work.
   - Then Mnemo's `/mnemo/v1` app can be built on it.
   - Deploy only with your OK, because every deploy restarts carrom and cook.
7. **Google sign-in**: the OAuth consent screen is in Testing, so only you can sign in and tokens expire after 7 days. Switch it to In production before a public release; `drive.appdata` is non-sensitive.
8. **Confirm** `ITSAppUsesNonExemptEncryption = NO`, the privacy policy at https://mnemo-vickyapp.web.app/privacy, and `docs/store/declarations.md`.
9. **Emulator `Pixel_9`**:
   - Its emulator process is stuck; restart the Mac or kill it.
   - Then run `adb shell settings delete global sys_storage_threshold_max_bytes` and the same for `sys_storage_threshold_percentage`.

### Verify on real devices
- Speech-to-text with real speech.
- A Drive backup and restore round trip.
- Play in-app update and review.
- A Crashlytics test crash (Debug → Crash now).
- Purchases, once the products exist.
