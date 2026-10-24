# App Review: Guideline 2.1 "Information Needed" (1.0, build 202610241802)

Rejected 24 Oct 2026, submission `0be2fc34-4a74-4c4d-9e86-c02646768051`. Apple sends this to
developer accounts with little review history; it is not a bug report. Apple wants the text
below twice: as a reply on the App Review page (with the screen recording attached) and in
App Review Information → Notes, for future submissions. Keep it under 4000 characters (Notes limit).

## Reply text (paste as is)

```
Hello App Review team,

Thank you for the review. The screen recording is attached; it was captured on an iPhone running the latest iOS and starts with launching the app.

1. Purpose and audience
Mnemo is a private diary for adults who want to keep a record of their days without an account. People type or speak a memory; spoken notes are transcribed and the recording can be kept with the text. Entries can carry a mood, tags and the place they happened, and are found again by day, calendar or search. The problem it solves: journaling apps usually need an account and keep entries on a server. Mnemo keeps everything on the iPhone (iOS Data Protection), with an optional app lock (Face ID / passcode) and an optional, password-encrypted backup to the user's own Google Drive.

2. How to use the main features
No account, login or demo credentials are needed.
- First launch shows four short onboarding pages (each can be skipped); one offers a daily reminder.
- Timeline: tap the pencil button to write an entry, or the microphone button to speak one. Microphone and speech-recognition permission are asked for the first time you speak.
- In the editor: title, text, mood, tags, date, and "Add place" (location permission, used only when you tap it unless "Tag location automatically" is turned on in Settings). Leaving the editor saves the entry.
- Tap an entry to read it and play its voice recording. Swipe an entry to delete it.
- Calendar tab: entries by day. Search tab: full-text search with mood / audio / starred filters.
- Settings: daily reminder and time, "On this day" reminder, app lock, appearance (light/dark and free themes), voice language, export all entries as a text file, optional Google Drive backup and restore, privacy policy and open-source licences.

3. External services
- Apple frameworks: Speech (transcription, on device where the device supports it, otherwise Apple's speech service), Core Location and Apple's geocoder (place names), User Notifications, LocalAuthentication.
- Google Firebase Crashlytics (crash reports, without diary content; can be turned off in Settings) and Firebase Remote Config (feature switches and update notices). No analytics SDK.
- Google Sign-In and the Google Drive API, only when the user turns on backup. Backups are encrypted on the device with the user's password before upload and are stored in the app's private app-data folder in the user's own Drive.
- The Google Mobile Ads SDK is included for a later version; ads are switched off and none are shown in this version.
- No AI services, no payment processor and no server of our own are used in this version. There are no in-app purchases in this version.

4. Regional differences
The app works the same in every region. The only variation comes from iOS itself: which speech-recognition languages are available, and the language of place names returned by Apple's geocoder.

5. Regulated industries and third-party material
Not applicable. Mnemo is not in a regulated industry and contains no protected third-party content. The bundled fonts are under the SIL Open Font License; all notices are in Settings → Open-source licences.

Thank you,
Vignesh S
```

## Screen recording (owner, on the iPhone)

Apple wants it on a physical device on the latest iOS, starting with launching the app.

1. Settings → General → Software Update: install any newer iOS first.
2. For the recording to start with onboarding, the app must be fresh. If nothing on this
   iPhone's copy of Mnemo matters, delete it and reinstall from TestFlight.
3. Control Centre → long-press Screen Recording → Microphone **On** (so the spoken note is
   audible) → Start Recording. Go to the Home Screen and tap Mnemo.
4. Onboarding: Continue through the pages; turn on the reminder and allow notifications.
5. Pencil button: type a title and a line, pick a mood, Add place (allow location), go back.
6. Microphone button: allow microphone and speech recognition, say one or two sentences, Stop;
   show the text and the recording, go back.
7. Open the voice entry and play the recording. Swipe an entry and delete it.
8. Calendar tab, then Search for a word you typed.
9. Settings: turn on app lock, show reminders, Export as text, and Google Drive backup (sign in,
   set a password, Back up now). The Google consent screen is in production since 24 Oct, so
   any Google account works.
10. Stop recording (Control Centre). Keep it to about 2-3 minutes.

Then: App Review page → Reply to App Review → paste the text above and attach the video;
App Store Connect → the 1.0 version → App Review Information → Notes → paste the same text.
