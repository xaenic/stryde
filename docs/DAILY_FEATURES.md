# Daily features

The daily Orca automation ("Stryde daily feature") ships one new feature per run and records it here, so later runs don't repeat or undo one. Read this before picking a feature, and add a line when one ships.

## Already in the app (1.1.0)

Logging with photos, templates and quick log; GPS tracking with auto-pause; streaks, weekly and per-type goals, plan days; stats and charts; achievements, levels, challenges; weight; steps; widget and quick-settings tile; onboarding; backup and restore; share cards; Stryde Cloud and friends (needs Supabase); Health Connect import/export and heart rate; OpenStreetMap routes, heatmap, saved trails, offline areas; voice coach, pace targets, intervals; 2027 Year in Review; motorcycle garage, fuel, maintenance, gear wear; water, sleep, readiness, training load; themes, accents, English/Spanish/Filipino; Wear OS app, tile, complications; Amazfit Bip 6 (Zepp OS) app and phone bridge; in-app updates. Also already built (found 2026-12-27, were listed as ideas): streak freezes, History search and filters, elevation profile on session detail.

## Ideas not built yet

Pick from here or add your own. Prefer small, complete, offline features that help someone stay active in 2027.

- Home-screen widget for water and readiness
- Weather on sessions (offline-safe: optional, cached)
- Activity notes with templates and checklists (a gear checklist before a hike)

## Shipped by the automation

<!-- One line per run: date, version, feature, commit. Newest last. -->
- 2026-12-27 · 1.1.1 · Trail difficulty and estimated time · Each favourite trail shows Easy/Moderate/Hard/Strenuous and an expected time from your own recent pace for that activity (Naismith climb adjustment), or a typical pace.
- 2026-12-27 · 1.1.2 · Year calendar heatmap (coordinator) · History has a Calendar view: a year heatmap by active minutes, month grids and a day sheet with that day's sessions and Log activity for that date.
- 2026-12-27 · 1.1.3 · Personal records (coordinator) · Fastest 1K, mile, 5K, 10K, half and full marathon from GPS, plus longest and highest, on a Records screen from Stats, with a New PR celebration on save.
- 2026-12-27 · 1.1.4 · GPX and CSV export, GPX import (coordinator) · Export a session's route as GPX, export sessions as an Excel-safe CSV from History, and import a .gpx as a favourite trail or a past session.
- 2026-12-27 · 1.1.5 · Background reliability (coordinator) · Recording and intervals survive the app being swiped or killed and resume the same session; battery optimisation prompt and phone-brand tips in Settings → Background; opt-in watch link service for the Bip 6; background update check.
- 2026-12-27 · 1.1.6 · UI polish and fade-free transitions (coordinator) · Screens slide (shared axis, predictive back), tabs slide by direction, sheets rise; Today grouped with one hero card and a Customize Today sheet; tabular figures, press-scale and haptics.
- 2026-12-27 · 1.1.7 · Strava-style maps (coordinator) · Full-screen recording map with heading arrow, re-center and a stats sheet; Dark/Standard/Topo map styles; pace-coloured hero map, splits, elevation and pace charts linked to the map; route thumbnails in History and Home.
- 2026-12-27 · 1.1.8 · Discover trails, route replay, discard (coordinator) · OpenStreetMap hiking, running, cycling and ride trails near you or a searched place, saved or followed in one tap; route replay with scrubbing and speeds; discard a recording; GPS filtering, smoothing and a signal badge.
- 2026-12-28 · 1.3.0 · Strava-style pack (coordinator) · Segments with your own leaderboard and medals (DB 6→7); route builder on the map (Trails → Plan a route); matched activities on a session plus a Progress chart (this year vs last) on Stats; automatic titles like "Morning Run" and per-activity best efforts ranked with medals.
- 2026-12-28 · 1.3.1 · Stretching and mobility routines · A Stretch card on Today opens four guided routines (post-run legs, morning mobility, hips and lower back, after a ride) with quick/standard/long holds, a countdown ring per side, skip/back/pause, haptic cues, the screen kept awake, and Log it to save the time.
- 2026-12-28 · 1.4.0 · Strava/AllTrails pack 2 (coordinator) · Analysis screen with a scrubbable elevation profile, splits and pace chart; race your past self live (ahead/behind pill, ghost dot); safety contacts, share location by text, back-by check-in and an emergency card; map pins and photo spots on sessions, trails and GPX (DB 7→8).
- 2026-12-29 · 1.4.1 · Weekly summary notification · Settings → Reminders has a Weekly summary (off by default, Sundays at 19:00, time adjustable): active days vs goal, active minutes, sessions, distance, the change from last week and your top activity; tapping it opens the app.
- 2026-12-30 · 1.4.2 · Create your own challenge · Challenges has Create your own: pick active days, distance, sessions or minutes, a month and optionally one activity; the target starts from your last 90 days plus a little more; your challenges show first with a per-day pace to finish, can be deleted, and travel in backups (DB 8→9).
- 2026-12-31 · 1.4.3 · Smart daily reminder · Settings → Reminders → Daily reminder has Smart timing (off by default): it learns your usual start from the last six weeks (weekdays and weekends apart), nudges you 30 minutes before, skips days you were already active, and keeps your chosen time until it has 4 sessions to learn from.
