# Rabbithole

A Wikipedia reader for Android that tracks what you've actually *read* (not just opened) and
turns your exploration into a living knowledge graph. Free app; see the end of this file for what leaves the device.

## Status

Phases 1-5 of [`plan.md`](plan.md) are implemented and the debug APK builds and packages:

- **Reader** - featured + recent home, Wikipedia search, article rendering in a themed WebView,
  in-article find, table of contents, link previews, fullscreen pinch-zoom images, multi-language.
- **Read tracking** - engaged (screen-on, foregrounded) time per article vs an estimated read time
  from word count and a configurable WPM. Sessions are logged; the clock pauses on background/screen-off.
- **Graph** - every article read becomes a node (lead image + title, sized by engaged/estimated
  ratio); following a link draws an edge. Force-directed layout, pan/zoom, tap a node for its stats.
- **Statistics** - total minutes, words read, equivalent book pages/books, day streak, weekly chart.

Phase 6 (release) and Phase 7 (offline) are not started.

## Stack

Kotlin + Jetpack Compose (Material 3), Navigation Compose, Room, DataStore, Retrofit/OkHttp/Moshi,
Coil. `minSdk` 26, `compileSdk`/`targetSdk` 35. Manual DI via `AppContainer` (no Hilt).

## Build

```bash
./gradlew :app:assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk`.

## Project layout

```
app/src/main/java/com/rabbithole/app/
  data/            Room (entities, DAOs, db), settings (DataStore), ReadingRepository
  data/remote/     Wikipedia REST + Action API service, repository, DTOs
  domain/          plain models
  di/              AppContainer + ViewModel factory helpers
  feature/         article, home, settings, graph, detail, stats
  ui/              theme, navigation, common widgets
```

Data is stored in the app's private Room database and DataStore. Two things leave the device: read-only
requests to Wikipedia, and, when an OpenRouter key is built in, the reading history sent with each
request for suggestions.
