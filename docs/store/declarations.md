# Play Console app content: answers for the core build

These answers are truthful for the M5 build (ads for free users, Pro and theme
purchases, no accounts, crash reports). Update this file, and the Console, when M7
(insights) ships. The core build (versionCode 1) had no ads and no purchases; the
Console answers below apply from the first release that contains M5.

| Section | Answer |
|---|---|
| Privacy policy | `https://mnemo-vickyapp.web.app/privacy` |
| App access | All functionality is available without special access (no sign-in). |
| Ads | **Yes**, the app contains ads: one Google AdMob native card in the Timeline (labelled "Sponsored", never first or last) and an optional rewarded video for a 24-hour theme trial. Only free users see them; Pro removes them. No interstitials, no app-open ads, nothing in the editor, onboarding, lock screen or paywall. Consent: Google's UMP flow, asked only when ads would otherwise show. |
| Content rating | Category: All other app types (utility/productivity). No violence, sexuality, profanity, drugs, gambling or horror. Users cannot interact with or share content with other users. Does not share location with other users. Digital purchases: Yes (optional Pro subscription). |
| Target audience | 18 and over only. Not designed for children. |
| News app | No |
| COVID-19 apps | Not a contact-tracing or status app |
| Data safety | See below |
| Government app | No |
| Financial features | None |
| Health | None |
| Advertising ID | **Yes**. The app declares `com.google.android.gms.permission.AD_ID` (it is added by the Google Mobile Ads SDK). Purpose: **Advertising or marketing**. Nothing else in the app uses it. |

## Data safety

- Collects or shares user data: **Yes**: crash diagnostics, and the identifiers the Google Mobile Ads SDK uses to show ads.
- Encrypted in transit: **Yes**.
- Users can request deletion: **Yes**, by email (vigneshsrinivasan772@gmail.com). Diary data never leaves the device.
- Data types collected (all **collected, not shared**, **optional**, because users can turn crash reports off, and **not processed ephemerally**):
  - App info and performance → **Crash logs**. Purpose: App functionality, Analytics.
  - App info and performance → **Diagnostics**. Purpose: App functionality, Analytics.
  - Device or other IDs (Firebase installation ID). Purpose: App functionality, Analytics.
- Ads (M5), **shared with Google (AdMob)**, **not optional for free users** (Pro shows no ads and never loads the SDK), **not processed ephemerally**:
  - Device or other IDs (the advertising ID). Purpose: **Advertising or marketing**.
  - Copy the rest from AdMob's own Data safety disclosure for the Google Mobile Ads SDK when filling the form: it also lists approximate location (derived from the IP address), app interactions and diagnostics, with the same purposes. The Console answer must match that list.
- Purchases are handled entirely by Google Play Billing; Mnemo receives no payment details and no account.
- **Not collected:** location, audio, messages, photos, files, personal info, contacts, app activity, web history, financial info. Location, voice recordings and diary text stay on the device; the OS speech and location services process them on behalf of the user.

## Products to create in Play Console (M5)

Billing works only once these exist and the app is installed from a Play track.

| Product | Type | Id | Notes |
|---|---|---|---|
| Mnemo Pro | Subscription | `pro_monthly` | Base plan `monthly` (auto-renewing, 1 month). Offer `trial-7d`: 7-day free trial, eligibility new customers. Suggested price ₹149 / $2.99 a month. |
| Vintage Letter | One-time product | `theme_vintage` | Never consumed. Suggested price ₹49 / $0.99. |
| Starlight | One-time product | `theme_starlight` | As above. |
| Watercolor | One-time product | `theme_watercolor` | As above. |
| Lined Notebook | One-time product | `theme_notebook` | As above. |

AdMob: the app currently uses Google's sample ad ids, which only ever show test ads. Create the
AdMob app and the native and rewarded units, then replace the ids in `AdsConfig.kt` and the
`com.google.android.gms.ads.APPLICATION_ID` meta-data in the manifest (a unit test keeps those two equal).
