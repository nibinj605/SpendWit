<p align="center">
  <img src="app/src/main/ic_launcher-playstore.png" alt="SpendWit App Logo" width="128" />
</p>

<h1 align="center">SpendWit</h1>

<p align="center">
  <strong>Track smart. Spend wiser.</strong>
</p>

<p align="center">
  An offline-first personal and family finance tracker for Android built with Kotlin, Jetpack Compose, Room, Firebase, and on-device ML Kit.
</p>

<p align="center">
  <img alt="Version" src="https://img.shields.io/badge/version-3.1-0F766E?style=flat-square" />
  <img alt="Android Min SDK" src="https://img.shields.io/badge/minSdk-26-3DDC84?style=flat-square&logo=android&logoColor=white" />
  <img alt="Target SDK" src="https://img.shields.io/badge/targetSdk-37-0F766E?style=flat-square" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?style=flat-square&logo=kotlin&logoColor=white" />
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square" />
</p>

---

**SpendWit** helps you track daily expenses and income, scan receipts offline, plan category budgets, visualize personal and family spending insights, and export reports to PDF or Excel. Use it completely offline with local storage on your phone, or sign in with Google for private cloud backup and family sharing via Cloud Firestore.

> **Status:** personal project (`com.app.spendwit`, `v3.1`). Installed via APK and not currently published on Google Play.

---

## Features

### Tracking & Smart Entry
- **Expenses & income:** log entries with name, category, amount (₹ with Indian digit grouping, e.g., `₹1,23,456.00`), date (1946 to today), and notes.
- **Offline bill scanning:** scan receipts with the camera or import a bill photo using Google Play Services Document Scanner and ML Kit OCR to automatically pre-fill merchant name, amount, date, category, and bill reference — completely on device.
- **Recurring transactions:** schedule recurring expenses for specific weekdays (`M–S`) with start and end dates, and configure date ranges for recurring incomes and budgets.
- **Custom categories:** pick **Other** when adding or editing an entry to create your own private expense or income categories. They merge alphabetically into dropdowns, filters, and budget limits (with **Other** pinned last) and sync across devices.
- **Edit & soft-delete:** modify any entry or delete it with confirmation. Soft-deletion ensures removals propagate safely across devices during sync.

### Home Dashboard
- **Monthly spending meter:** animated gauge showing how much of the month's income has been spent, along with *Total Income*, *Spent*, and *Remaining* (turning red and switching to *Overspent* when spending exceeds income).
- **Month switcher:** step through previous months; tap the month name to jump straight back to the current month.
- **Expenses | Income toggle** with an animated highlight.
- **Search & filters:** live search across name, category, notes, and amount across all months, plus category, amount range, and *All months* filters.
- **Sorting:** sort by date or category (ascending or descending), with grouped category totals.

### Budgets & Alerts
- Set **monthly category budgets** with optional recurring date ranges.
- Plan ahead up to the current month + 1.
- Receive automatic **threshold alert notifications** at 50%, 75%, 90%, and 100% of a category limit.

### Insights & Report Exports
- **Personal & Family scopes:** switch between your own analytics and combined household totals from the side drawer.
- **Monthly, Yearly & Range views:** inspect a monthly donut chart, an interactive trading-style yearly line chart (tap or drag any month), and flexible range reports (2, 3, 6 months, or custom range).
- **Savings tracking:** entries in *Savings & Investments* / *Investments* are separated from pure spending, preserving your *Net Saved* total, alongside a *Total Saved Since You Joined* card.
- **Export to PDF & Excel (`.xlsx`):** generate formatted PDF reports (with summary stats, charts, category breakdowns, and monthly tables) or multi-sheet Excel workbooks (including summary, monthly, category, and transaction sheets).

### Family Sharing
- Add family members by **Google email** with automatic name lookup and mutual approval (`PENDING` / `APPROVED` / `DECLINED`).
- View approved family members' expenses, incomes, and budgets.
- Combined **Family Insights** across all approved members.
- Notifications for incoming family link requests.

### Reminders & Notifications
- Customizable **expense reminders** (enabled by default with a 1-hour repeat option and configurable active hours window).
- Automatically rescheduled after device reboot via `BOOT_COMPLETED`.

### Accounts, Sync & Backup
- **Dual registration:** start locally with just a name (3–40 validated characters with cooldown guard against rapid local re-registration) or sign in with **Google** (Firebase Auth + Credential Manager).
- **Upgrade anytime:** local users can link a Google account in Settings to turn on cloud backup without losing existing data.
- **Offline-first cloud sync:** Room is the source of truth on the device; Cloud Firestore mirrors your data automatically a few seconds after changes and on demand via *Settings → Backup → Back up now*.
- **Account controls:** *Sign out* (backs up first for Google accounts) and *Delete account* (removes cloud data and the account).

### Security, Privacy & UI
- Optional **fingerprint / biometric lock** (with device PIN or pattern fallback). Prompts when the app launches fresh — not when returning from recents or rotating the screen.
- **Adaptive theme:** dark teal branding with *Follow System Settings*, *Light Mode*, and *Dark Mode*.
- **Polished UX:** smooth motion transitions, skeleton loading states, and a side drawer linking to Home, Insights (Personal / Family), Budgets, Family, Profile, Settings, What's New, Help & Feedback, and App Info.
- **Privacy first:** no third-party ad tracking; bill scanning runs on device; biometrics are handled by Android; cloud data is restricted to your signed-in account and approved family members.

---

## Tech Stack

| Area | Technology & Version |
|---|---|
| Language & UI | Kotlin `2.2.10`, Jetpack Compose (BOM `2026.02.01`), Material 3, Material Icons Core |
| Architecture | MVVM (`ViewModel` + Compose State / Kotlin Coroutines & Flow) |
| Local Storage | Room `2.8.5` (with KSP `2.3.6`, migrations v5 → v13), DataStore Preferences `1.1.7` |
| Cloud & Auth | Firebase BoM `34.17.0` (Firebase Auth, Cloud Firestore), Google Services `4.6.0` |
| Sign-In | AndroidX Credentials `1.3.0`, Google ID `1.1.1` |
| Bill Scanning | ML Kit Document Scanner `16.0.0`, ML Kit Text Recognition `16.0.1` |
| Biometrics | AndroidX Biometric `1.1.0`, Fragment KTX `1.8.5` |
| Exports | Android `PdfDocument` (PDF), custom OOXML ZIP writer (`.xlsx` Excel) |
| Build & SDK | AGP `9.5.3`, `minSdk 26`, `targetSdk 37`, `compileSdk 37`, Java 11 |

---

## Project Structure

```text
app/src/main/
├── ic_launcher-playstore.png        512×512 app logo
├── AndroidManifest.xml              Permissions, MainActivity, ReminderReceiver
├── res/                             Drawables (incl. spendwit_logo.webp), mipmaps, themes
└── java/com/example/spendwit/
    ├── MainActivity.kt              Navigation/screen switching, theme, drawer, biometric gate
    ├── ExpenseViewModel.kt          App state, sync orchestration, sign-out, account deletion
    ├── ExpensesListScreen.kt        Home: meter, month switcher, search, filters, sorting
    ├── ExpenseScreen.kt             Add/edit expenses & incomes, bill scan trigger, recurring rules
    ├── BudgetScreen.kt              Monthly category budgets & threshold progress
    ├── InsightsScreen.kt            Personal & Family insights (monthly, yearly, custom range)
    ├── InsightsPdfExporter.kt       Formatted PDF report generator
    ├── InsightsExcelExporter.kt     Multi-sheet .xlsx Excel workbook generator
    ├── FamilyScreen.kt              Family requests, approvals, and member data viewer
    ├── ProfileScreen.kt             Profile details & fingerprint lock toggle
    ├── SettingsScreen.kt            Display theme, reminders, cloud backup, account actions
    ├── SignInScreen.kt              Local (name-only) & Google sign-in welcome screen
    ├── SupportScreens.kt            What's New, Help & Feedback (FAQ), and App Info screens
    ├── DrawerMenu.kt                Navigation drawer with Personal/Family Insights submenu
    ├── Components.kt                Shared UI components, pickers, dropdowns, and rows
    ├── Motion.kt, Skeleton.kt       Animation helpers & skeleton placeholders
    ├── BillScanner.kt               ML Kit Document Scanner + OCR receipt parser
    ├── BiometricLock.kt             Biometric status checks, prompt, and lock screen
    ├── ReminderManager.kt           Notification channels, scheduled reminders, budget & family alerts
    ├── ReminderReceiver.kt          Alarm & BOOT_COMPLETED broadcast receiver
    ├── GoogleAuth.kt                Credential Manager Google sign-in & re-authentication
    ├── SyncManager.kt               Offline-first Firestore backup/restore & family linking
    ├── Categories.kt                Default categories, custom category merging & savings sets
    ├── TestData.kt                  Debug-only external JSON sample data loader
    ├── TaskExt.kt                   Coroutine await helpers for Firebase tasks
    ├── data/
    │   ├── AppDatabase.kt           Room database (v13) with explicit migrations
    │   ├── Expense.kt, ExpenseDao.kt
    │   ├── Income.kt, IncomeDao.kt
    │   ├── Budget.kt, BudgetDao.kt
    │   ├── FamilyMember.kt, FamilyMemberDao.kt
    │   ├── CustomCategory.kt, CustomCategoryDao.kt
    │   └── UserPreferences.kt       DataStore: profile, theme, lock, reminders, sync state
    └── ui/theme/                    Colors, typography, and Material 3 theme
```

Unit tests live under `app/src/test/java/com/example/spendwit/` covering bill parsing, custom categories, family insights merging, recurring logic, Excel export, and local registration cooldown guards.

---

## How It Works

### Data Model & Offline-First Sync
- **Money is stored in cents (`Long`)** to avoid floating-point rounding errors and formatted for display in Indian rupees (`₹`).
- Every synced record uses a **string ID** (UUID, or deterministic SHA-256 hash ID for custom categories), an `updatedAt` timestamp, a `deleted` soft-delete flag, and a `dirty` upload flag.
- **Push:** dirty records are uploaded to Firestore in batches a few seconds after changes (and on *Back up now*).
- **Pull:** on sign-in and launch, records changed since the last sync are downloaded using `serverUpdatedAt` to avoid device clock skew.
- **Conflicts:** last-write-wins based on `updatedAt`. A coroutine `Mutex` guarantees only one sync runs at a time.

### Cloud Firestore Layout

```text
users/{uid}/expenses/{entryId}
users/{uid}/incomes/{entryId}
users/{uid}/budgets/{budgetId}
users/{uid}/family_members/{memberId}
users/{uid}/custom_categories/{categoryId}

user_index/{lowercaseEmail}
family_links/{uidA_uidB}
```

---

## Getting Started

### Prerequisites
- A recent version of **Android Studio**
- A Google account (only required if you want to enable Google Sign-In, Cloud Backup, and Family Sharing)

### 1. Open the project
Open the `SpendWit` directory in Android Studio and let Gradle sync.

> `gradle.properties` includes `android.disallowKotlinSourceSets=false` so KSP works cleanly with Android Gradle Plugin 9's built-in Kotlin support.

### 2. Configure Firebase
1. In the [Firebase Console](https://console.firebase.google.com), create a project.
2. Add an Android app with package name `com.app.spendwit` (set as `applicationId` in `app/build.gradle.kts`; the source namespace is `com.example.spendwit`).
3. Run the `signingReport` Gradle task (`app → Tasks → android → signingReport`) and add your **debug SHA-1** under **Project settings → Your apps → Add fingerprint**.
4. Enable **Authentication → Sign-in method → Google** with a support email.
5. Create a **Cloud Firestore** database in production mode.
6. Publish the following **Firestore Security Rules**:

```text
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /user_index/{email} {
      allow read: if request.auth != null;
      allow write: if request.auth != null
        && request.auth.token.email != null
        && request.auth.token.email.lower() == email;
    }

    match /family_links/{linkId} {
      allow read: if request.auth != null
        && (resource == null || request.auth.uid in resource.data.participants);
      allow create: if request.auth != null
        && request.auth.uid == request.resource.data.requesterUid
        && request.auth.uid in request.resource.data.participants
        && request.resource.data.status == 'PENDING';
      allow update, delete: if request.auth != null
        && request.auth.uid in resource.data.participants;
    }

    function isApprovedFamily(ownerUid) {
      let pairId = request.auth.uid < ownerUid
        ? request.auth.uid + "_" + ownerUid
        : ownerUid + "_" + request.auth.uid;
      return exists(/databases/$(database)/documents/family_links/$(pairId))
        && get(/databases/$(database)/documents/family_links/$(pairId)).data.status == 'APPROVED';
    }

    match /users/{uid} {
      allow read, write: if request.auth != null && request.auth.uid == uid;

      match /{collection}/{docId} {
        allow read: if request.auth != null && (
          request.auth.uid == uid ||
          (collection in ['expenses', 'incomes', 'budgets'] && isApprovedFamily(uid))
        );
        allow write: if request.auth != null && request.auth.uid == uid;
      }
    }
  }
}
```

7. Download **`google-services.json`** *after* enabling Google sign-in and place it in `app/google-services.json`.

### 3. Build & run
Select a physical device or an emulator with Google Play (for Google Sign-In and ML Kit Document Scanner) and click **Run**.

To run unit tests from the command line:

```bash
./gradlew testDebugUnitTest
```

### Sample Data (Debug Builds Only)
In debug builds, `TestData.kt` checks for an optional `spendwit_testdata.json` file in the app's external files directory (`context.getExternalFilesDir(null)`). Test entries are kept isolated from real cloud-synced records, and deleting the file removes them on the next launch. Release builds ignore this completely.

---

## Building a Release APK

1. In Android Studio, open **Build → Generate Signed App Bundle / APK** and choose **APK**.
2. Create or select a keystore stored **outside the project** and keep it backed up securely (never commit it).
3. Select the **release** build variant.
4. Register the release keystore's **SHA-1** fingerprint in Firebase and download an updated `google-services.json`, or Google Sign-In will fail in release builds.
5. For future updates, sign with the same key and increment `versionCode` in `app/build.gradle.kts`.

---

## Troubleshooting

| Problem | Likely cause and fix |
|---|---|
| Google sign-in fails with code 10 or developer console error | Package name or SHA-1 mismatch in Firebase, or `google-services.json` was downloaded before enabling Google Sign-In. Update settings and re-download `google-services.json`. |
| "No Google account found" | Add a Google account in device/emulator settings. |
| Cloud backup isn't updating | Confirm Firestore rules are published and inspect Logcat with tag `SpendWitSync`. |
| "App not installed" | An existing copy is signed with a different key (uninstall it first), the APK is incomplete, or storage is low. |
| Fingerprint row says "No fingerprint added" | Enroll a biometric in Android Settings and return to the app. |

---

## License

No license has been chosen yet. Until one is added, all rights are reserved by the author.
