# Daily Active

An Android app for logging your daily physical activity — hiking, jogging, motorcycle rides, walking, cycling, gym, swimming and your own custom activities. Goal: be physically active in 2027.

## Download

**[⬇ Download the latest APK](https://github.com/xaenic/daily-active/releases/latest/download/DailyActive.apk)** (Android 8.0+)

Open the file on your phone and allow "Install unknown apps" for your browser when Android asks. The app updates itself: when a new version is released it offers the update in-app (Settings → About → Check now).

## Features

- **Logging** — type, date, duration, distance, effort, mood, place, notes, tags and photos; templates, "log again", a live stopwatch, and live **GPS tracking** with route map, splits and elevation.
- **Streaks & goals** — daily streak with freezes, weekly days/minutes goals, per-activity goals, a weekly plan, 2027 year goals.
- **Gamification** — 46 badges, levels & XP, 2027 challenges, celebrations.
- **Stats** — year heatmap, weekly bars, activity mix, personal records, monthly summaries, calendar, goal projections.
- **Wellness** — body weight log, step counter, daily tips, "On this day" memories.
- **Android** — reminders and streak-at-risk alerts, home-screen widget, shortcuts, Quick Settings tile, JSON backup/restore, CSV export, shareable session cards.

All data stays on your phone (offline-first, no account). Use Settings → Data to back it up.

## Build

Kotlin · Jetpack Compose · Room. See `CLAUDE.md` for the stack and conventions.

```sh
./gradlew assembleDebug testDebugUnitTest
```
