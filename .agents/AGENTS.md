# CLAUDE.md — working notes for this repo

All-platform (web + Android + iOS-later) Texas Bible Bowl study/competition app in
Kotlin. See `README.md` for the module table and the plan file under `~/.claude/plans/`
for the roadmap. This file is the operational cheat-sheet: how to build, test, verify,
and deploy, plus the non-obvious gotchas.

## Modules (actual, as built)
`:core` `:shared-api` `:generation` `:client` `:app` `:web` `:server` — see `settings.gradle.kts`.
- **`:core`** is KMP but has a **`jvmMain` source set** that holds *server-only* JVM
  code (the whole Bible-text render engine + NLP/analysis). Common code (VerseRef,
  StudyData, etc.) is in `commonMain`; anything touching the copied bible-bowl JVM
  engine lives in `core/src/jvmMain`. (The plan said this would go in `:generation`;
  in practice it landed in `core/jvmMain`.)
- **`:generation`** holds the pure-Kotlin Typst *markup builders* used by both client
  and server (PracticeTest, Flashcards, QuizEngine).
- **`:client`** holds `TbbApi` (package `net.markdrew.biblebowl.client`), the typed
  backend client shared by the Compose apps and the web app (jvm/android/js; Ktor engine
  per platform). Android passes its BuildConfig backend URL to `TbbApi(baseUrl)` in
  `MainActivity` — `:client` can't see `:app`'s generated BuildConfig.
- **`:app`** is Compose Multiplatform for **android + desktop only** (iOS later). The
  wasm web target was removed 2026-07 in favor of `:web`.
- **`:web`** is the web app: plain Kotlin/JS DOM (no Compose, no JS framework), styled
  with Bootstrap 5 + the Hugo site's `site/static/css/custom.css` (copied into the dist
  by a `jsProcessResources` hook in `web/build.gradle.kts` — single source of truth).
  Hash routes (`#study`, `#questions/new`, …) are identical to the old wasm app so site
  links keep working. Screens are objects with `render(container)` in `web/.../screens/`;
  `Session` holds the shared `TbbApi`/season/user with a localStorage JWT restored via
  `/auth/me` on boot. Downloads are plain `<a target="_blank">` links to the public
  `/generate/*` endpoints (server sends `Content-Disposition: attachment`). Bundle is
  ~0.8 MB js (the wasm app was ~8.6 MB).

## Reuse strategy (locked in by Mark)
**Copy bible-bowl JVM source into `core/jvmMain` when needed — do NOT depend on the
bible-bowl jar.** The earlier ports kept bible-bowl's exact package names
(`net.markdrew.biblebowl.*`), so an external jar would collide. Copy code + curated data
verbatim; port to `commonMain` only when a client (web/app) actually needs to run it. The
curated data (`core/src/jvmMain/resources/word-lists/*.txt`, `acts/category-overrides.tsv`)
is the app's own — safe to commit. ESV *text* is copyrighted and stays out of git /
server-side only.

**Exception — chupacabra is a real dependency now, not vendored.** The
`net.markdrew.chupacabra.core` range utilities (DisjointRangeMap/Set, etc.) used to be
copied into `core/jvmMain`; they now come from the published KMP library
`com.github.markgitset.chupacabra:chupacabra-core` (JitPack — see the `jitpack.io` repo in
`settings.gradle.kts`), declared `api` in `core/jvmMain` so `:server` still sees the types.
That library is built with **Kotlin 2.4.0** and **Java 25 bytecode**, which is *why* this
repo runs Kotlin 2.4.0 / Compose 1.11.1 on **Gradle 9.5 + AGP 8.13** and requires **JDK 25**.

**JDK 25 is mandatory to build.** `gradle/gradle-daemon-jvm.properties` pins the Gradle
daemon to JDK 25 (with foojay download URLs, so Gradle auto-provisions it if missing) —
the daemon runs on 25 even when you launch `./gradlew` from an older JDK. Nothing needs a
per-module toolchain; compile + test all run on 25. Only Gradle ≥9.1 can run on JDK 25, so
don't downgrade the wrapper below 9.x. Kotlin 2.4.0's KGP officially supports Gradle up to
9.5.0 / AGP up to 9.1.0 — stay within that. The prod server image (`server/Dockerfile`) is
`eclipse-temurin:25-jre` COPYing the prebuilt `:server:installDist` output — the Gradle build
runs on the deploying machine, NOT inside Docker (the in-image build OOM'd/wedged Fly's depot
builder; see the Dockerfile header), so **run `./gradlew :server:installDist` before any
direct `fly deploy`** (the deploy workflows and `tools/deploy-staging.sh` already do). CI
uses JDK 25 (`ci.yml` and the deploy workflows).

## Build & test — task names differ per module
Gradle task names are **not** uniform across modules. Use these:
- Core (JVM): `./gradlew :core:jvmTest` (compile: `:core:compileKotlinJvm`)
- Server: `./gradlew :server:test` (compile: `:server:compileKotlin`)
- App: `:app:compileKotlinDesktop`, `:app:compileDebugKotlinAndroid`, `:app:desktopTest`
  (there is **no** `:app:compileKotlinJvm` / `:app:build`-style single task).
- Client: `./gradlew :client:jvmTest` (the TbbApi wire/error tests).
- Web: `./gradlew :web:jsBrowserDistribution` (compile: `:web:compileKotlinJs`) →
  `web/build/dist/js/productionExecutable`.
- Full CI locally: `./gradlew :core:jvmTest :shared-api:jvmTest :generation:jvmTest
  :client:jvmTest :server:test :app:desktopTest` then `:app:assembleDebug` and
  `:web:jsBrowserDistribution` (mirrors `.github/workflows/ci.yml`).

**Yarn-lock gotcha:** adding/removing a Kotlin/JS module (or npm-visible deps) fails the
build with "Lock file was changed" — run `./gradlew kotlinUpgradeYarnLock` and commit
`kotlin-js-store/yarn.lock`.

## Worktrees — orphaned dirs silently break a session
`.worktreeinclude` lists the gitignored files Claude Code copies into each new worktree
(see #164). Worktree directory *names* are reused across sessions, and cleanup sometimes
removes the git registration while leaving the directory on disk. `git worktree add`
refuses a target that exists and is non-empty (an existing *empty* dir is fine), so the
next session handed that name gets no checkout, no error, and silently runs in the primary
checkout instead.

What leaves a directory non-empty is **the copy step itself** — the files it copies are
gitignored by definition, so removing the checkout leaves them behind. Worse, until the
patterns were anchored the leftovers *bred*: an unanchored `local.properties` matches at
any depth, and the copier's `git ls-files --others --ignored` descends into an orphaned
`.claude/worktrees/<name>` (a stray dir is not a repo boundary the way a registered
worktree's `.git` file is), so every new worktree got a nested copy of the orphan's tree,
one level deeper each time — and became the next orphan. `.worktreeinclude`'s patterns are
now rooted with a leading `/`, which can't match under `.claude/worktrees/`; keep them that
way. Surviving build state (`.gradle/`) can also hold a directory open, but it is not the
usual cause and was absent in the case that prompted this.

Symptom: you're in `.claude/worktrees/<name>` but `ls` shows almost nothing and
`git ls-files | wc -l` is 0. Confirm and fix:
```sh
git worktree list          # does your cwd appear? if not, it's an orphan
git worktree prune         # drop registrations whose dir is already gone
ls -a .claude/worktrees/   # anything here not in `git worktree list` is an orphan
rm -rf .claude/worktrees/<name>   # safe once you've checked it holds no uncommitted work
```
Emptying the directory is enough — it doesn't have to be deleted.

## App navigation (Compose apps + web app)
Top-level destinations (`Routes.kt` per app): the Compose app has four — study, quiz,
questions, event — where the Study tab is the Study & Practice OVERVIEW: one card per
study-focus section ("Start here" on The Text; `StudyOverviewScreen`), each opening that
section's own screen at `study/<slug>` (`StudySectionScreen`, both in `StudyScreens.kt`);
`downloads` survives as a deep-link alias rendering the overview. This matches the web app's
study area (2026-07): `#study`, the same overview card grid, plus one page per study-focus
section at `#study/<slug>` (web's DownloadsScreen renders both). The `StudySection` enum is
ONE shared class in `:shared-api` (slug-serialized; strict `bySlug`); each app adds its own
`route` extension in its `Routes.kt`. The site's navbar dropdown (nav.html) and sitemap.html
render their study lists from the generated `site/data/study-sections.json`, which regenerates
itself — any build compiling `:shared-api`'s JVM target refreshes it, deploy-web.sh regenerates
it before every Hugo build, and a `:shared-api` jvmTest self-heals it and fails CI while the
committed copy is stale (so the only duty is committing the refreshed file alongside an enum
change; the dev web shell needs nothing — Shell.kt fills its dropdown from the enum at boot).
Section pages also
render admin-curated **study materials** (uploaded documents served byte-exact + external
links; `study_materials` table, public `GET /study-materials`) after the built-in cards;
admins manage them at `admin/materials` (web only, SEASON_MANAGE, in the account menu). The web
navbar's "Study & Practice" entry is a dropdown like Event/Scholarships/About whose children
are the section pages; the Compose app reaches sections via the overview cards (plain pushes on
the Study stack, so Back returns to the overview). Quiz, questions, and the browsers are
reached from the section screens/pages and carry Home › Study & Practice breadcrumbs (web).
**Each quiz belongs to one section** (`QuizKind` in `:generation`: General Knowledge, Chapter
Headings, Verses) and lives at `quiz/<section slug>` in both apps — no in-quiz switching between
kinds; each kind keeps its own settings and run, while the chapter span is shared. Web crumbs a quiz
back to its section (Home › Study & Practice › Verses › Quiz) and has no quiz-of-quizzes page (a
bare `#quiz` → `#study`; old `#quiz?source=…` links redirect to their quiz); the Compose Quiz tab
opens a chooser with the quizzes pushed over it. `#downloads` and unknown hashes redirect to `#study`; the
`/study-resources/*` Hugo pages are redirects into the app. The event tab was removed from
`:web` 2026-07 because the Hugo site already shows season info (the Android app has no site
around it, so its Event tab stays). Both also have signin, account, gated admin routes, and the full
registration/event-ops route set (`event/register`, `event/grading`, `event/standings`,
`event/my-scores`, `admin/registrations`, `admin/counts`, `admin/housing`, `admin/tribes`,
`admin/testers`, `admin/users`) with identical route strings and gating — the Compose app
reached web parity 2026-07 (PRs #59–#62; entry points are the Event tab's cards and the
Account screen's Event-staff links, standing in for the web navbar's NavMenu). No auth
wall — GET routes are
public server-side; JWT only on submit/vote/moderate; permission-gated routes render the
sign-in screen in place (never disabled-but-visible affordances). The Compose app uses
JetBrains navigation-compose with an adaptive scaffold in `App.kt`; the web app uses a
`hashchange` router in `web/.../Shell.kt` with a Bootstrap navbar (unknown hash → study
hub). To eyeball the web app: `./gradlew :web:jsBrowserDistribution`, then `preview_start`
the `web-dist` + `backend` configs in `.claude/launch.json` (backend is in-memory without
`DATABASE_URL` and bootstraps a dev admin, admin@tbb.org / admin-secret-123; ESV endpoints
503 without the token — expected). Stop the local backend before `:app:desktopTest`: a
live :8080 un-skips `EndToEndFlowTest`, which expects the Postgres stack.

## Seeding from the 2026 workbook (item 17, F13)
Two stages, PII never in git: `python3 tools/seed/convert_registration_xlsx.py` reads
`~/Downloads/Registration.xlsx` and writes `~/Downloads/tbb-seed-2026.json`; then
`POST /admin/seed` (global admin JWT) ingests it — idempotent, safe to re-run, returns a
summary with warnings. Grade-only seeded youth carry a `people.graduation_year` and get
their real birthdate at first enrollment; seeded coach emails become an `isCoach` participation
(no `pending_coach_grants` table since the people/participants restructure) that auto-grants COACH
at signup by email match. Volunteers are non-tester attendees with Positions → non-contestant
participants carrying those positions; the converter counts volunteers and warns on unrecognized
Attendee Types or unread volunteer-looking tabs, so a run that misses volunteers is obvious. After
editing the converter run its stdlib self-test: `python3 tools/seed/convert_registration_xlsx_test.py`.
The converter's output JSON format is unchanged, so re-running the whole flow against prod after the
restructure deploy reconciles placeholder coach names and enriches minimally-migrated rows.

## Verifying generated PDFs locally (no ESV token needed)
Typst is installed at `/home/mark/bin/typst` (v0.14.2); the server shells out to it.
To eyeball a PDF feature without the ESV token: write a throwaway jvmTest that builds
`StudyData` from a small hardcoded `Passage` fixture (see `EsvIndexer(...).indexBook(
sequenceOf(passage))` in `BibleTextTypstTest`), dump the Typst string to the scratchpad,
`typst compile x.typ x.pdf`, then Read the PDF. Delete the throwaway test afterward.
This renders the real pipeline without hitting Crossway.

## Deploy — trunk-based: main auto-deploys STAGING; prod is a manual promotion
- **Big picture (since 2026-08-08):** every merge to `main` auto-deploys the full **staging**
  stack (`deploy-staging.yml`). **Nothing deploys prod automatically.** Prod (backend +
  frontend together) ships via Actions → **"Deploy to production"** (`deploy-production.yml`):
  manual dispatch **from `main`** (optionally pinning a SHA in the `ref` input; default `main`
  HEAD), gated on Mark approving the `production` environment **once**, `:server:test` re-run,
  then Fly backend + Fly frontend deploy from that exact commit, health-checked and tagged
  `prod-YYYYMMDD-HHMM` (**annotated**, so plain `git describe` sees it) — so
  `git tag -l 'prod-*'` is the deploy history and the latest tag is what's live. Promote only commits staging already ran. Fly deploy tokens live as
  environment-scoped GitHub secrets — **`production` holds `FLY_BACKEND_DEPLOY_TOKEN` and is
  the only reviewer-gated environment; `production-web` holds `FLY_WEB_DEPLOY_TOKEN` with no
  reviewers** (GitHub gates per gated job, so a second gated environment would mean a second
  approval click; the `frontend` job still can't start early because it `needs: backend`).
  Both are restricted to the `main` branch. Don't "simplify" this by moving a Fly token to a
  repo-level secret: the repo is public and has none, and the web token can publish anything
  to texasbiblebowl.org. See `docs/staging.md`.
- **Which build is live:** every deployed page stamps its version small and muted under the
  footer copyright (`params.siteVersion`, rendered in `site/layouts/partials/footer.html`), so
  the site and the app under `/app/` both say what they are. The string comes from the root
  `:writeVersionFile` task (`com.palantir.git-version`), which writes `build/version.txt` for
  `tools/deploy-web.sh` to pass to Hugo as `HUGO_PARAMS_SITEVERSION`: `git describe` semantics,
  so prod reads `prod-20261011-1159` and staging reads `prod-20261011-1159-3-gabc1234` ("3
  commits past the last prod deploy"); `.dirty` means uncommitted changes. `$TBB_VERSION`
  overrides it — the production promotion fixes its tag name up front and passes it, so the
  footer names the tag even though the tag is pushed only after both halves deploy. Two
  gotchas: both deploy workflows need `fetch-depth: 0` (a shallow checkout has no tags and the
  footer degrades to a bare hash), and `gitVersion()` is called *inside* the task's
  configuration block on purpose — the plugin registers git's output as a configuration-cache
  input, so hoisting the call to the top of the root build (or into `version = …`) would make
  every commit invalidate the config cache of every build in the repo.
- **The backend reports its own build at `GET /health`** (`"version"`, from `BuildVersion.kt`),
  so a backend and a frontend that drifted apart are visible without guessing. It reads the
  `TBB_VERSION` env var, baked into the image by `server/Dockerfile`'s `ARG`/`ENV`; the deploy
  paths pass `--build-arg TBB_VERSION=…` (`tools/deploy-staging.sh` from `:writeVersionFile`,
  `deploy-production.yml` from the tag it is about to apply — and its health check now *gates*
  on `/health` reporting that tag, which is also what proves the new image actually rolled).
  Env var, NOT a generated Kotlin constant: generating one would wire `git describe` into the
  configuration cache of every `:server:test` run, so every commit would force a full
  reconfiguration. A hand-rolled emergency `fly deploy` should pass the build arg too —
  `./gradlew :writeVersionFile && fly deploy --local-only --build-arg "TBB_VERSION=$(cat
  build/version.txt)"` — or `/health` will just say `unknown` (which is also what local
  `:server:run` and the tests report).
- **Web (prod frontend):** static Fly app **`texas-bible-bowl-web`** (nginx, one always-warm
  machine, www→apex 301; same pattern as staging-web so staging rehearses prod), deployed
  ONLY by the production promotion above via `tools/deploy-web.sh prod` — ONE tree: the
  Hugo site (`/site`, `baseURL=https://texasbiblebowl.org/`) at the root and the Kotlin/JS
  app (`:web`) under `/app/`. GitHub Pages is no longer deployed to (domain cutover:
  `docs/domain-migration.md`). The build bakes
  `GET /seasons/current` into `site/data/params.json` before `hugo build`; `site/assets/js/params.js`
  (inlined minified at the end of `<body>`) live-patches `[data-tbb-param]` spans AND re-renders the
  Event > Curriculum schedule (`renderCurriculum`, mirroring the `curriculum-schedule` shortcode's
  rotation math + markup off `data/curriculum.yaml` + `#curriculum-data`) — it applies a
  localStorage-cached season synchronously before first paint, then refreshes from the backend. Hugo binary: `/home/mark/bin/hugo`
  (v0.164.0 extended); local build: `hugo -s site --gc --minify -d <out>`.
  Live: https://texasbiblebowl.org (app at `/app/#study`) — the DNS cutover landed
  2026-08-08, so the domain now serves this stack, not the old Pages snapshot. `www` 301s to
  the apex and the backend also answers at https://api.texasbiblebowl.org. The new host
  always answers at https://texas-bible-bowl-web.fly.dev for smoke tests.
- **Season params:** served by `GET /seasons/current` (public; PUT needs SEASON_MANAGE). Clients
  read them at launch (Compose: `LocalSeason`; web: `Session.season`) over the shared
  `FALLBACK_SEASON` baked into `:shared-api` — chapter counts and the season book are no longer
  hardcoded anywhere. Admin edits via #account → Season settings. The season also carries the
  feature-launch toggles `registrationEnabled`/`gradingEnabled` (default **off**): the
  registration and scoring areas deploy dark — hidden in the web UI and 403 `feature_disabled`
  on every server endpoint — until an admin flips them in Season settings. Global admins bypass
  both gates (links badged "hidden until launch") so dark features can be tested in prod.
- **CI (`ci.yml`):** runs tests + builds APK/web on push. Deploys nothing itself (staging
  deploys are the separate `deploy-staging.yml` workflow). Its debug APK is signed with a
  throwaway per-runner key, so it can't install as an update over an earlier one.
- **Android release build (`android-release.yml`):** every merge to `main` builds
  `:app:bundleRelease` + `:app:assembleRelease` signed with the Play **upload key** and uploads
  `app-release.aab` (for Play, which re-signs with the app signing key it holds) and
  `app-release.apk` (to sideload; each one updates the last), 90 days each, as bare files
  (`archive: false` — a zip around the bundle is what Play rejects). versionCode is
  `git rev-list --count HEAD` passed as `TBB_VERSION_CODE` (local builds: 1), so it rises with
  every commit as Play requires — which is why that checkout is `fetch-depth: 0`. The key is
  `ANDROID_KEYSTORE_BASE64` + `ANDROID_KEYSTORE_PASSWORD` in the `android-release` environment
  (main-only, no reviewers — same reasoning as the Fly tokens); `app/build.gradle.kts` reads it
  via `TBB_KEYSTORE_FILE`/`TBB_KEYSTORE_PASSWORD` and leaves release unsigned without them. Mark
  generated it off-session and holds the backup; a lost upload key can be reset via Play Console,
  but sideloaded copies signed with it can then only be reinstalled, not updated.
  The app id is `org.texasbiblebowl.app` (permanent once on Play; the code `namespace` stays
  `net.markdrew.biblebowl.app`). Launcher icon: adaptive `mipmap-*` foreground/monochrome layers on
  a `#1C3A5D` background, cut from the 512px `app/src/androidMain/ic_launcher-playstore.png`
  (also the Play listing icon) with the emblem scaled into the 66dp safe circle.
- **Backend, prod (Fly.io):** deployed by the production promotion workflow (above). Claude
  MAY still deploy directly (Mark OK'd 2026-07-13) using `/home/linuxbrew/.linuxbrew/bin/fly`
  (authenticated; the `~/.fly/bin` copy also works) — but the promotion workflow is the
  normal path; direct `fly deploy` is for emergencies, only after `:server:test` (and any
  other affected suites) are green, and never concurrently with one of Mark's deploys. Prod
  secrets (ESV token etc.) live in `fly secrets` and are never visible.
  Live: https://texas-bible-bowl.fly.dev — only claim "live" after hitting the endpoint.
- **Staging (Fly.io):** a full separate stack — backend `texas-bible-bowl-staging` (its own
  secrets; `DATABASE_URL` is a **Neon branch of prod**) plus static frontend
  `texas-bible-bowl-staging-web` (nginx serving the Hugo site + web app at the staging
  baseURL, `X-Robots-Tag: noindex`). Auto-deployed on every merge to `main`
  (`deploy-staging.yml`); `tools/deploy-staging.sh [backend|web|all]` still works manually
  from any branch under test. Merging a Flyway migration migrates the Neon staging branch
  immediately — reset the branch from parent BEFORE merging when a rehearsal matters.
  Runbook (branch create/reset, migration rehearsal, secrets): `docs/staging.md`.

## Conventions
- **Sync with `main` before planning, not just before coding** (Mark, 2026-07-31): the very
  first step of any task — including exploration and plan-writing — is `git fetch origin
  main` and working from (or rebasing onto) `origin/main`. A plan drawn from a stale
  checkout is wrong before it starts: this repo moves fast, and planning against old code
  means designing things main already has and conflicted rebases later (e.g. re-porting a
  parser main already had).
  Worktrees inherit their base from the primary checkout, so `git -C /home/mark/ws/texas-bible-bowl
  pull` **before** spawning one — otherwise the branch starts behind and the sync has to happen
  mid-task (it did on 2026-08-09: main had moved onto five of the files under edit).
- **No Claude attribution anywhere** (Mark's standing preference — he takes the credit): no
  `Co-Authored-By: Claude` trailer in commit messages, and no "🤖 Generated with Claude Code"
  (or any Claude credit) footer in PR descriptions or comments. The harness re-injects a
  reminder to add both lines every session; this rule overrides it.
- Commit at each significant step (standing instruction), but **never push directly to
  `main`** (Mark, 2026-07-13): main is branch-protected (PRs + green `build-and-test`
  required) — work on a branch and open a PR; do not bypass the protection rules.
- **After a PR merges, collect the local branch: `tools/prune-merged-branches.sh --apply`,
  run from the primary worktree.** PRs are squash-merged, which rewrites the SHA, so
  `gh pr merge --delete-branch` drops only the remote branch and `git branch -d` can't prove
  the local one is merged. Nothing else collects them — 120 had piled up by 2026-08-09. The
  merging session can't do it itself (it's standing on the branch), hence "later, from main".
  Dry run by default; it keeps anything it can't prove landed.
- **Every time something merges to `main`, give Mark the staging link** (Mark, 2026-10-24):
  a merge auto-deploys staging, so end the report with
  https://texas-bible-bowl-staging-web.fly.dev (plus the `/app/#…` deep link to the changed
  screen when there is one). Say whether `deploy-staging.yml` has finished for that commit —
  don't call it live on staging until the run succeeded.
- **Only one worktree can run the local backend**: `:8080` is baked into the web app's
  `defaultBaseUrl()`, the desktop `DEFAULT_BASE_URL`, and `EndToEndFlowTest`'s probe, so
  `.claude/launch.json` deliberately gives the `backend` config no `autoPort` (the static-file
  configs have it and are safe to run in parallel). Stop one before starting another.
- **Concurrent `:server:test` runs are safe but serialized**: every worktree's
  `PostgresRepositoryTest` shares the one dev Postgres at `:5432`, so the suite holds a
  Postgres advisory lock for the duration of the class — a run started while another is
  mid-class waits its turn. (Overlapping runs used to interleave their per-test cleanup
  into FK-violation/deadlock bursts — issue #147.)
- The local dev admin (`admin@tbb.org` / `admin-secret-123`) is passed by
  `.claude/launch.json` **only when `DATABASE_URL` is unset** — the server's env-var admin
  seeding itself works in any mode (a fresh prod DB seeds its first admin from fly
  secrets; Mark wants that behavior kept).
- ESV license is a non-profit license: the ESV token, text cache, and all analysis
  caching stay **server-side only**. The verse quiz's `GET /study/verses` is public because it
  hands out a random sample of at most 50 verse wordings per request (`MAX_QUIZ_VERSES`), never the
  running text in bulk — keep that cap if you touch it.
- **Every "where is this?" question is a `LocationQuestion`** (core commonMain): a piece of the text
  (heading, verse, quote, sentence fragment) plus EVERY place that wording occurs in the set —
  refrains and repeated heading titles are real, and each place is a right answer. Group with
  `groupByWording` (case/whitespace-insensitive), ask a repeated wording once, never offer another
  place as a wrong choice, and name every place in answer keys, card backs and quiz feedback (the
  quizzes' `PlaceQuestion.repeatNote`, shown before moving on). Never drop repeats or short items to
  dodge ambiguity. Covers the headings/verses quizzes, R4/R5 practice tests, heading flashcards,
  the headings exports and the verse decks; the community bank (`BankQuestion`) is outside it.
  A heading that runs into another chapter: flash cards (`headingCardBack`) name every chapter it covers, but tests,
  quizzes and practice count only the first chapter of each place as right (Mark, 2026-12-26).
  **Exception:** Find the Verse (the R1 practice test and in practice) leaves out any quotation whose wording appears
  more than once in the set, even inside a longer verse (`uniqueQuotations`) — Mark, 2026-12-24.
- **Account deletion** (`POST /auth/delete-account`, password-confirmed; Google Play requires it
  in-app and on the web): the `users` row is **scrubbed, not removed** — questions, scores and
  congregations key to it NOT NULL/RESTRICT — and `users.deleted_at_epoch_ms` (V7) hides the
  tombstone from `findById`/`findByEmail`/`search`, so live JWTs stop resolving and the email can
  sign up again. Any new query over `UsersTable` that lists accounts must filter on it.
  `PeopleRepository.releaseAccount` runs first: unregistered people are deleted, rostered people
  stay as event records (the account's own person loses its contact details). Admins are refused
  until the role is removed. Admins can do the same for another user from Manage users
  (`DELETE /users/{id}`, USER_MANAGE; never themselves or another admin) — that is how the
  policy's "email us and we'll delete it" gets honored. **Under-13s can't hold an account**
  (`isOldEnoughForAccount`, enforced server-side at signup and on birthdate changes; the forms
  give no hint of the cutoff): a parent's account claims the child instead.
  `site/content/privacy.md` (`/privacy/`) describes exactly this and
  what is collected — **update it whenever data collection or deletion behavior changes**; its
  `#deleting-your-account` section is the deletion URL listed in Play Console.
- **Practice history hangs off `people`** (V8 `practice_*` and `find_verse_runs`; design in
  `docs/practice-and-games.md`). Delete an account with `closeAccount`, never
  `deleteAccount` alone. Anything that writes practice, or merges, erases or deletes a person, calls `lockPeople`
  first, so an answer being saved at that moment can't be lost or outlive an erasure. A person who has practiced, or
  whom an account manages, is never cleaned up when a coach takes them off a roster.
- **A child's device holds a practice token, not an account token** (`JwtService.issuePractice`): it opens one
  person's practice and nothing else, and stops working when that person leaves the account or an adult signs the
  account's devices out. The token names a `practice_devices` row (V9), never the person, because merging two people
  deletes one of them; for the same reason the device calls itself `me` in paths. Practice routes that
  either token may use go in `authenticate(null, PRACTICE_AUTH)` and start with `practiceCaller` and
  `practicePerson`; everything else stays in a plain `authenticate`, which refuses it. A wrong PIN or password
  there is 403, never 401: 401 tells the app that the device is signed out.
- **Practice on the web** (`#practice`, `/review`, `/chapter/…`, `/find-the-verse`, `/progress`, `/people`):
  `practiceAccess` in Season settings is Off, By link (the pages work but nothing links to them) or On.
  `PracticeDevice` holds who is practicing in this browser, and an adult signing in ends a child's access there. The
  quizzes and the review share `QuestionCard`, so check all of them after changing it. `ReviewRun` (`:generation`) sets
  the order missed questions come back in; `AnswerSender` (`:client`) sends answers in order and keeps trying while offline.
  `UnsentAnswers` (`:client`) keeps what hasn't arrived in local storage, by session; it is sent when that person opens practice again.
- **Practice text stays within the ESV license**: a session holds at most 20 short questions, and Find the Verse sends ten
  quotations. The question text saved with a session is erased with the rest of a retired book's practice.
- **Live games** (`docs/live-game.md`; `server/.../game/`, V10 `live_*`): production has two servers and Fly may stop one
  mid-game, so **no server owns a game**. It lives in the database, and nothing about it may be kept only in memory. The
  rules are pure functions on `GameState` that are told the time. `GameRepository.change` applies one while holding the
  game's row, and an answer is a row of its own. `LiveGames` runs a loop for each game with a screen on this server: it
  reads a small `pulse` twice a second, does whatever time has made due, and sends views to its screens. Changes are
  ordinary requests; sockets only send views, and a device that can't keep one open asks for the same view each second.
  The right answer never goes to a player before the question ends, and names are never logged. A tap or an answer says
  which `asking` it was for, so a late one can't count for something else.
  **Races** (`docs/race.md`; `RaceRules.kt`, V11 `race_answers`) are the same `GameState` with `settings.mode == RACE`. New
  questions come in one order for everyone, worked out again from the code, `asking` and a player's own answers (`RaceDeck`). An answer's row says
  where it left them (`run`, `best`, `next`), so while a race is on `byCode` reads only each player's latest; `change` and
  the podium read them all. The reply to an answer is the next view, and big screens catch up twice a second.
  A phone gets views from both the reply and its live connection, so it drops any that `isOlderThan` the one it shows.
  On the web, `#host` sets a game up, `#host/game` is the big screen and `#play` is a player's device (`/play` on the site
  leads there). `LiveView` (`:client`) keeps a page up to date over a socket or by asking, and `GameSeat` keeps a player's
  place across reloads. `GameMusic` plays the big screen's tunes, whose sources, licences and required credit are in
  `web/src/jsMain/resources/audio/README.md`. The big screen never scrolls: it is measured in `--u` (`app.css`) and long text is shrunk to fit.
- **Password-reset email** (`POST /auth/forgot-password` → 6-digit code): outbound SMTP is
  configured entirely by env vars (`SMTP_HOST`/`SMTP_USERNAME`/`SMTP_PASSWORD`, optional
  `SMTP_PORT`=587 and `SMTP_FROM`=username — fly secrets in prod). Unset → `LogOnlyEmailService`
  logs the code instead of sending, so the flow deploys dark and local dev reads codes from the
  server log.

## Text-PDF render pipeline (where the covered-text feature lives)
`core/jvmMain/.../generate/text/`: `AnnotatedDoc` (DisjointRangeMap annotation layers) →
`BibleTextWalker.walk(doc, studyData, options, handler)` → `TypstBibleTextWriter`'s
`bibleTextTypst(...)` returns a Typst string (server compiles it). Structural layers come
free from `studyData.toAnnotatedDoc(BOOK,CHAPTER,HEADING,VERSE,POETRY,PARAGRAPH,
LEADING_FOOTNOTE,FOOTNOTE)`. Feature layers are added on top:
- **REGEX** (highlighting) — from the category resolution (`AnnotationStore`/`WordList`/
  curated overrides), Postgres-cached in `text_annotations`. `Highlighting.kt` +
  `tbbHighlightPalette()`.
- **UNIQUE_WORD** (underline hapaxes) — from `oneTimeWords(studyData)` (pure
  `StudyData.wordIndex`, no NLP), gated on `TextOptions.underlineUniqueWords`.
- **Small-caps** — handled inline in `emitText` (`LORD` → `#smallcaps[Lord]`); no layer.

Endpoint: `GET /generate/bible-text.pdf?fontSize&twoColumns&justified&chapterBreaksPage&
useHeadingsForChapters&chapterEndLines&verseOnNewLine&highlight&underlineUniqueWords&
chapterHeadingSize&sectionHeadingSize`
(highlight on by default). The footer stamps the season's event dates ("April 2–4, 2027"),
not the generation date; the cached-PDF stamp is salted with that date line **and**
`LayoutRevisions.BIBLE_TEXT` (see below).

**`?format=typ` on any generated-PDF endpoint serves the Typst markup instead of the document.**
Implemented once, inside the three `respond*Pdf` helpers in `GenerateRoutes.kt` (all of which
already hold the generator's source as a `String`), so every generator offers it and a new endpoint
can't forget to — don't add `.typ` sibling routes. Sources cache exactly like their PDFs: same
`PdfCache`, same stamp, stored under the `.typ` sibling of the param-encoded filename, so a
`LayoutRevisions` bump retires both. The uncached endpoints (practice tests) leave their source
uncached too. **Only the study text's markup is SEASON_MANAGE-gated** — it's the one document that
reproduces the running ESV text, and the licence keeps text server-side (pass `gatedSourceUsers` to
`respondCachedPdf`); every other generator emits word lists, verse references or short excerpts and
serves its source as publicly as its PDF. The web app shows a muted
`.typ` link on each generated-PDF card, admin-only across the board (`DownloadsScreen.kt`); because
a bearer token can't ride an `<a href>`, it fetches and saves the blob, reading the filename from
`Content-Disposition` (which is why CORS `exposeHeader`s it).

**Bump the generator's `LayoutRevisions` entry whenever you change how a PDF is drawn.**
Generated PDFs are cached under `StudyDataService.contentStamp()` — the study text plus the
word-list digest — which moves when the *material* changes but not when the *rendering* does. So
a layout change is invisible to the cache: clients keep getting the PDF an earlier build
compiled, and redeploying won't dislodge it (that's how the chapter-grouped headings sheet
failed to reach staging). `LayoutRevisions` (core commonMain, `net.markdrew.biblebowl.generate`)
holds one constant per Typst generator, folded into the stamp of every cached PDF it produces;
`respondIndexPdf`/`respondCachedPdf` require it, so a new endpoint can't skip it. The same
constant is printed on the document itself: `TypstCompiler.compile` requires a revision and
stamps `r<N>` in tiny gray type in the bottom-right corner of the last page of every PDF it
compiles (cached or not — practice tests, nametags, awards too), so any printed copy names the
layout that drew it and a stale cache is visible from the PDF alone. A bump costs one recompile
per study set — when in doubt, bump. The escape hatch for an already-stale cache is
`DELETE /generate/cache` (SEASON_MANAGE).

**Heading/footnote sizes are body-relative, never absolute.** Footnotes are left entirely to
Typst (0.85em); chapter/section headings come from `HeadingSize` (`:shared-api`) — named chips
(Same as text/Small/Medium/Large) mapping to multipliers that `TypstBibleTextWriter` multiplies
by `fontSize` and emits as points. Points, not `em`: inside `heading(...)` Typst has already
applied its 1.4em/1.2em, so an `em` would compound instead of replace. The two heading controls
are independent and either may be larger — a section heading bigger than the chapter heading is
a supported preference, not a bug. See `docs/text-generation-backlog.md`.
