# Nutrition Dashboard for Android

A native Android journal for recording meals, weight, and workouts in Hebrew. The interface uses a right-to-left layout, and the app can queue entries offline and sync them with an owner-authorized Google Sheet.

## What it does

- Shows daily calories and macros, progress against daily goals, recent meals, and weight trends.
- Logs food by barcode, photo, manual entry, or natural-language text. Photo estimates can be reviewed before saving.
- Keeps a local journal snapshot and pending entries in Room. WorkManager retries pending sync when a connection becomes available.
- Uses an owner-only Google Apps Script API. A request ID and the journal write are committed in one Sheets batch to prevent duplicate entries on retry.

## Architecture

| Layer | Implementation |
| --- | --- |
| Android | Kotlin, Jetpack Compose, Material 3 |
| Data and sync | Room, WorkManager, OkHttp |
| Capture and barcode | CameraX, ML Kit, Open Food Facts |
| Backend | Google Apps Script API, Google OAuth, Google Sheets |
| Optional AI | Server-side OpenAI API for text and image analysis |

## Run locally

Open `android-app/` in Android Studio, or build with JDK 17 and Android SDK Platform 35.

```powershell
cd android-app
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
node --test tests/mobile-api.test.cjs
```

The debug APK is generated at `android-app/app/build/outputs/apk/debug/app-debug.apk`. The app can open and queue reports before a backend is configured. For live sync and AI setup, see the [backend guide](backend/README.md).

## Validation

The Android client was exercised on an Android 15 emulator for Hebrew layout, barcode capture, serving-size calculations, offline queue persistence, and reminder delivery. The backend was tested against a synthetic workbook for owner authorization, snapshot reads, food writes, duplicate retries, weight, and workouts.
