# Status

| When (IST) | Milestone | Result |
|---|---|---|
| 24 Oct 00:05 | M0 guardrails | Usage gate, disk guard (40 GB free), git, XcodeGen. Week 31%. |
| 24 Oct 00:20 | M1 spec | `docs/spec.md`, themes, icon, privacy page, store declarations, Remote Config template. |
| 24 Oct 00:20 | M3 (part) | Firebase `mnemo-vickyapp` + Android/iOS apps; Play upload key in secrets (committed locally, not pushed). Upload SHA-1 `81:39:1D:36:CA:25:F5:E1:60:35:B0:53:49:63:0D:2A:8A:82:80:15`. |
| 24 Oct 00:50 | M3 consoles | Firebase Hosting `https://mnemo-vickyapp.web.app/privacy` + Remote Config v1 live. Play app "Mnemo: Voice & Memory Diary" (Play id 4974237359339115751, account vickyapp.in), testers list "Owner", 9/10 App content sections saved (content rating left: IARC needs the owner's email + terms). App Store Connect app Apple ID 6826364676, SKU `mnemo-ios`; App ID `in.vickyapp.mnemo` registered under Team J52ZSQ2DD2. |
| 24 Oct 01:10 | M3 grants | Play: `play-publisher@chessmate-35e7d` has "Release apps to testing tracks" on Mnemo only (API may 403 for up to 24 h). TestFlight internal group "Owner" (automatic distribution). ASC API key **not created**: needs the Account Holder to click "Request Access" (Apple API terms) — owner step, or sign in to Xcode 26 instead. |
| 24 Oct 01:25 | M2 iOS | SwiftUI app builds on Xcode 16.4 (Firebase 12.19.3; 13.x needs Xcode 26.2). 218 unit tests pass on the iOS 18.6 simulator, 0 skipped. Smoke test passed: onboarding, Skip, relaunch; typed entry with location in timeline, calendar, search; reminder scheduled; min build 999 forces update. `tools/ios_release.sh` written, `--check` passes, not run (needs Xcode 26 and an ASC key). Not verified: microphone capture (the headless simulator's audio times out), tapping a notification banner. |
