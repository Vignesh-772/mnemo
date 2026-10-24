# Play Console main store listing: Mnemo (en-US)

Source of truth for the text pasted into Play Console → Grow users → Store
presence → Main store listing. Update this file in the same change as the
Console when what ships changes. Written against build 3 (versionCode 3,
versionName 1.0.0).

Limits: title 30, short description 80, full description 4000 characters (Play
counts every character, newlines included). Counts below are for the text
exactly as written in the blocks.

## App name (limit 30)

```text
Mnemo: Voice & Memory Diary
```

## Short description (limit 80)

```text
Type or speak your memories. A private diary, encrypted on your phone.
```

## Full description (limit 4000)

Plain text. The bullet character is "•". No HTML, no emoji.

```text
Mnemo is a private diary for the moments you want to keep. Write an entry, or speak it and let your phone turn your words into text. Your diary stays on your phone, in an encrypted database, and there is no account to create.

Write or speak
• Type an entry in a simple editor, or tap the mic and talk. Your phone's speech service turns what you say into text, in the language you choose.
• On Android 13 and newer, keep the recording with the entry and play it back later.
• Add a title, change the date, pick a mood out of five, and add tags.
• Add the place a memory happened whenever you want to. Automatic place tagging is off unless you turn it on.

Find your way back
• Timeline: every entry, newest first, grouped by day.
• Calendar: a month view that marks the days you wrote, tinted by mood.
• Search: look through titles, text, tags and places, then narrow by mood, voice recordings or starred entries.
• Star the entries you want to find again.
• On this day: see what you wrote on today's date in earlier years.

A gentle nudge
• A daily reminder at the time you pick. It stays quiet on days you have already written.
• An optional morning note when you have memories from this date in earlier years.

Private by design
• No account and no sign-in. Entries are kept in an encrypted database on your phone, and voice recordings stay in Mnemo's private storage.
• App lock with your fingerprint or your device PIN. You choose how soon it locks again.
• Hide your entries in the recent-apps screen. This also blocks screenshots.
• Mnemo does not upload your entries unless you turn on backup.

Optional Google Drive backup
• Back up to your own Google Drive, daily, weekly or whenever you tap Back up now. Wi-Fi only, if you prefer.
• End-to-end encrypted. Your diary is encrypted on your phone, with a password you choose or a 64-digit key, before it leaves. Only that password or key opens the backup: not Google, and not Mnemo. If you lose it, the backup cannot be recovered.
• Restore on a new phone with the same Google account and your password or key.

Make it yours
• Light, dark, or follow your phone.
• Calm, paper-like themes. On Android 12 and newer, a Dynamic theme can follow your wallpaper colors.
• Use your phone's font, or a highly legible reading font.
• Export all your entries as a text file whenever you like.

Good to know
• Speech-to-text is handled by your phone's speech service, under its own settings and privacy terms. Languages and availability depend on your phone.
• Mnemo uses your approximate location only while the app is open, and only to add a place to a memory.

Your memories, only yours.
```

## Store settings

- **Category:** Apps → Lifestyle.
- **Tags (up to 5; the Console offers a fixed list, so take the closest that exist):**
  Journal, Diary, Notes, Mood tracker, Reminders. Fallbacks if one is missing:
  Voice notes, Productivity.
- **Contact email:** `vigneshsrinivasan772@gmail.com`, only if the field is empty.
- Leave the default language, the privacy policy URL (App content), pricing and
  every other declaration alone. The privacy policy is
  `https://mnemo-vickyapp.web.app/privacy`.

## What the text may and may not say

Do not mention, until it ships and the owner says so:
- AI insights (M7, not built);
- Pro, subscriptions, prices or a free trial (the paywall is off);
- ads, or "no ads" (ads are planned and off);
- fully offline transcription (Google's service may use its servers when the
  phone has no offline language pack for the language);
- other brands or apps.

Do not call the whole diary "encrypted": the database is (SQLCipher), the voice
recordings are only in app-private storage.

## Evidence for each claim

| Claim | Where it is true |
|---|---|
| Type or speak; speech service makes the text | spec §4.3, §4.4 |
| Keep the recording on Android 13+ | spec §4.4 (API 33+ tee; the toggle is disabled below) |
| Title, date, mood out of five, tags | spec §3, §4.3 |
| Place, only on request; automatic tagging off by default | spec §3 (`auto_location` false), §4.3, §9 |
| Timeline, calendar (mood-tinted dots), search with mood/audio/starred filters, star | spec §4.2, §4.6, §4.7 |
| On this day card and morning note | spec §4.2, §5 `OnThisDay`; `notification_on_this_day_*` strings |
| Daily reminder, skipped on days already written | spec §5 `ReminderPlanner` |
| Encrypted database, no account | spec §9; `DatabaseFactory.kt` (SQLCipher) |
| App lock: fingerprint or device PIN, lock timing | `BiometricGate.kt` (`BIOMETRIC_WEAK or DEVICE_CREDENTIAL`); spec §4.8 |
| Hide in recent apps, blocks screenshots | `MainActivity.kt` (`FLAG_SECURE`); `settings_hide_in_recents_hint` |
| Drive backup: daily/weekly/now, Wi-Fi only, password or 64-digit key, restore | `strings_backup.xml`, `backup/` package |
| Only the password or key opens it; lost means unrecoverable | `backup_encryption_footer` |
| Themes, Dynamic theme on Android 12+, fonts, light/dark | `themes.json`, `MnemoTheme.kt`, spec §4.8, §7 |
| Export as text | `settings_export` string |
| Approximate location, app open only | spec §9 (`ACCESS_COARSE_LOCATION`, when-in-use) |

## Counts

Measured with Python `len()` on the blocks above; keep them current when editing.

| Field | Characters | Limit |
|---|---|---|
| App name | 27 | 30 |
| Short description | 70 | 80 |
| Full description | 2638 | 4000 |

## Graphics and screenshots

| Play slot | File | Notes |
|---|---|---|
| App icon | `docs/store/android/icon-512.png` | 512x512, 32-bit PNG, rasterised from `shared-assets/icon/icon.svg` with headless Chrome |
| Feature graphic | `docs/store/android/feature-graphic.png` | 1024x500, 24-bit PNG (no alpha). Source: `docs/store/feature-graphic.svg` (paper theme colours, Lora subset embedded, tagline "Speak or type. Your memories, only yours.") |
| Phone screenshots, in this order | `docs/store/android/screenshots/01-timeline.png`, `02-editor.png`, `03-voice.png`, `04-entry.png`, `05-calendar.png`, `06-settings.png` | 1080x1920 (9:16), 24-bit PNG. Timeline with the "On this day" card; editor; voice sheet idle with the language chip; entry detail; calendar; Settings in dark appearance |

How the screenshots were made: emulator `Pixel_9_Pro_XL_2` with the display set to 1080x1920 at 420 dpi
(the AVD's own 1344x2992 is taller than Play's 2:1 limit), System UI demo mode (09:00, full battery),
six invented entries, no voice recorded. They came from the side-by-side debug build with only its
`app_name` string patched to "Mnemo" in a scratch copy of the APK, because the debug label "Mnemo Dev"
shows in the Timeline top bar and in the location permission dialog. Nothing in the repo was changed.

## Play Console state (24 Oct 2026)

Saved in the default en-US listing, not sent for review: app name, short and full description, icon,
feature graphic, six phone screenshots. Publishing overview lists it as "Store listings: English
(United States): Add language. Provided app name ... and all other required information", next to the
older pending changes (closed-test countries and testers, content rating, target audience, privacy
policy, ads, Data safety, health apps, app category). "Send app for review" was still disabled.

Left for the owner:
- **AI asset declaration** (Review step of the listing editor) is unanswered. The feature graphic was
  drawn as SVG code by an AI assistant (the icon source in the repo probably was too), and the sample
  entry text in the screenshots was AI-written; the screenshots themselves are real captures. Whether
  that needs the "created or edited using AI" label is the owner's call.
- **App category** is already set to "Libraries & Demo" (Store settings), which is wrong for a diary.
  Lifestyle is the suggestion above; changing it also changes which tags are offered, so set tags then.
- Store listing contact email was already `vigneshsrinivasan772@gmail.com`; nothing changed there.
- Testers keep seeing the temporary name "in.vickyapp.mnemo (unreviewed)" until the app has been
  reviewed; saving the listing does not change that.
