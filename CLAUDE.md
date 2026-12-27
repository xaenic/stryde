# Stryde

Android app for logging daily physical activity (hiking, jogging, motorcycle rides, and more). Goal: be active in 2027. Single user, offline-first, no account.

## Stack

- Kotlin 2.5, AGP 9.5 (built-in Kotlin: there is **no** `org.jetbrains.kotlin.android` plugin), Gradle 9.9, JDK 17 toolchain
- compileSdk 37.1, targetSdk 36, minSdk 26
- Jetpack Compose (BOM 2026.12) + Material 3, dark theme only
- Navigation Compose 2.10 with type-safe `@Serializable` routes
- Room 2.8 (KSP) for data, DataStore Preferences for settings
- Coil 3 for images, WorkManager available for background work
- No DI framework: `AppGraph` in `DailyActiveApp.kt` is the container; reach it with `appGraph()` / `graphViewModel { }` (ui/Overview.kt)
- All versions live in `gradle/libs.versions.toml`. Add dependencies there, never inline.

## Build and test

Use Android Studio's JDK:

```sh
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"   # Git Bash
./gradlew assembleDebug testDebugUnitTest
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Emulator: `Pixel_8_Pro_API_35`. adb may also list a TV on the local network: never install there.

## Releases and in-app updates

- The app checks `https://github.com/xaenic/stryde/releases/latest/download/latest.json` (`update/Updater.kt`) at most every 6 hours. It shows `UpdatePrompt`, downloads the APK, verifies its SHA-256 and opens Android's installer. Settings → About has a manual "Check now".
- To publish:
  1. Bump `versionCode` (+1) **and** `versionName` in `app/build.gradle.kts`, then commit and push.
  2. Run `tools/release.sh "What's new"`. It builds the signed release, writes `latest.json` and creates the GitHub release `v<versionName>` with `Stryde.apk`.
- Release builds are signed with `keystore/daily-active-release.jks` (passwords are in `keystore.properties`). Both are **gitignored and exist only on this PC**. If the key is lost, installed apps can never be updated: keep a backup. Never commit them.
- Stable download link: https://github.com/xaenic/stryde/releases/latest/download/Stryde.apk
- R8 is **off** for release builds until the release APK has been tested on a real phone. Re-enable `isMinifyEnabled`/`isShrinkResources` only after that.
- `AppLaunchTest` (Robolectric, SDK 34) launches the real app and opens every tab. Keep it passing; it's the only check that runs without a device.

## Layout

```
app/src/main/java/com/dailyactive/
  DailyActiveApp.kt     Application + AppGraph (db, repositories, settings)
  MainActivity.kt       system splash -> theme -> AppNav + SplashOverlay
  data/                 Room entities, DAOs, AppDatabase, repositories, PhotoStore, Settings (DataStore)
  domain/               Pure Kotlin: streaks, goals, formatting, built-in types. No Android imports. Unit-test here.
  ui/
    Overview.kt         OverviewViewModel: the shared derived state (sessions, streaks, week) for every tab
    theme/              Theme.kt (DA palette, fonts, typography), Motion.kt (all animation helpers)
    components/         DACard, ActivityBadge/ActivityIcons, ProgressRing, ProgressBar, StatTile, SectionHeader, EmptyState
    nav/AppNav.kt       Routes, Nav actions, NavHost transitions, floating bottom bar
    splash/             SplashOverlay (cold-start intro)
    home/ history/ stats/ settings/ log/   one package per screen
app/src/test/           JVM unit tests (domain logic)
```

## Conventions

**Data**
- **1.0.0 is public: people's history is in Room.** Schema version 1 shipped. Every schema change must bump `AppDatabase.version` and add a Migration (or AutoMigration), and keep `app/schemas/` committed. Upgrades never drop data; only downgrades may (`fallbackToDestructiveMigrationOnDowngrade`).
- New DataStore keys need safe defaults, because existing users won't have them.
- `Session.epochDay` is the local start date. `SessionRepository.save` derives it, so never set it by hand.
- Distances are stored in **meters** and durations in **seconds**. Convert only for display (`domain/Format.kt`) and respect `AppSettings.useMiles`.
- Activity type ids are stable strings, so never rename one. Types with `countsAsActive = false` (motorcycle) are logged but don't count toward streaks or goals.
- Photos are copied into `filesDir/photos` by `PhotoStore`. Use the system photo picker, which needs no storage permission.
- Weeks start on Monday (`weekStart`). The goal year comes from `AppSettings.goalYear` (default 2027), so don't hard-code 2027.

**UI**
- Use the colours from `DA` (ui/theme/Theme.kt): volt is the primary colour, sunrise is warm and secondary, sky is cool. Don't use raw hex colours in screens.
- Headlines use Bricolage Grotesque (`DAFonts.display`) and body text uses Plus Jakarta Sans. Use the `MaterialTheme.typography` slots and `Eyebrow` for section labels.
- Build cards with `DACard`. Give each screen one `CardTone.Hero` card (Today's streak, Stats' active days); use `CardTone.Quiet` for secondary entries. Spacing follows 4/8/12/16/24 dp. Numbers that change use `TextStyle.tabular()`.
- The optional cards on Today are `HomeCard` entries (`domain/HomeLayout.kt`), grouped and ordered by the user in the Customize Today sheet (stored in its own DataStore file, `home_layout`). Add a new Home card there and in the `when` in HomeScreen. Never rename a card id, because ids are LazyColumn keys and saved layouts.
- Lists are `LazyColumn`s padded with `BottomBarClearance` at the bottom so content clears the floating bar.
- Screens get a `Nav` (ui/nav/AppNav.kt), never a NavController. To add a screen, add a route to `Routes`, a `composable<Route>` entry and, if it's needed, a method on `Nav`.
- Main-tab data comes from `overviewViewModel()`, which is scoped to the activity. Screen-specific state goes in its own ViewModel built with `graphViewModel(key) { ... }`.

**Motion** (same rules as miru-android, all in `ui/theme/Motion.kt`)
- Animate only `graphicsLayer` properties (alpha, scale, translation), never layout size.
- Entrances use `Modifier.scaleUp(id)` for cards and rows, `slideUp(id)` for headers and sections, and `slideIn(id)` for horizontal rows. Each takes a stable id so it doesn't replay on scroll-back.
- Feedback uses `Modifier.pop(trigger)` for a small bounce on state change.
- Nothing fades. Screens slide (`ui/nav/NavMotion.kt`): forward comes in from the right, back reverses and follows the predictive-back gesture, and tabs push sideways toward the tapped tab. Dialog windows rise from the bottom (`res/values/styles_motion.xml`), and entrances move from a small offset at full opacity. Alpha animates only when it is the content itself, such as a pulsing dot. Don't use `fadeIn`/`fadeOut`/`Crossfade`.
- Pressed states scale (`Modifier.pressClickable` / `pressScale`, or `DACard(onClick)`) instead of a fading ripple.
- AppNav's `composable<Route>` is the one in NavMotion.kt, which paints the background so sliding screens cover each other. Don't import navigation-compose's `composable` in AppNav.kt.
- Durations go through `LocalSpeed.current.ms(n)`. Speed 0 means motion is off (from Settings, or the system "Remove animations"), so always handle 0.
- Easings: `EnterEasing` for entrances, `MoveEasing` between resting states, `overshoot()` only for small playful beats.
- Charts and rings are drawn on Canvas and grow in on first show. No chart libraries.
- The splash (`ui/splash/SplashOverlay.kt`) is a pure function of one clock. Its frame 0 must match `res/drawable/splash_start.xml`.

**Code**
- Keep pure logic in `domain/` with unit tests. Compose files hold UI only.
- Comments explain why, not what. Keep files focused, one screen or feature per file.
- Commit messages are imperative and describe the user-facing change.
