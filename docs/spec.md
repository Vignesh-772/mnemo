# Mnemo: product and engineering spec (v1)

`android/` and `ios/` each implement this file on their own, using native
components. Neither app has code in common with the other. If this file and
the code disagree, fix one of them in the same change.

## 1. Product

Mnemo is a private diary.
- Everything lives on the phone and works offline.
- Nothing leaves the phone unless the user turns on one of two things: Google
  Drive backup (end-to-end encrypted, M6) or AI insights (opt-in, M7).

## 2. Identity and toolchain

- **Name and ids:** the app name is "Mnemo". The package and bundle id is
  `in.vickyapp.mnemo`. The version name is `1.0.0`; release scripts set the build
  number.
- **Android:** minSdk 26, compileSdk and targetSdk 36. Kotlin 2.x, Jetpack
  Compose with Material 3, one Activity, Navigation Compose, and manual DI
  through an `AppContainer`.
- **iOS:** deployment target 17.0, Swift language mode 5, SwiftUI with
  Observation.
  - The project is generated from XcodeGen `ios/project.yml`.
  - Signing uses Team **J52ZSQ2DD2**, automatic. Never `7R77RY245J`.
  - The code must build with Xcode 16.4 now and with Xcode 26 later. Use no
    iOS 26-only API without an `#available` check.

## 3. Data model

**Entry**

| Field | Type | Notes |
|---|---|---|
| `id` | string, UUIDv7 | Generated on the device |
| `createdAt`, `updatedAt` | int64, ms UTC | |
| `entryDate` | string `yyyy-MM-dd` | The local day the memory belongs to. Defaults to today; the user can edit it |
| `title` | string? | |
| `body` | string | Plain text. May be empty if the entry is audio only |
| `mood` | int? 1–5 | 5 😄 great, 4 🙂 good, 3 😐 okay, 2 😔 low, 1 😢 bad |
| `tags` | [string] | Lowercase, no `#` |
| `location` | object? | `{lat, lng, accuracyM, placeName, locality, country}` |
| `audio` | [AudioClip] | `{id, fileName, durationMs, createdAt}`. Files are AAC `.m4a` in an app-private `audio/` directory |
| `source` | `"typed"` or `"voice"` | |
| `starred` | bool | |

Deleting an entry deletes its audio files.

**Settings** (key, then default)
- `onboarding_completed` false; `first_launch_at` (ms, set on first launch); `restored` false.
- `reminder_enabled` false (set to true if the user opts in during onboarding);
  `reminder_time` "21:00"; `on_this_day_enabled` true.
- `keep_audio_default` true; `voice_locale` (device locale); `auto_location` false.
- `app_lock_enabled` false; `app_lock_timeout_s` 60; `hide_in_recents` false (Android only).
- `theme_id` "paper"; `appearance` "system" (or "light" / "dark"); `font_id` "system".
- `crash_reports_enabled` true.
- `review_last_prompt_at` null; `update_soft_prompt_at` null.
- `debug_overrides` (debug builds only).

## 4. Navigation and screens

Bottom navigation: **Timeline · Calendar · Search · Settings**. On Android this
is a `NavigationBar`; on iOS a `TabView`. The Timeline has two primary actions:
**Write** (FAB on Android, toolbar `+` on iOS) and **Speak** (mic).

**4.1 Onboarding (new users only).** A pager with 4 pages. Every page has Skip;
the buttons read Continue, and Get started on the last page.
1. **"Your memories, only yours."** Everything stays on this phone, encrypted.
   Nothing is uploaded unless you choose.
2. **"Speak or type."** Talk, and Mnemo writes it down. Keep the recording if
   you like.
3. **"A gentle nudge."**
   - A time picker (default 21:00) and a "Turn on reminders" button. The button
     asks for notification permission: `POST_NOTIFICATIONS` on Android 13+, and
     `UNUserNotificationCenter` authorization on iOS.
   - "Not now" is fine.
4. **"Keep them safe."** "Back up to your own Google Drive, encrypted so only
   you can open it. You'll find it in Settings → Backup." The button reads
   "Start writing".

When onboarding finishes or is skipped, set `onboarding_completed`. Then show a
one-time coach mark on Speak: "Tap to speak your first memory".

**4.2 Timeline (home).**
- Reverse-chronological, grouped by `entryDate`, with sticky headers: "Today",
  "Yesterday", or "Thu, 23 Oct".
- **Cards** show: time, title (or the first line), a 2-line excerpt, the mood
  emoji, a place chip, a mic icon if there is audio, and the star.
- **"On this day" card** at the top when entries exist for today's month and day
  in past years.
- **Empty state:** an icon and "Write your first memory".
- **Gestures:** tap opens the detail. A swipe or long-press offers star or
  delete; delete has a confirm or undo.

**4.3 Editor.** Full screen, with these fields:
- **Date chip:** opens the native date picker.
- **Mood row:** 5 emoji.
- **Title:** optional, in the display font.
- **Body:** multi-line and grows with its content.
- **Location chip:** shows "Add place" until used.
  - Tapping it asks for when-in-use, coarse location, reverse-geocodes, and
    shows `placeName · locality`.
  - Tapping again offers remove or rename.
  - If `auto_location` is on, the location is filled when the editor opens.
- **Tags:** shown as chips.
- **Mic button:** opens the voice sheet.

Save is in the top bar. Back saves a non-empty entry and silently discards an
empty one.

**4.4 Voice sheet.** A bottom sheet on Android; a `.sheet` at medium detent on iOS.
- **Controls:** a large record button, a live level meter, a live transcript, a
  timer, a speech-language chip, and a "Keep recording" toggle (default
  `keep_audio_default`).
- **Language chip:** shows `voice_locale`; tapping it (not while recording) lists
  the recognizer's languages. A pick applies to this recording and becomes the
  new `voice_locale`.
- **Stop** appends the transcript to the body as a new paragraph. If the toggle
  is on, it also attaches the audio clip.
- **Free limit:** 3 minutes per recording, with a gentle stop. Pro raises this
  to 30 minutes in M5.
- **Android:**
  - API 33+: `AudioRecord` (16 kHz mono PCM16) feeds two consumers:
    - an AAC encoder (`MediaCodec` plus `MediaMuxer` → `.m4a`) when keeping the audio;
    - `SpeechRecognizer`, via `EXTRA_AUDIO_SOURCE` (a ParcelFileDescriptor
      pipe), with `EXTRA_AUDIO_SOURCE_*`, `EXTRA_PARTIAL_RESULTS` and
      `EXTRA_SEGMENTED_SESSION`.
  - Use `SpeechRecognizer.createOnDeviceSpeechRecognizer` when
    `isOnDeviceRecognitionAvailable` (API 31+).
  - **Offline first, then online.** The default recognizer is asked for
    `EXTRA_PREFER_OFFLINE`, which means offline *only*: without the language
    pack Google's service fails at once with error 13 (seen on an Android 11
    Oppo). On any error the take falls back in this order: on-device recognizer
    → default recognizer offline → default recognizer online → give up.
    "No match" and "speech timeout" only end a session; it restarts. A missing
    pack (errors 12/13) sends that locale straight online for 7 days.
  - **Below API 33** the recognizer can only hear the live microphone, and our
    own `AudioRecord` next to it makes the speech service hear silence (the phone
    gives the microphone to the app on screen). Google's service never calls
    `onBufferReceived` either. So the keep toggle chooses between two modes:
    - **Keep recording on** (the default): Mnemo records with its own
      `AudioRecord` into the AAC file, with no live text and no beeps. The sheet
      says "Text appears after you stop". After Stop the clip is attached, and
      it is transcribed on the phone by Whisper (§12). The text is appended to
      the body as a new paragraph once it is ready: into the open editor, or
      into the saved entry if the editor has closed by then.
    - **Keep recording off:** plain `SpeechRecognizer` dictation, with live text
      and no audio.
  - **Beeps (below API 33, dictation):** Google's service beeps whenever it starts or stops
    listening, which in dictation is at every pause, and it ignores the
    silence-length extras. Mnemo mutes `STREAM_NOTIFICATION` for the take, unless
    the user had muted it. It unmutes 1 s after the take ends, as soon as the
    activity pauses (ColorOS freezes background apps at once), and at the next
    launch after a crash (a flag in SharedPreferences).
  - **Dictation that gives up** hands the microphone back. The rest of the take
    is then recorded by our own capture, so it is kept as audio.
- **iOS:** an `AVAudioEngine` input tap feeds two consumers:
  - `SFSpeechAudioBufferRecognitionRequest`, with `shouldReportPartialResults`,
    and `requiresOnDeviceRecognition` set when the recognizer supports it;
  - an `AVAudioFile` (AAC `.m4a`) when keeping the audio.
  - **Pauses:** since iOS 17 a recognition task can finish an utterance at a
    pause without reporting `isFinal`; its next result then holds only the new
    words. A finished utterance is committed when a result carries
    `speechRecognitionMetadata`, or when a result plainly starts a new utterance
    (it is shorter than the last one and shares none of its opening words), so
    what was said before a pause is never replaced.
- **Language:** `voice_locale`. Settings offers the recognizer's supported
  locales and must include en-IN, en-US, ta-IN and hi-IN when available.
- **Nothing is ever lost.** If transcription fails or is unavailable, keep the
  audio regardless of the toggle, and put "Voice note" in the body.

**4.5 Entry detail.**
- **Shows:** date, mood, place, title, the body (selectable), audio players
  (play/pause, scrubber, duration) and tags.
- **Actions:** edit, star, share as text (system share sheet) and delete.

**4.6 Calendar.**
- A month view that marks days with entries; the dot is tinted by mood.
- Tapping a day lists that day's entries.
- iOS uses `UICalendarView` with decorations, through `UIViewRepresentable`.
  Android uses a month grid with previous and next.

**4.7 Search.**
- Full-text search over title, body, tags and placeName.
- Filters: mood, has audio, starred.
- Android uses Room FTS4. iOS loads the entries and filters with `localizedStandardContains`.

**4.8 Settings.**
- **Reminders:** daily reminder toggle and time; "On this day" toggle;
  notification sound (Pro, locked).
- **Appearance:**
  - System, Light or Dark.
  - Theme: a grid of swatches, where Pro themes show a lock.
  - Font: Pro, locked except "System" and "Atkinson Hyperlegible".
  - Wallpaper: Pro, locked.
- **Voice:** keep recordings by default; voice language.
- **Privacy & security:**
  - App lock (biometric or device credential), and "Lock after" (immediately,
    1 min or 5 min).
  - Hide content in app switcher. On Android this is `FLAG_SECURE`; on iOS it is
    the blur, which is always on while app lock is on.
  - Tag location automatically.
  - Share crash reports, which toggles Crashlytics collection.
- **Backup & export:**
  - Google Drive backup (M6, `docs/spec-pro-backup.md`).
  - "Export as text": share a `.txt` of all entries. This is always free.
- **Mnemo Pro:** opens the paywall.
- **About:**
  - Version and build.
  - Rate Mnemo, which opens the store listing.
  - Privacy policy, at `https://mnemo-vickyapp.web.app/privacy`. The final URL
    comes from M3; keep it in one constant.
  - Open-source licences, rendered from `shared-assets/licenses.md`.
- **Debug (debug builds only):**
  - Remote Config overrides: min and recommended version, and `paywall_enabled`.
  - Crash now; Reset onboarding; Seed 30 sample entries spread over the last 400 days.
  - Show pending notifications.

**4.9 Paywall (placeholder until M5).**
- Shows a hero, then the Pro benefits from §8.
- The CTA is disabled and reads "Start 7-day free trial · coming soon".
- Pro-locked controls open this paywall when `paywall_enabled` is true.
  Otherwise they show a small "Pro is coming soon" sheet.
- **No Pro surface while Pro can't be had.** Pro can be had when
  `paywall_enabled` is on, or when a Pro day can be earned (ads are on, see
  `spec-pro-backup.md` M5.4). Otherwise, with nothing bought and no Pro day
  running, the app hides every Pro surface: the Mnemo Pro row, the Pro and
  Exclusive theme sections (the Theme Store is then titled "Themes"), Pro fonts
  and sounds, and the Wallpaper row. App Review rejects "coming soon"
  placeholders (guideline 2.1). On iOS, while the paywall is off, exclusive
  themes show an "Exclusive" badge with no Buy button or price. Done on iOS;
  Android still shows the "coming soon" sheet.
- **With the paywall off and a Pro day available,** a Pro-locked control opens
  the Pro day sheet instead of "coming soon": "Try Mnemo Pro", "Watch a short
  ad to unlock every Pro feature for 24 hours.", **Watch ad** and Not now.

**4.10 Updates.**
- **Forced update:** a full-screen, non-dismissible screen.
  - Title "Update required"; the body is `update_message`, or the default "This
    version of Mnemo is no longer supported. Update to keep writing."
  - **Update** button, on Android: an IMMEDIATE in-app update, falling back to
    `market://details?id=in.vickyapp.mnemo`, then the https Play URL. Back exits
    the app.
  - **Update** button, on iOS: opens `itms-apps://apps.apple.com/app/id<id>`,
    with the id from Info.plist key `MnemoAppStoreID`. Fall back to the App Store
    search URL while it is empty.
- **Soft update:** "A new version of Mnemo is available", with Update and Later.
  Later snoozes for 3 days.
  - Android uses a FLEXIBLE in-app update. When it is downloaded, a snackbar says
    "Update ready" with a Restart action.

**4.11 Lock screen.** When app lock applies, the app shows a cover. The
biometric prompt starts automatically, and there is an Unlock button.

## 5. Rules

These are pure functions, each with unit tests named after the rule they protect.

- **`OnboardingDecider.shouldShow`**(completed, entryCount, restored) =
  `!completed && entryCount == 0 && !restored`.
- **`ReviewPolicy.shouldPrompt`**(now, entryCount, firstLaunchAt, lastPromptAt,
  crashedThisSession, cfg) is true when all of these hold:
  - `entryCount ≥ cfg.minEntries`;
  - `now − firstLaunchAt ≥ cfg.minDays` days;
  - `lastPromptAt` is null, or `now − lastPromptAt ≥ cfg.cooldownDays` days;
  - `!crashedThisSession`.

  Evaluate it only right after a successful save. When it is true, store
  `lastPromptAt = now`, then call the native API: `ReviewManager` on Android,
  `requestReview` on iOS. Never show a custom "rate us" prompt; App Store
  guideline 5.6.1 forbids it.
- **`UpdatePolicy.decide`**(current, min, recommended, softPromptAt, now):
  - `Force` if `min > 0 && current < min`;
  - otherwise `Soft` if `recommended > 0 && current < recommended`, and either
    `softPromptAt` is null or at least 3 days have passed since it;
  - otherwise `None`.
- **`ReminderPlanner`**
  - **Daily reminder:** at `reminder_time`, skipped on any day that already has
    an entry with `entryDate == that day`.
  - **Android:** an inexact `AlarmManager` alarm for the next occurrence, using
    `setWindow` with 10 minutes and no exact-alarm permission. When it fires,
    check the database and post or skip, then schedule the next. Re-arm on
    BOOT_COMPLETED, TIME_SET and TIMEZONE_CHANGED.
  - **iOS:** individual requests for the next 7 days, with ids
    `reminder-yyyy-MM-dd`. Skip today if the user has written or the time has
    passed. Saving an entry for today removes `reminder-<today>`. Re-plan when the
    app returns to the foreground.
  - **Message:** a random item from `reminder_messages`, with a built-in
    fallback list.
- **`OnThisDay`:** the entries whose month and day match the given date, in
  earlier years. A morning notification at 09:00 (`onthisday-yyyy-MM-dd`) fires
  when `on_this_day_enabled` is on and matches exist. On iOS, plan 7 days ahead;
  on Android, use a 09:00 alarm that checks when it fires.
- **`AppLock.shouldLock`**(enabled, coldStart, backgroundMs, timeoutS) =
  `enabled && (coldStart || backgroundMs ≥ timeoutS × 1000)`.

## 6. Remote Config

| Key | Type | Default | Meaning |
|---|---|---|---|
| `min_version_android` | number | 0 | Forced update below this versionCode |
| `recommended_version_android` | number | 0 | Soft update below this versionCode |
| `min_build_ios` | number | 0 | Forced update below this CFBundleVersion |
| `recommended_build_ios` | number | 0 | Soft update below this CFBundleVersion |
| `update_message` | string | "" | Optional text for the update screens |
| `review_min_entries` | number | 5 | |
| `review_min_days` | number | 3 | |
| `review_cooldown_days` | number | 60 | |
| `paywall_enabled` | bool | false | |
| `ads_enabled` | bool | false | M5 |
| `ads_feed_interval` | number | 8 | M5 |
| `ads_grace_days` | number | 3 | M5 |
| `insights_enabled` | bool | false | M7 |
| `reminder_messages` | JSON string array | see the template | |

- The in-app defaults equal this table: `res/xml/remote_config_defaults.xml` on
  Android, a dictionary on iOS.
- **Fetch and activate** at start, with `minimumFetchInterval` 1 h (0 in debug).
  The real-time update listener activates changes and re-runs `UpdatePolicy`.
- **Debug overrides** win over Remote Config in debug builds.
- **Safety:** a missing or broken config must leave every feature in its
  default, off state. Never raise a minimum version above the build that is in
  store review.

## 7. Themes, fonts and design

**Themes.** `shared-assets/themes.json` is the single source. Android serves it as
an asset; iOS bundles it as a resource.
- **Each theme:**
  - `id`, `name`, `tier` (free, pro or paid), `productId?`;
  - `font {display, body}`;
  - `light {…}` and `dark {…}` tokens: `background`, `surface`,
    `surfaceVariant`, `primary`, `onPrimary`, `text`, `textSecondary`,
    `outline`, `accent`;
  - `wallpaper?` and `sound?`.
- **Android mapping to Material 3 `ColorScheme`:**
  - `primary` and `onPrimary` map directly.
  - `secondary` and `tertiary` come from `accent`.
  - `background` and `surface` map directly; `onBackground` and `onSurface` are `text`.
  - `surfaceVariant` maps directly; `onSurfaceVariant` is `textSecondary`.
  - `outline` maps directly.
- **iOS** uses a `Theme` value in the environment, and `.tint(primary)`.
- **Android 12+ also offers a "Dynamic" free theme** that uses
  `dynamicLight/DarkColorScheme`. It is Android only and is not in the JSON.

**Fonts.** Font ids map to files in `shared-assets/fonts/`.
- `system` is the platform font; `lora` is `Lora[wght].ttf`; `atkinson` is
  `AtkinsonHyperlegible-{Regular,Bold}.ttf`.
- The core build bundles only those two.
- Any font id that isn't bundled falls back to `system`. Pro fonts arrive in M5.
- iOS registers fonts at runtime with `CTFontManagerRegisterFontsForURL`.
  Android loads them with `Font(path, assets)` or from `res/font`.

**Design direction.** Calm and paper-like; the content comes first.
- **Type:**
  - Headings and entry titles use the theme's display font (Lora by default).
    The body uses the theme's body font (system by default) at 17 sp/pt with
    1.5 line height.
  - Respect Dynamic Type and the font scale.
- **Spacing and shape:**
  - An 8-pt grid, with 20 pt screen padding.
  - Card radius 16, chip radius 12.
  - A 1 px `outline` border instead of heavy shadows; elevation at most 1.
- **Colour:** one accent per theme. Moods bring the rest of the colour.
- **Motion:** platform-default transitions. While recording, the record button
  pulses gently. Nothing else animates for show.
- **Icons:** SF Symbols on iOS; Material Symbols Rounded on Android, as vector
  drawables. Mappings:

  | Use | iOS | Android |
  |---|---|---|
  | Write | `square.and.pencil` | `edit_note` |
  | Speak | `mic.fill` | `mic` |
  | Calendar | `calendar` | `calendar_month` |
  | Search | `magnifyingglass` | `search` |
  | Settings | `gearshape` | `settings` |
  | Place | `mappin.and.ellipse` | `location_on` |
  | Star | `star` / `star.fill` | `star` |
  | Lock | `lock.fill` | `lock` |

- **Accessibility:**
  - Every control has a label.
  - Decorative glyphs and emoji in cards are excluded from accessibility, with
    the mood given as text ("Mood: good").
  - Touch targets are at least 48 dp / 44 pt.

**App icon.** The sources are `shared-assets/icon/*.svg`:
- `icon.svg`: the full-bleed master. It becomes the iOS AppIcon 1024 and the Play icon at 512.
- `icon-foreground.svg`: the Android adaptive foreground, which already fits the safe zone.
- `icon-monochrome.svg`: the Android 13 themed layer. Its parts are told apart
  by shape (the sparkle is a cut-out), never by colour.
- The adaptive background is solid `#2F2A57`.

## 8. Pro (M5; shown on the paywall now)

The paywall lists these benefits:
- Personalize: Pro themes, journal fonts, wallpapers, notification sounds.
- No ads.
- AI Memory Insights: important moments, plus weekly and yearly recaps.
- Long voice notes: up to 30 minutes.
- Places map, a PDF memory book, custom app icons.

Free, always, and never behind the paywall:
- writing, voice with transcription, location and the timeline;
- one daily reminder, app lock, backup and restore, text export;
- the accessibility font.

## 9. Privacy and security

- **Diary content stays put.** Titles, bodies, tags, transcripts, audio, place
  names and coordinates never reach logs, Crashlytics (no keys, logs or
  breadcrumbs with content), Remote Config or the network. The only exceptions
  are M6 (encrypted backup) and M7 (opt-in insights).
- **Collection:** there is no analytics SDK. Crashlytics collection follows the
  `crash_reports_enabled` setting.
- **Android storage:**
  - The Room database is encrypted with SQLCipher. Its passphrase is 32 random
    bytes, encrypted with an AES-256-GCM AndroidKeyStore key (alias
    `mnemo_db_key`, with no user-auth requirement), and stored in `filesDir/db.key`.
  - `android:allowBackup="false"`. `dataExtractionRules` exclude everything
    from cloud backup but allow device-to-device transfer.
- **iOS storage:**
  - The SwiftData store and the `audio/` directory live in Application Support,
    with `completeUntilFirstUserAuthentication` protection and
    `isExcludedFromBackup = true`.
  - Use CryptoKit and CommonCrypto only. Info.plist sets
    `ITSAppUsesNonExemptEncryption = NO`.
- **Location:** when-in-use only; coarse is enough. Never background location.
  Naming a place sends the coordinates to the OS geocoder (Apple or Google),
  which the privacy policy discloses. Mnemo's own code sends coordinates nowhere.
- **iOS usage strings:**
  - Microphone: "Mnemo records your voice notes. Recordings stay on your phone."
  - Speech recognition: "Mnemo turns your voice notes into text, on your phone when possible."
  - Location when in use: "Mnemo can tag a memory with the place you're in, so
    you can look back by place."
  - Face ID: "Unlock your diary with Face ID."
- **Android permissions:** `RECORD_AUDIO`, `ACCESS_COARSE_LOCATION`,
  `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `USE_BIOMETRIC` and
  `INTERNET`. Nothing else in the core build, apart from `BILLING`, which the
  billing library adds.

## 10. Firebase and store SDKs

- **Firebase on Android:**
  - The Firebase BoM, `firebase-crashlytics` and `firebase-config`.
  - Apply the `com.google.gms.google-services` and
    `com.google.firebase.crashlytics` plugins **only if
    `app/google-services.json` exists**. Without it, the app runs with a no-op
    `FirebaseServices` facade.
- **Firebase on iOS:**
  - `firebase-ios-sdk` through SPM, with `FirebaseCrashlytics` and `FirebaseRemoteConfig`.
  - Call `FirebaseApp.configure()` **only if `GoogleService-Info.plist` is in
    the bundle**; otherwise use the same kind of no-op facade.
  - Upload Crashlytics symbols in Release only.
- **Play on Android:**
  - `app-update-ktx` (in-app updates) and `review-ktx` (in-app review).
  - `billing-ktx`, as a dependency only for now, so the `BILLING` permission
    ships and the products can be created. There is no purchase code until M5.
- **iOS store integration:** StoreKit `requestReview`, and the App Store link.

## 11. Build, signing and tests

- **Android signing and versions:**
  - Release builds sign with `android/key.properties` when it is present
    (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); otherwise they
    are left unsigned.
  - `versionCode` comes from `-PversionCode` (default 1), and `versionName` is 1.0.0.
  - Release builds use R8, with keep rules for Room, SQLCipher and Firebase.
- **Android packages:** `in.vickyapp.mnemo.{data, domain, voice, location,
  reminders, platform, ui}`.
- **iOS targets and layout:**
  - Targets: `Mnemo`, and `MnemoTests` for unit tests.
  - Source groups: `Mnemo/{App, Data, Domain, Voice, Features, UI, Resources}`.
  - The `GoogleService-Info.plist` goes in `Mnemo/Resources`.
- **Tests:**
  - Unit tests cover every §5 rule, the parsing of `themes.json` (all themes
    valid, readable text contrast), and the key-wrapping round-trip through an
    interface with a fake.
  - Each test's name states the rule it protects, and each assertion carries a
    message.
- **Smoke test, on the emulator `Pixel_9` and the iOS 18.6 simulator:**
  - Onboarding appears, Skip works, and a relaunch skips it.
  - A typed entry with a location saves and shows in the timeline, calendar and search.
    - Set the location with `adb emu geo fix 80.27 13.08` or `xcrun simctl location`.
  - A reminder is scheduled.
  - The Debug override `min = 999` brings up the forced-update screen.

## 12. Fallbacks

Take a fallback after two failed attempts, and log it in `STATUS.md`.
- **SQLCipher fails:** use plain Room, which relies on the OS's file-based
  encryption, and note it.
- **The `EXTRA_AUDIO_SOURCE` tee fails:** offer dictation only on every API
  level, plus a "record only" mode that keeps the audio but has no transcript.
- **Saved-audio transcription below API 33:** the platform recognizer only
  hears the live microphone there, so a kept clip is transcribed on the phone by
  whisper.cpp (MIT, built from source with the NDK, CPU only).
  - **Model:** the multilingual `ggml-base-q5_1.bin` (59.7 MB), downloaded once
    from Hugging Face at a pinned revision and checked against its SHA-256
    before use. The request carries no diary content. The voice sheet and
    Settings → Voice offer the download; it is never started without a tap.
  - **Language:** the language part of `voice_locale` (`en-IN` → `en`).
  - **Queue:** a clip waiting for text is remembered (clip id and language) and
    survives the process; it waits for the model, then runs one clip at a time
    on a background thread. A clip whose entry was deleted or discarded is
    dropped.
  - **Delivery:** the open editor that holds the clip takes the text into its
    body; otherwise it is appended to the saved entry that holds the clip. Empty
    text adds nothing.
  - **Silence:** Whisper invents words on silence ("you"). A chunk with no
    100 ms window above about −45 dBFS is skipped, and segments Whisper rates
    over 0.6 likely non-speech are dropped.
  - **Long clips** are transcribed in chunks of up to two minutes, each cut in
    the quietest 100 ms of the 5 s before the mark.
  - **Build:** whisper.cpp v1.9.5, vendored and trimmed in
    `android/app/src/main/cpp/whisper.cpp` (see its `MNEMO.md`), built for
    arm64-v8a and armeabi-v7a at baseline ARM (no fp16 or dot product, which
    Android 11 phones may lack), 16 KB aligned.
  - **Debug:** "Use the Android 12 voice path" forces this mode on newer
    phones, so it can be tested on the emulator.
- **`UICalendarView` fails:** use a SwiftUI month grid.
