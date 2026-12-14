# Rabbithole

A Wikipedia reader for Android that measures what you actually read, not just what you opened, and turns your link-following into a map of rabbit holes.

Most readers keep a list of opened pages. Rabbithole times how long each article was really on screen while you were active, compares that with an estimated read time, and records how you got from one article to the next. From that it builds chains of followed links ("rabbit holes"), reading statistics by subject, and suggestions for what to read next.

## Status

Personal project, version 0.1.0, as of December 2026. The app is built and installed from source; it is not published on Google Play and there are no release downloads. There are no automated tests yet. CI builds the debug APK on every push.

## What it does

- **Reader**: home screen with featured and recently read articles, Wikipedia search, articles rendered in a themed WebView (dark by default), in-article find, table of contents, link previews, fullscreen pinch-zoom images, back and forward history, and a choice of article language. Search on English Wikipedia also matches Swedish titles and returns the English article.
- **Read tracking**: engaged time per article (screen on, app in the foreground, not idle) against an estimated read time from the word count and a configurable words-per-minute. The clock pauses after 60 seconds without interaction (configurable). Scroll position is restored when you come back.
- **Rabbit holes**: an unbroken run of link taps becomes one hole, drawn as a tree with the article's lead image in each circle, sized by reading time. A pause of more than 30 minutes ends a hole. A map view shows all holes together, grouped by topic.
- **Statistics**: total minutes, words read, equivalent book pages and books, day streak, a weekly chart, personal records, the 25 longest-read articles, and reading time by category in two levels. Categories come from Wikipedia's own topic model and Wikidata, not keyword matching.
- **Offline**: the text of every article you have opened is kept on the device, images are cached for 30 days, and a History screen lists everything you have opened.
- **Picked for you** (optional): suggestions for what to read next, with a short profile of you as a reader. Roughly two thirds of the suggestions are in subjects you have not read about. Every suggested title is checked against Wikipedia before it is shown.
- **Event log**: everything is also written to an append-only log, so views can be rebuilt or redefined later without losing history.

## Privacy

Reading history, sessions and settings are stored only in the app's private storage on the device. There is no account and no backend of its own.

The app talks to these services:

- Wikipedia and Wikimedia, to fetch articles, images, search results and topic labels.
- Wikidata, to look up what kind of thing an article is about (person, event, place).
- OpenRouter, **only if the app was built with an OpenRouter key**. "Picked for you" then sends your list of read articles (titles, reading minutes, dates and categories) to a language model through OpenRouter, and refreshes automatically as you read more. Without a key the feature is off and nothing is sent.

## Build

You need JDK 17 and the Android SDK (`compileSdk` 35, `minSdk` 26).

```bash
./gradlew :app:assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk`.

To enable "Picked for you", add your own OpenRouter key to `local.properties` (git-ignored) before building:

```properties
openrouter.apiKey=sk-or-...
```

The key is compiled into the APK, so do not share an APK built with your key.

A release build expects a `keystore.properties` file in the repo root (git-ignored) with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

## Stack

Kotlin, Jetpack Compose (Material 3), Navigation Compose, Room, DataStore, Retrofit, OkHttp, Moshi and Coil. Manual dependency injection through `AppContainer`, no Hilt. Portrait only.

## Project layout

```
app/src/main/java/com/rabbithole/app/
  data/            ReadingRepository, EventLog, OfflineStore, TopicFetcher, Recommender
  data/local/      Room entities, DAOs and database
  data/remote/     Wikipedia REST and Action API service, repository, DTOs
  data/settings/   settings in DataStore
  domain/          plain models
  di/              AppContainer and ViewModel factory helpers
  feature/         article, home, holes, graph, stats, history, detail, settings
  ui/              theme, navigation, common widgets
.github/workflows/android.yml   CI: assembles the debug APK and uploads it as an artifact
```

Rabbithole is not affiliated with Wikipedia or the Wikimedia Foundation.
