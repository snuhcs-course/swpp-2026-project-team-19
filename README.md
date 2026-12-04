# BottleMap

<p align="center">
  <img src="docs/images/bottlemap-icon.png" alt="BottleMap icon" width="280" />
</p>

<p align="center"><strong>Find the bottle first, then the bar.</strong></p>

BottleMap is an Android application for drinkers who want to find bars serving a specific whisky. It turns bar-menu photos into structured, searchable menu data using AI, then lets customers search for a whisky and discover bars that currently serve it.

Developed by **Team 19 — Zero to One** for the SNU Software Development Principles and Practices course.


## Team

**Team 19 — Zero to One**

- Nam Hojin — Android Frontend / Product Definition
- Yang Haeul — Backend / Integration / Owner Web
- Park Jinwoo — AI


## Iteration 5

Iteration 5 took BottleMap **from a class demo to a released app**. The app is distributed on ONE store: the Alpha build was tested in class on November 30, and the Beta build with the Alpha fixes and usage telemetry was sent to ONE store review on December 4 for the Beta from December 7 to 11.

- **Menu reading:** extraction moved to Gemini 3.8 Flash through OpenRouter, with a fallback route, daily photo limits and a switch that pauses AI imports. Every menu line now gets a category (whisky, other spirits, cocktails, beer, wine, food), so a whole menu can be published, not only its whiskies.
- **Customers:** the bar page shows the menu as shelves and boards by drink type, with a list view and a separate store-information tab; sold-out items stay visible and marked "품절". The app asks for age confirmation on first launch and offers a light theme.
- **Owners:** public bar details (name, address, phone) change through an operator-approved change request; owners can hide the shop phone, deactivate or close a bar, or end their management. Menu management has sale switches and filters, and publishing shows the whole menu as a final check board.
- **Operations:** consented usage telemetry (Firebase Analytics and Crashlytics), an in-app problem report, a privacy policy page, a database readiness check with an automatic restart watchdog, Discord notices to operators, and a load test of the public APIs.

```text
First launch
→ age confirmation (19+) → Welcome: Google sign-in / browse as a guest / register a bar
→ Search and My Info tabs, each retaining its own screen history

Owner (Google sign-in, from My Info or Welcome)
→ apply to own an existing bar or register a new one
  (business certificate OCR or manual input, business check, bar info, menu photos)
→ operator approval
→ AI extraction with categories and matching → card review → final check board → publish
→ manage the bar (menu sale switches and filters, prices, hours, photos, tags, phone visibility)
→ request changes to the name, address or phone (operator approval); deactivate, close or leave the bar

Customer (guest or Google sign-in)
→ whisky search or popular whiskies (sold-out bars listed after the selling ones)
→ serving-bar results → bar page: menu shelves by drink type, list view, store information → map
```

### Demo Video

[Iteration 5 demo video](https://drive.google.com/file/d/1Udv4M9Wc_H8zmrRhgRc8dxpRheYLxiKM/view?usp=sharing)

Demo order:

- **Customer:** first launch with age confirmation → browse as a guest → search for a whisky → compare bars (sold-out bars last) → open a bar at the searched whisky → whisky shelf and other drink tabs, list view, store information → map
- **Owner:** upload menu photos → AI reading with categories → review the cards that need a decision → final check board → publish → the menu appears on the customer's bar page
- **Owner management:** mark an item sold out with the sale switch → request a new bar name → the operator approves it in `/admin/` → the new name appears for customers


## Features Demonstrated in Iteration 5

### Customer

- Bar menu by drink type: a whisky shelf grouped by brand, shelves for other spirits, cocktail blocks with glass icons and a menu board for food; a list view with every serving price; the store information (hours, map, phone) in its own tab
- Opening a bar from a search opens the shelf of the searched whisky and marks it in the list
- Sold-out items stay on the bar menu marked "품절", and bars where the whisky is sold out are listed after the bars selling it
- Search results keep the search field pinned above the scrolling list; bar-name matches appear in the main search
- Nearby bars and the map are computed on the phone from one list of active bars; the location is never sent to the server
- Age confirmation on first launch, light and dark themes following the system setting, larger text and touch targets
- "사용 기록 보내기" (usage data, off by default) and "문제 신고하기" (problem report) in My Info, and a privacy policy page
- Everything from Iteration 4: guest or Google sign-in, whisky search by Korean or English name or alias, popular whiskies, bar detail and in-menu search, Kakao Map, and nearby-bar discovery

### Owner

- Applications for an existing or a new bar, with business certificate OCR, the National Tax Service check, and consent to show the owner's contact phone when the bar has no shop phone
- Menu import from up to 15 photos: AI reading with a category per line, card review of the lines that need a decision, and a final check board of the whole menu before publishing; non-whisky lines are published without a catalog match
- Menu management with sale switches, all/selling/sold-out filters, category counts and an add button for direct entry or photo import
- Change requests for the bar name, address and shop phone, approved or rejected by an operator; the shop phone can be hidden
- Deactivate and reactivate a bar, close it for good, or end one's own management
- Review drafts saved on the server and on the device; an interrupted upload is retried with the same request key
- Owner web at `/owner/`: applications, application status, and bar management (information, change requests, hours, photos, sales, menu items and photo import) for owners without an Android phone. Since December 3 new work goes to the Android app only

### Operator

- Web dashboard `/admin/`: owner applications, bar change requests, closed bars and reopening, menu-item checks and catalog linking
- Discord notices for new owner applications, menu-item checks and change requests
- Reset the daily request counts, including menu photos, without restarting the server

### Backend

- APIs for change requests, bar closure and reopening, phone visibility, all active bars, and hiding closed-bar cards
- Daily limits: 30 menu photos per account and 300 paid photo readings per day for the whole server; `MENU_EXTRACTOR=off` pauses new photo imports while direct entry keeps working
- `/health/ready` checks the database; the deploy script rolls back on failure, a watchdog restarts the API, and an uptime monitor watches it
- A request log with the method, route template, status and duration only (no query, body or headers), and a k6 load test of the public APIs
- Permissions checked on the server for every route (public, signed-in user, applicant, approved owner, or operator; spec 2.2)

### AI / Data

- Extraction route: CLOVA OCR lines and the photo go to Gemini 3.8 Flash through OpenRouter (prompt v2.2, with categories), with Claude Sonnet 5.5 as the fallback and `gemini-3.5-flash-lite` on the Gemini API when OpenRouter does not answer; a circuit breaker pauses OpenRouter after repeated failures
- A guard drops lines from the facing page of a photographed menu book
- Matching: staged rules confirm products; the LLM layer and embeddings suggest candidates. Iteration 5 added older ages a product is known by and edition names that start with "The"
- Offline regression checks on 17 labeled photos, including two table menus from the Alpha test

### Release and CI/CD

- **ONE store:** Alpha and Beta builds with increasing version codes and a release channel (`alpha`, `beta`) in every telemetry event
- **Backend CI/CD:** tests on PostgreSQL; fails below 98% line + branch coverage, below the minimum test count, or on an unlisted skip. `main` is deployed after the tests pass
- **Android CI:** lint, JVM unit tests with a **70% line coverage gate** on the non-UI code, and the APK build; Compose instrumentation tests with coverage on an API 35 emulator
- **AI CI:** AI unit tests with per-module coverage, offline regression and name-case checks, and minimum-count and approved-skip checks
- **Owner web CI/CD:** typecheck, Vitest tests with a coverage gate (80% statements, lines and functions, 70% branches), build, and API type drift checks; **Owner web E2E** runs the whole owner flow in a browser against the real API


## Tech Stack

**Android:** Kotlin, Jetpack Compose, Material 3, Navigation Compose, ViewModel, Retrofit, OkHttp, Moshi, Kakao Maps SDK, Supabase Auth (Google sign-in), Firebase Analytics and Crashlytics
**Backend:** FastAPI, PostgreSQL, SQLAlchemy, Alembic
**Owner Web:** React, Vite, TypeScript, React Router, TanStack Query, CSS Modules, Supabase Auth; Vitest, Testing Library, MSW, Playwright
**AI:** CLOVA OCR + Gemini 3.8 Flash through OpenRouter (hybrid extraction), catalog aliases with staged matching rules, Gemini LLM matching, embedding candidates
**Deployment:** AWS EC2, RDS, S3, Caddy/HTTPS, GitHub Actions, ONE store; UptimeRobot, Discord webhooks, k6


## Repository Structure

```text
.
├── android/     Android app
├── backend/     FastAPI server, matching, extraction adapters, tests, load test (loadtest/)
├── owner-web/   React owner web, generated API types, tests
├── e2e/         browser E2E test of the owner flow (Playwright)
├── ai/          catalog, extraction/OCR/matching experiments, evaluation, AI tests
├── eval/        evaluation data
├── docs/        API spec, schema, matching flow, images
├── .github/     CI/CD workflows
└── README.md
```


## Running the Demo

The demo runs the app against the deployed server; no local backend is needed.

1. **Install the app.** The Beta build is on ONE store once its review is approved (package `com.zerotoone.bottlemap`). Until then, download the `bottlemap-prod-debug-apk` artifact from the latest Android CI run on `main` in GitHub Actions (sign in to GitHub; artifacts expire after the retention period), unzip it, and install the APK on an Android 8.0 (API 26) or later device. Remove a ONE store build first if one is installed, because the two are signed with different keys. To build it yourself, see [Build](#build).
2. **Customer flow.** On first launch, confirm the age and choose `로그인 없이 둘러보기` on Welcome. Search needs no sign-in: search for a whisky, compare the serving bars, open a bar, switch drink tabs and the list view, and browse bars on the map.
3. **Owner flow.** Choose `매장 등록하기` on Welcome, or sign in with Google from My Info and open the owner entry. Apply to own an existing bar or register a new one. An operator must approve the application before bar management opens; operators are team members, so ask the team to approve it.
4. **After approval.** Add menu photos, wait for the AI to read them, review the cards that need a decision, check the final board and publish. Then use the sale switches and filters, request a change of the bar name or address, and try deactivating the bar. A change request takes effect after an operator approves it.

### Environment Used for the Demo

| | |
|---|---|
| Device | Android 8.0 (API 26) or later; physical-device checks on Galaxy S22 and S23 |
| App | Beta build `0.1.0` (versionCode `218550946`) from `main` `d7bc72d`, or the CI debug APK built against the deployed server |
| Server | Deployed backend `https://bottlemap.o-r.kr/` on AWS Seoul (EC2, RDS PostgreSQL, S3) |
| Development | Android Studio, JDK 17, Android SDK 37 (minimum SDK 26); backend Python 3.12+ with `uv`, PostgreSQL; owner web Node.js 22 |


## Getting Started

### Prerequisites

- Android Studio, JDK 17, Android SDK 37 (minimum SDK 26)
- Android device or emulator; use a real device for camera, location and end-to-end checks
- For owner web development: Node.js 22.12+ and npm (the CI version is in `owner-web/.nvmrc`)

### Clone

```bash
git clone https://github.com/snuhcs-course/swpp-2026-project-team-19.git
cd swpp-2026-project-team-19
```

### Build Settings

Pass these as Gradle properties (`-P...` or `~/.gradle/gradle.properties`). Never commit real keys, `google-services.json` or the release keystore; ask the team for them.

| Property | Needed for |
|---|---|
| `BOTTLEMAP_API_BASE_URL` | Backend URL. Deployed server: `https://bottlemap.o-r.kr/`. Debug default: `http://10.0.2.2:8000/` (emulator → local backend) |
| `BOTTLEMAP_KAKAO_NATIVE_APP_KEY` | Kakao Map. The app's package and signing-key hash must be registered in Kakao Developers |
| `BOTTLEMAP_SUPABASE_URL`, `BOTTLEMAP_SUPABASE_PUBLISHABLE_KEY`, `BOTTLEMAP_GOOGLE_WEB_CLIENT_ID` | Google sign-in. Needed for owner features; guest search does not need it |
| `BOTTLEMAP_RELEASE_STORE_FILE`, `BOTTLEMAP_RELEASE_STORE_PASSWORD`, `BOTTLEMAP_RELEASE_KEY_ALIAS`, `BOTTLEMAP_RELEASE_KEY_PASSWORD` | Release signing (ONE store builds only) |
| `BOTTLEMAP_RELEASE_CHANNEL` | `dev` (default), `alpha`, `beta` or `release`; sent with every telemetry event so team builds are not counted |
| `BOTTLEMAP_VERSION_NAME` | Version name (default `0.1.0`); the version code increases with every build |
| `BOTTLEMAP_FIREBASE_ENABLED` | Release builds include Firebase when `android/app/google-services.json` exists; set `false` to leave it out. Debug builds never include it |

### Build

| Variant | Contents | Command |
|---|---|---|
| `Debug` | All screens, no Firebase | `./gradlew :app:assembleDebug` |
| `Release` | The ONE store build: release signing, Firebase when configured | `./gradlew :app:assembleRelease` |

Example for the deployed backend (Windows: `.\gradlew.bat`):

```bash
./gradlew :app:assembleDebug \
  -PBOTTLEMAP_API_BASE_URL=https://bottlemap.o-r.kr/ \
  -PBOTTLEMAP_KAKAO_NATIVE_APP_KEY=<key> \
  -PBOTTLEMAP_SUPABASE_URL=<url> \
  -PBOTTLEMAP_SUPABASE_PUBLISHABLE_KEY=<key> \
  -PBOTTLEMAP_GOOGLE_WEB_CLIENT_ID=<client-id>
```

Debug APK output: `android/app/build/outputs/apk/debug/`. To install on a connected device (USB debugging on), use `installDebug` with the same properties.

Without the keys, download the APK from Android CI: each merge to `main` that changes the Android app uploads `bottlemap-prod-debug-apk`, built against the deployed server and signed with the team's registered debug keystore.


## Backend

The deployed server is `https://bottlemap.o-r.kr/` (AWS EC2, RDS PostgreSQL, S3). A merge to `main` deploys it automatically after Backend CI passes; `GET /health` returns the commit it runs, `GET /health/ready` checks the database, and Swagger UI is at `/docs`.

For development, run the backend locally with `MENU_EXTRACTOR=mock`, which needs no extraction API keys. A local PostgreSQL database and backend configuration are still required. Setup, seed data, and every setting are in [`backend/README.md`](backend/README.md); deployment is in [`backend/DEPLOY.md`](backend/DEPLOY.md); the load test is in [`backend/loadtest/README.md`](backend/loadtest/README.md).

The owner web is served at [`/owner/`](https://bottlemap.o-r.kr/owner/), separately from the operator dashboard at `/admin/`. For local web development, run `npm ci` and `npm run dev` from `owner-web/` with the backend running.

```bash
cd backend
cp .env.example .env
uv sync
uv run --env-file .env alembic upgrade head
uv run --env-file .env uvicorn app.main:app --reload    # http://127.0.0.1:8000
```


## Testing

```bash
# Android (from the repository root)
./gradlew :app:lintDebug -PBOTTLEMAP_FIREBASE_ENABLED=false
./gradlew :app:createDebugUnitTestCoverageReport -PBOTTLEMAP_FIREBASE_ENABLED=false   # JVM tests + JaCoCo
python3 android/ci/report_coverage.py android/app/build/reports/coverage/test/debug     # 70% gate
./gradlew :app:connectedDebugAndroidTest                         # instrumentation tests, including Compose UI

# Backend (PostgreSQL test database, see backend/README.md)
cd backend && uv run --env-file .env pytest --cov

# AI (from the repository root; commands and policy in Testing Documentation 2.1)
pytest ai

# Owner web
cd owner-web && npm ci && npm run typecheck && npm run coverage && npm run build

# Owner web E2E (local PostgreSQL database bottlemap_e2e, see e2e/README.md)
cd e2e && npm ci && npm run e2e
```

Iteration 5 results (details, screenshots and run references in the Testing Documentation, section 2.2):

- **Backend:** 3,988 tests passed, 99.80% line + branch coverage at `38e9144`
- **AI:** 454 tests (453 passed, 1 allowed skip that needs live CLOVA keys) at `53b051e`; all five modules meet their coverage targets
- **Android:** 971 JVM tests at `d7bc72d`, 76.32% line coverage on the code the 70% gate measures (45.49% over the whole app, Compose screens included); 148 instrumentation tests on an API 35 emulator (38.68% line coverage, measured separately)
- **Owner web:** 639 tests, 92.27% lines and 84.63% branches; the browser E2E test passes
- **UAT:** Cycle 2 (November 23) accepted all five stories; 31 of 39 criteria are met in full and none is unmet
- **Alpha (November 30):** 4 testers from other teams finished 20 of 20 scenario runs without help, mean SUS 84.4; all nine issues were closed before the Beta build
- **Load test (December 4):** 30 virtual users for 5 minutes, no failed request, server p95 81 ms


## Known Limitations and TODOs

- **Beta:** the Beta runs from December 7 to 11 after ONE store approves the build; its results are not in yet.
- **Matching:** Top-1 automatic matching is 0.777 against the 0.90 target on the I3 set (`full` catalog, label input). Only deterministic rules confirm a product, which keeps false merges at 1 of 675, so owners still confirm the rest.
- **Extraction:** reading a photo takes about 35 s at the median and can exceed a minute; when OpenRouter does not answer, the fallback model is less accurate. The new extraction has not yet been measured end to end on the I3 photos. Menu lines are stored in the order the model returns them, which can differ from the printed order.
- **Limits and cost:** 30 menu photos per account per day and 300 paid photo readings per day for the server; CLOVA OCR has a free quota of 100 calls a month that the server does not count. Import jobs run inside the API process.
- **Inputs:** PDF menus are read and tested on the server, but upload accepts JPEG and PNG only (the Android app converts other photos such as HEIC to JPEG); web-only or QR-code menus are not imported directly.
- **Owner web:** feature-complete for owners without an Android phone as of December 3, but no longer developed; Android gets new features first.
- **Usability:** favorites and a searching-help guide are not built; text size relies partly on the system font setting.


## Documentation

Project documents are in the [GitHub Wiki](https://github.com/snuhcs-course/swpp-2026-project-team-19/wiki):

- Proposal
- Requirements and Specifications
- Design Documentation
- Testing Documentation
- Beta Testing Plan
- AI Collaboration Reports and Prompt Logs (Iterations 1 to 5)
- Risk Management
- Daily Standup Meeting Log
- Pilot Survey Results
