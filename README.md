# RupeeTrack

An Android expense tracker for recording income, expenses and investments in Indian rupees. Built as a personal project with AI assistance and developed through iterative requirements, exploratory testing and feedback.

## Features

- Record, edit, search and categorise transactions, with custom categories and account labels.
- Review monthly spending, income and investments, and drill into dashboard categories and accounts.
- Explore an all-time category chart and six-month spending chart with transaction drill-down.
- Import recognised debit SMS messages from the last 365 days after granting permission; SMS parsing takes place on-device.
- Choose system, light or dark appearance. Transfers can be excluded from expense totals.

## Getting started

Requirements: Android Studio, JDK 17, Android SDK Platform 34 and an Android 8.0+ device or emulator. Open the project in Android Studio and run the `app` configuration. To build and test from a terminal:

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

On Windows PowerShell use `./gradlew.bat` instead of `./gradlew`. The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Quality and testing

JUnit tests cover representative SMS debit parsing, already-imported IDs, and rejection of selected uncertain or non-debit messages. Android lint and the debug build run in GitHub Actions. See [the test plan](docs/TEST_PLAN.md) for the broader manual regression checklist and current coverage gaps.

The tests do not cover every bank's SMS format, and automated UI tests are not implemented. SMS parsing uses heuristics: review imported entries against your bank statement, especially transfers, card bill payments, mandates and potential duplicate alerts. The app does not reconcile balances with a bank.

## Privacy and distribution

Transactions are stored on the device; the app declares no internet permission. Android backup can include app data depending on device and backup settings. Never commit real SMS content, account numbers, personal screenshots, signing keys or `local.properties` to this repository.

Google Play restricts SMS permissions, and Play Protect may block a sideloaded APK declaring `READ_SMS`. A successful build does not imply Play Store eligibility. The SMS permission is requested only when an import is initiated; manual entries do not need it.
