# App Store Connect product page: Mnemo (iOS 1.0, en-US)

Source of truth for the text in App Store Connect for "Mnemo: Voice & Memory Diary"
(Apple ID 6826364676, SKU `mnemo-ios`, iPhone only). Same claim rules as
`docs/store/listing.md` (no AI insights, Pro, prices, trial, ads, fully offline
transcription or other brands). On iPhone the diary is protected by iOS Data
Protection, so the text does not call the database "encrypted"; only the optional
Drive backup is end-to-end encrypted.

## Subtitle (limit 30)

```text
Private voice & memory diary
```

## Promotional text (limit 170)

```text
Type or speak your memories and keep them private on your iPhone. No account, no sign-in. Add a mood, tags and a place, then find them again by day, month or search.
```

## Description (limit 4000)

```text
Mnemo is a private diary for the moments you want to keep. Write an entry, or speak it and let your iPhone turn your words into text. Your diary stays on your iPhone, and there is no account to create.

Write or speak
• Type an entry in a simple editor, or tap the mic and talk. Mnemo uses Apple's speech recognition, on your iPhone when it supports your language.
• Voice notes keep the recording and the text together, so you can play the recording back later.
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
• No account and no sign-in. Entries, voice recordings and places are stored only on your iPhone, protected by iOS Data Protection.
• App lock with Face ID, Touch ID or your passcode. You choose how soon it locks again.
• While app lock is on, your entries are blurred in the app switcher.
• Mnemo does not upload your entries unless you turn on backup.

Optional Google Drive backup
• Back up to your own Google Drive, whenever you choose.
• End-to-end encrypted. Your diary is encrypted on your iPhone, with a password you choose or a 64-digit key, before it leaves. Only that password or key opens the backup: not Google, and not Mnemo. If you lose it, the backup cannot be recovered.
• Restore on a new phone with your Google account and your password or key.

Make it yours
• Light, dark, or follow your iPhone.
• Calm, paper-like themes, and your iPhone's font or a highly legible reading font.
• Export all your entries as a text file whenever you like.

Good to know
• Speech-to-text is handled by Apple's speech recognition, under Apple's own settings and privacy terms. Languages and availability depend on your iPhone. When a language is not supported on the iPhone itself, Apple may process the audio on its servers.
• Mnemo uses your approximate location only while the app is open, and only to add a place to a memory.

Your memories, only yours.
```

## Keywords (limit 100, comma-separated, none repeated from the name)

```text
journal,notes,mood,tracker,private,daily,dictation,speech to text,calendar,reminder,gratitude,lock
```

## URLs and legal

- Support URL: `https://mnemo-vickyapp.web.app/support` (page added in `firebase/hosting/support.html`, deployed with hosting only)
- Marketing URL: left empty
- Privacy Policy URL: `https://mnemo-vickyapp.web.app/privacy`
- Copyright: `2026 Vignesh S`

## Screenshots (6.9-inch iPhone, 1320x2868)

`docs/store/ios/screenshots/`, in this order: `01-timeline.png`, `02-entry.png`,
`03-editor.png`, `04-voice.png` (voice sheet idle), `05-calendar.png`,
`06-timeline-dark.png`. Taken on an iPhone 16 Pro Max simulator (iOS 18.6), status bar
9:41, Debug build with the debug menu's 30 invented entries plus one typed entry.
Settings was not used: its first row shows "Mnemo Pro, Coming soon" and the Theme Store
shows Pro badges, which the listing must not advertise.

## App Information

- Category: Lifestyle (primary), Productivity (secondary)
- Content rights: no third-party content
- Age rating: all questionnaire answers none/no, so 4+ expected
- Price: Free

## Counts

Measured with Python `len()`.

| Field | Characters | Limit |
|---|---|---|
| Subtitle | 28 | 30 |
| Promotional text | 165 | 170 |
| Description | 2582 | 4000 |
| Keywords | 100 | 100 |

## App Store Connect state (24 Oct 2026)

Saved, nothing sent for review, App Privacy not published:
- Version 1.0 page: six screenshots under "iPhone with Dynamic Island (large display)" (the 6.9-inch slot that accepts 1320x2868; the 6.3-inch slot rejects that size), promotional text, description, keywords, support URL, copyright.
- App Information: subtitle, Lifestyle + Productivity, content rights "no third-party content", age rating 4+ (every answer none/no).
- Pricing: Free, base US, 175 countries and regions.
- App Privacy: policy URL `https://mnemo-vickyapp.web.app/privacy`; "Yes, we collect data"; all types Not linked to you, not used for tracking (the app has no ATT prompt).
  - Coarse Location: Third-Party Advertising, Analytics, App Functionality
  - Device ID: Third-Party Advertising, Analytics, App Functionality
  - Product Interaction: Third-Party Advertising, Analytics, App Functionality
  - Advertising Data: Third-Party Advertising
  - Crash Data, Performance Data, Other Diagnostic Data: Analytics, App Functionality
  - These follow Google's guidance for the Google Mobile Ads SDK plus Crashlytics. Mnemo itself never sends diary content, location or audio.
