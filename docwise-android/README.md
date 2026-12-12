# DocWise for Android (native Kotlin)

A native Kotlin / Jetpack Compose port of the `docwise-mobile` Expo app. It talks to your **existing
`docwise-backend`** (Node + PostgreSQL) unchanged.

## Run it
1. Install Android Studio (Koala or newer) and open this folder.
2. Copy `local.properties.example` to `local.properties` and set:
   - `API_URL` – your backend. Real phone on same Wi-Fi: `http://<PC-LAN-IP>:4000`. Emulator: `http://10.0.2.2:4000`.
   - `MAPS_API_KEY` – only for the "doctors on map" screen (Google Maps SDK for Android).
3. Start the backend (`npm run dev` in `docwise-backend`), then press Run, or Build > Build APK(s) and
   install the APK on your phone.

## Screens ported (all of them)
Auth (onboarding, login, register, forgot password, doctor registration) · Patient (home, AI chat with voice,
doctor search/compare/map, booking, appointments, video consult, reviews, reports upload + AI summary, health profile,
family, prescriptions + reminders, notifications + settings, account/export/delete) · Doctor (practice, profile,
credentials, slot manager, visit summary, reviews) · Admin (dashboard, approvals, users, appointments, specialties,
doctors/sponsored, analytics, emergency alerts, AI safety log, settings). English/Urdu (RTL) and light/dark kept.

## What changed vs the Expo app
| Expo | Kotlin |
|---|---|
| React Native + react-navigation | Jetpack Compose + Navigation Compose |
| axios, expo-secure-store | OkHttp, EncryptedSharedPreferences |
| expo-notifications (Expo push tokens) | WorkManager checks the inbox every ~15 min and posts local notifications (`Notifier.kt`). No backend change. For instant push, add Firebase Cloud Messaging and have `notify.ts` send via FCM. |
| expo-av, expo-location, image/document pickers | MediaRecorder, Fused Location, Android activity-result pickers |
| react-native-maps, WebView (Jitsi) | maps-compose, Android WebView |

## Not changed
The backend. A phone can't realistically host Node + PostgreSQL, so the app needs the server reachable
(PC on LAN for testing, or deploy it, e.g. Render/Railway/Supabase, and set `API_URL` to its https address).
Cleartext http is allowed in the manifest for LAN testing; remove `usesCleartextTraffic` once you use https.

## Notes
- Written in an environment without the Android SDK, so it has **not been compiled or run**. Expect a few small
  compile fixes on first sync; the structure and API calls mirror the original line by line.
- Code map: `Core.kt` (API, session, i18n, helpers) · `Ui.kt` (theme/components) · `Auth.kt` · `Patient.kt` ·
  `DoctorAdmin.kt` · `MapScreen.kt` · `Notifier.kt` · `MainActivity.kt` (navigation).
