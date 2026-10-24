# Mnemo: working notes

Mnemo (`in.vickyapp.mnemo`) is a private diary: two native apps (`android/`
Kotlin + Compose, `ios/` SwiftUI) that share no code, only `docs/spec.md`. Read
the spec before changing behaviour; change it in the same commit when behaviour
changes.

## Non-obvious constraints

- **Apple Team is `J52ZSQ2DD2` (vigneshsrinivasan772@gmail.com).** Xcode on this
  Mac also lists organization teams (CUMTA `7R77RY245J`, Moving Tech, SNLTR);
  chessmate's project is signed with CUMTA's. Mnemo must never use them.
- **gcloud's active account is a work account** (`vignesh.s@nammayatri.in`).
  Any gcloud call for Mnemo pins `--account vigneshsrinivasan772@gmail.com`.
- **Diary content never leaves the device unasked.** No title, body, tag,
  transcript, audio, place or coordinate in logs, Crashlytics keys/breadcrumbs,
  Remote Config or any request. Only M6 backup (encrypted) and M7 insights
  (opt-in) send content anywhere.
- **Every Remote Config key has a safe in-app default** (feature off, version 0).
  Never raise `min_version_android` / `min_build_ios` above the build in store
  review.
- **Firebase is optional at build time.** Android applies the google-services and
  Crashlytics plugins only when `app/google-services.json` exists; iOS calls
  `FirebaseApp.configure()` only when the plist is bundled. Both fall back to a
  no-op facade.
- **iOS uses only Apple crypto (CryptoKit, CommonCrypto).** That is what makes
  `ITSAppUsesNonExemptEncryption = NO` true. Adding a third-party crypto library
  changes the export-compliance answer.
- **App Store uploads need Xcode 26** (since 28 Apr 2026). Code must still build
  on Xcode 16.4: no iOS 26-only API without `#available`.
- **Themes are data** (`shared-assets/themes.json`). Fonts a theme names but the
  build doesn't bundle fall back to the system font.
- **The app icon's sparkle is a cut-out**, so Android 13's flat themed tint keeps
  it. Don't redraw the mark with parts told apart only by colour.
- **Play uploads go through the API:** `play-publisher@chessmate-35e7d` can
  release to testing tracks (fastlane `upload_to_play_store`, see STATUS.md). It
  cannot edit the store listing; that goes through the Console in Chrome.
- **Real-device debugging never replaces the Play build.** `-PsideBySide` makes a
  debug build `in.vickyapp.mnemo.dev` ("Mnemo Dev", no Firebase) that installs
  next to it, with `MnemoSpeech` traces in logcat (events and codes only).

## Working here

- Before builds and before starting any milestone: `tools/usage_gate.sh` (exit
  20 = stop, 10 = finish the current milestone only) and `tools/disk_guard.sh`
  (`--clean` when below 15 GB).
- Two agents may commit at once: commit only your own paths; on `index.lock`,
  wait a few seconds and retry.
- Tests state the rule they protect in their name and carry a failure message.
- Comments explain why, not what.

## Commands

```sh
cd android && ./gradlew :app:testDebugUnitTest :app:lintDebug :app:bundleRelease -PversionCode=N
cd android && ./gradlew :app:assembleDebug -PsideBySide && adb -s <phone> install -r app/build/outputs/apk/debug/app-debug.apk
cd ios && xcodegen && xcodebuild -project Mnemo.xcodeproj -scheme Mnemo \
  -destination 'platform=iOS Simulator,name=iPhone 16' CODE_SIGNING_ALLOWED=NO test
cd firebase && npx --yes firebase-tools deploy --only hosting,remoteconfig --project mnemo-vickyapp  # /usr/local/bin/firebase is x86 and fails on this Mac
```

Secrets: `/Users/vicky/Documents/Projects/secrets/mnemo/` (upload keystore,
`key.properties`; App Store Connect key later).
