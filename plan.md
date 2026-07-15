# Rabbithole - Project Plan

A Wikipedia reader that tracks what you've actually read and grows your knowledge graph. **Free app**, on-device data only.

## Phase 0 - Play Account Setup
*Slowest/most bureaucratic part - start this first, runs in parallel with building.*
- [ ] Register new Play Developer account under **mrconter1@gmail.com** as "Yourself" (Personal) - old ThinkInc2 account is closed for inactivity, $25 gone, not recoverable
- [ ] Pay $25 one-time fee, complete government-ID verification
- [ ] (Optional) Invite rasmus.lindahl1996@gmail.com as admin to operate from preferred email
- [ ] Pick a reusable developer/publisher name (no "Wiki"/"Wikipedia" - affiliation risk)

## Phase 1 - Foundation
- [ ] Name: **Rabbithole** (verify Play Store name availability + domain before building branding)
- [ ] Stack: **Kotlin + Jetpack Compose** (native Android); WebView + JS bridge for article rendering; Room/SQLite for local data
- [ ] Set up project, repo, CI
- [ ] Wikipedia REST API integration (fetch article, search, featured content)
- [ ] Basic app shell: navigation, theming, **dark mode default**

## Phase 2 - Core Reader (Wikipedia UI)
*Goal: a pleasant, complete Wikipedia reading app on its own.*

**Home**
- [ ] Home page: featured articles, last read articles
- [ ] Wikipedia search from home
- [ ] Language selector (top right)

**Article view**

*Top bar*
- [ ] Back + forward buttons (page navigation, history stack)
- [ ] Global Wikipedia search

*Article content*
- [ ] Render article text
- [ ] Show images in articles
- [ ] Tap image -> fullscreen with pinch zoom
- [ ] Clickable links -> preview popup -> option to navigate

*Bottom bar*
- [ ] "Search Article" button -> in-article search
- [ ] "Contents" button (sv: "Innehall") -> section list / table of contents

**Settings**
- [ ] Text size (UI + article)
- [ ] Default article language, UI language, home page language
- [ ] Theme toggle (dark remains default)

## Phase 3 - Read Tracking
*Goal: know what's actually been read, not just opened.*

- [ ] Time-based read progress: screen-on time in article / estimated read time (word count / avg WPM) - uncapped, >100% = re-reads / deep study
- [ ] Pause the clock when screen is off / app backgrounded
- [ ] Reading sessions: log start/end, article, time engaged
- [ ] Debug settings menu: show raw numbers per article (time, estimate, progress %)

## Phase 4 - Graph
*Goal: the signature feature - your exploration becomes a map.*

- [ ] Article read -> node appears on graph
- [ ] Node visual: circle filled with the article's lead image, title centered on top with a semi-transparent backing so text stays legible over any image
- [ ] Node size proportional to engaged time relative to estimated read time
- [ ] Navigating via a link creates a new connected node (edges = your path)
- [ ] Pan + zoom
- [ ] Tap node -> article stats + reading sessions for that article
- [ ] Graph persistence + performance with many nodes

## Phase 5 - Statistics
- [ ] Stats page: total minutes read
- [ ] Equivalent book pages read
- [ ] Equivalent books read
- [ ] (Nice-to-have: streaks, per-week chart)

## Phase 6 - Release
- [ ] Free app - no payments/tax/banking setup needed
- [ ] Icon, screenshots, store listing (distinct branding - no Wikimedia marks/trade dress)
- [ ] Privacy policy + Data Safety form (all data stays on-device - state clearly)
- [ ] Internal testing -> closed beta -> production (Personal accounts must pass a test track first)
- [ ] Publish to Play Store (upload via gradle-play-publisher / Fastlane once listing exists)

## Phase 7 - Offline (post-launch)
- [ ] Offline search alongside online
- [ ] Download English Wikipedia text (consider Kiwix ZIM files instead of custom ~100 GB pipeline)
- [ ] Offline read tracking parity

---

**Order rationale:** Phase 0 runs in the background from day one (verification is slow). Phase 2 is a usable app on its own. Phases 3-5 are the differentiator and each depends on the previous. Ship at Phase 6 - offline is the biggest engineering risk and shouldn't block launch.

**Monetization:** free at launch, no paid tier - sidesteps competing with the free official Wikipedia app and skips all payments setup. Free-core / paid-unlock (graph, stats, offline) or an optional tip jar remain open as future options if it gains traction.
