# وِصَال (Wesal) — Android Application

Production-ready offline Android application wrapping the complete original **وِصَال | Wesal** web application with native Android integrations.

## Architecture Note
Because this project was built in a native Android Studio / Gradle environment (without Node/Capacitor CLI tooling), the app embeds the **exact bundled HTML, CSS, JavaScript, SVG animations, icons, and fonts** directly inside `app/src/main/assets/www/` and serves them offline via `WesalAssetLoader` (`https://appassets.androidplatform.net/assets/www/index.html`) inside a hardened Android `WebView` with a native Kotlin bridge (`window.WesalNative`).

This delivers the same architecture and advantages as Capacitor with **zero Node/npm runtime dependency**, smaller APK size, faster launch, and complete offline privacy.

## Preserved Features (100%)
- **Home**: Personalized onboarding, husband/wife account switching, daily tips, age/weight/BMI-based personalized advice, check-in notifications, upcoming reminder preview, sharing & ad-free referral rewards.
- **Games & Challenges**: 3D animated Desire Dice (3 difficulty levels + timer), Dares with non-repeating deck/scoreboard/prize, Truth Cards, Spinning Passion Wheel, Secret Desire Match, Custom Content Manager, and preference filtering.
- **Positions & Education**: All 18 animated two-tone vector positions, smart filters (fitness, weight, length/depth, goal, preference style), auto health recommendation, favorites & tried status, random Position Wheel, and educational articles.
- **Health & AI Counselor**: Separate husband/wife health profiles, BMI calculator, interactive Kegel trainer, animated workouts, daily habits, and local rule-based AI counselor chat.
- **Plans & Reminders**: Predefined plans, custom plan creation/deletion, step progress tracking, and native local reminders.
- **Privacy & Security**: Calculator camouflage mode, PIN unlock protection, 100% local persistence (`localStorage` + local `SharedPreferences` backup mirror), no backend/cloud database, and no `INTERNET` permission required by the app itself.

## Native Android Integrations
- **Offline Assets**: Compiled Tailwind CSS v3.4 (`styles/tailwind.css`) and full Arabic-capable `Cairo` & `Tajawal` TTF font weights (`fonts/*.ttf`) bundled locally inside APK assets. Zero runtime CDN requests.
- **Native Local Notifications**: `WesalNotificationScheduler` + `WesalNotificationReceiver` using `AlarmManager.setAndAllowWhileIdle` and Android Notification Channels (`wesal_reminders`, `wesal_checkin`), working even when the app is closed.
- **Reboot & Update Recovery**: `WesalBootReceiver` restores scheduled reminders and daily/bi-daily check-ins after `BOOT_COMPLETED` or `MY_PACKAGE_REPLACED`.
- **Android 13+ Runtime Permission**: Requests `POST_NOTIFICATIONS` via `ActivityResultContracts.RequestPermission`.
- **Android Back Button**: Closes open modals first, exits to home screen safely without revealing Wesal when in camouflage mode, returns to Home from secondary tabs, and prompts for Arabic exit confirmation on Home.
- **Native Sharing & Clipboard**: Opens WhatsApp / WhatsApp Business directly (with graceful `wa.me` / share-sheet fallback), Android Share Sheet (`ACTION_SEND`), and `ClipboardManager`.
- **Splash Screen & Adaptive Icon**: Dark velvet (`#0B0711`) splash screen and adaptive launcher icons generated directly from the provided `icon-512.png`.
- **Edge-to-Edge & Keyboard Handling**: `enableEdgeToEdge()` with dark system bars, `WindowInsets.safeDrawing` + `ime` padding, and `adjustResize`.

## Project Configuration
- **Application ID**: `com.wesal.app`
- **App Name**: `وِصَال`
- **Default Language / Direction**: Arabic (`ar`, `RTL`)
- **Orientation**: Portrait
- **Minimum SDK**: Android 8.0 (`API 26`)
- **Target / Compile SDK**: `API 37`
- **Permissions**: `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `VIBRATE` (minimal, Google Play compliant)

## Key Files
- `app/src/main/assets/www/index.html` — Complete Wesal frontend (offline-bundled, JS syntax verified)
- `app/src/main/assets/www/styles/tailwind.css` — Compiled minified Tailwind CSS
- `app/src/main/assets/www/styles/fonts.css` — Local `@font-face` rules
- `app/src/main/assets/www/fonts/` — Full Arabic + Latin Cairo & Tajawal TTF font weights
- `app/src/main/assets/www/privacy-policy.html` (also copied to root `privacy-policy.html`)
- `app/src/main/java/com/example/MainActivity.kt` — WebView host, splash screen, insets, back handling
- `app/src/main/java/com/example/wesal/WesalAssetLoader.kt` — Local HTTPS asset loader
- `app/src/main/java/com/example/wesal/WesalJsBridge.kt` — Native JS bridge
- `app/src/main/java/com/example/wesal/WesalNotificationScheduler.kt` — AlarmManager & NotificationChannels
- `app/src/main/java/com/example/wesal/WesalNotificationReceiver.kt` — Background notification receiver
- `app/src/main/java/com/example/wesal/WesalBootReceiver.kt` — Reboot & app-update alarm restoration
- `app/src/main/java/com/example/wesal/WesalPreferences.kt` — Local-only alarm & backup storage

## Build & Deployment Guide

### 1. Prerequisites
- **Android Studio** (latest stable Hedgehog / Koala / Ladybug / Meerkat / Narwhal)
- **JDK 17+** (bundled with Android Studio)
- **Android SDK** matching `compileSdk` in `app/build.gradle.kts`

### 2. Opening in Android Studio
1. Extract/open this project root folder in Android Studio.
2. Let Gradle sync dependencies automatically.

### 3. Running on a Physical Android Device
1. Enable **Developer Options** and **USB Debugging** on your Android phone.
2. Connect via USB and select your device in Android Studio.
3. Click **Run** (`Shift+F10`).

### 4. Generating a Debug APK
From the project root:
```bash
./gradlew :app:assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`

### 5. Generating a Signed Release APK
1. Create a release keystore (keep it safe and backed up!):
```bash
keytool -genkey -v -keystore my-upload-key.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload
```
2. Set environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) or use Android Studio's **Build → Generate Signed Bundle / APK...**
3. Run:
```bash
./gradlew :app:assembleRelease
```
Output: `app/build/outputs/apk/release/app-release.apk`

### 6. Generating an Android App Bundle (AAB) for Google Play
```bash
./gradlew :app:bundleRelease
```
Output: `app/build/outputs/bundle/release/app-release.aab`

### 7. Google Play Store Submission Checklist
- Host `privacy-policy.html` on a public HTTPS URL and add it in Play Console **App content → Privacy policy**.
- Update the support contact email inside `privacy-policy.html`.
- Complete the **Content rating** questionnaire accurately (target audience: adults / married couples 18+).
- Complete the **Data safety** form (no data collected or shared off-device).
- Upload store listing screenshots (Arabic RTL), feature graphic (1024×500), and the 512×512 app icon (`app/src/main/assets/www/icon-512.png`).
- Increment `versionCode` and `versionName` in `app/build.gradle.kts` for every new release.
- Note on in-app ad-free toggle: The existing HTML includes a demo activation button (`activatePermanentAdFree(true)`) ready to be wired to **Google Play Billing** before commercial launch if you plan to sell permanent ad removal.
