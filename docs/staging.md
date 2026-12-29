# Staging environment

A full, separate staging stack so prod can be treated as precious now that the production
domain points at it. Trunk-based flow: **merging to `main` deploys staging; prod is a
manual, approved promotion** of a commit staging already ran.

| Piece | Prod | Staging |
|---|---|---|
| Frontend (Hugo site + web app) | Fly app `texas-bible-bowl-web` (nginx static), via "Deploy to production" promotion (`deploy-production.yml`) | Fly app **`texas-bible-bowl-staging-web`** (nginx static), auto on push to `main` |
| Backend (Ktor) | Fly app `texas-bible-bowl`, same promotion workflow | Fly app **`texas-bible-bowl-staging`**, auto on push to `main` |
| Database | Neon (production branch) | **Neon branch of prod** (branch-only strategy) |

URLs: https://texas-bible-bowl-staging-web.fly.dev (frontend, sends
`X-Robots-Tag: noindex`) and https://texas-bible-bowl-staging.fly.dev (backend).

## Deploying

**Staging (automatic):** every merge to `main` runs `deploy-staging.yml` — `:server:test`
plus `:server:installDist` (the Docker image just COPYs the prebuilt dist; the in-image
Gradle build used to OOM/wedge Fly's depot builder — see `server/Dockerfile`), backend
deploy, then the frontend rebuilt at the staging URLs, then a smoke check. The same
steps still run by hand from any branch when you want to try something pre-merge:

```bash
tools/deploy-staging.sh backend   # :server:test + :server:installDist, then fly deploy -c fly.staging.toml
tools/deploy-staging.sh web       # web dist + Hugo (staging baseURL/backend) → deploy staging-web
tools/deploy-staging.sh all
```

**Prod (manual promotion):** Actions → **"Deploy to production"** → Run workflow from `main`
(optionally pinning a SHA in the `ref` input; default is `main`'s HEAD) → approve the
`production` gate **once**. That one run re-tests, deploys the Fly backend AND the Fly
static frontend from the same commit, health-checks both, and tags the commit
`prod-YYYYMMDD-HHMM` (an **annotated** tag) — `git tag -l 'prod-*'` is the deploy history.

**Which build am I looking at?** Every deployed page shows its version small and muted at the
bottom of the footer. On prod it's the `prod-YYYYMMDD-HHMM` tag of that promotion (the
workflow fixes the name up front and passes it as `$TBB_VERSION`, so the footer is right even
though the tag is pushed last). On staging it's `git describe` — e.g.
`prod-20261011-1159-3-gabc1234`, meaning "3 commits past the last production deploy". The
string comes from the root `:writeVersionFile` Gradle task (`com.palantir.git-version`), which
writes `build/version.txt` for `tools/deploy-web.sh` to bake into `params.siteVersion`. Both
deploy workflows check out with `fetch-depth: 0` because `git describe` needs tags and history;
a shallow checkout silently degrades the footer to a bare commit hash.

The backend answers the same question at `GET /health`:

```json
{"status":"ok","service":"texas-bible-bowl","season":"Acts","version":"prod-20261011-1159"}
```

A promotion deploys both halves from one commit, so the footer and `/health` should agree —
when they don't, someone deployed a half directly. The value is baked into the image as the
`TBB_VERSION` build arg (`server/Dockerfile`), and the prod promotion's health check *gates* on
it: `/health` must report the tag that run is applying, which is also what proves the new image
actually rolled rather than the old machine still answering. `unknown` means nothing passed the
build arg — local `:server:run`, the tests, or a hand-rolled `fly deploy` that skipped it.

Two environments back this, and the split is deliberate:

| Environment | Holds | Reviewers | Branches |
|---|---|---|---|
| `production` | `FLY_BACKEND_DEPLOY_TOKEN` | **markgitset** — the one gate | `main` only |
| `production-web` | `FLY_WEB_DEPLOY_TOKEN` | none | `main` only |

GitHub evaluates approval gates *per gated job*, not per run, so pointing both jobs at
`production` would demand a second click mid-promotion. `production-web` carries no
reviewers, so one approval covers the run — the `frontend` job still can't start before it,
because it `needs: backend`. Keeping it as its own environment (rather than moving the token
to a repo-level secret) matters because **this repo is public and has no repo-level
secrets**, and the web token can publish arbitrary content to texasbiblebowl.org.

Tokens are made with `fly tokens create deploy -a <app>` and set with
`gh secret set <NAME> --env <environment>`.

## Database: Neon branch workflow

Staging's `DATABASE_URL` points at a Neon **branch** of the prod database — an instant
copy-on-write snapshot with its own compute endpoint. Writes on either side never affect
the other; the branch does NOT stay in sync with prod (it's a snapshot, not a replica).

Either the Neon console or `neonctl` (`brew install neonctl`, then `neonctl auth` once)
drives this. The CLI is scriptable and is the only way to get a schema diff, so it leads
below. Every command needs the project — pass `--project-id flat-base-74274585`, or run
`neonctl set-context --project-id flat-base-74274585` once and drop the flag. With neither,
the CLI *prompts* for an org (`org-raspy-shadow-87968984`) and a scripted call just hangs.

```bash
neonctl branches list --project-id flat-base-74274585   # production (default) + staging
```

- **Create** — from the production branch's head, with a read-write compute endpoint:
  ```bash
  neonctl branches create --project-id flat-base-74274585 --name staging \
    --parent production --compute
  neonctl connection-string staging --project-id flat-base-74274585 --pooled
  ```
  Then `fly secrets set DATABASE_URL='<pooled connection string>' -a texas-bible-bowl-staging`.
  Console: Branches → New branch.
- **Diff before you reset** — the useful pre-reset check, and CLI-only (the console has no
  equivalent):
  ```bash
  neonctl branches schema-diff production staging --project-id flat-base-74274585
  ```
  Empty output means staging is schema-identical to prod, so a reset discards no schema
  work. Non-empty is the normal state after a migration merges to `main` — and what it
  prints is exactly the DDL a prod promotion will apply, which makes it worth reading on
  its own, not just before a reset.
- **Reset from prod** (refresh staging data / start a migration rehearsal). This DISCARDS
  all staging-only data:
  ```bash
  neonctl branches reset staging --parent --project-id flat-base-74274585 \
    --preserve-under-name staging-pre-reset-$(date +%Y%m%d)
  fly apps restart texas-bible-bowl-staging   # so the server drops old connections
  ```
  `--preserve-under-name` keeps the pre-reset branch as an undo. Drop the flag if you don't
  want one, because what it leaves behind is a second full copy of prod data — delete it
  with `neonctl branches delete <name> --project-id flat-base-74274585` once the reset looks
  good. Console: Branches → the staging branch → *Reset from parent*.
- **Migration rehearsal** (the reason for branch-only): reset the branch from prod, deploy
  the candidate code to staging — Flyway applies the new migrations to the branch against
  real prod-shaped data (the branch copies `flyway_schema_history`, so only the new
  versions run). If it survives, deploy the same code to prod, which applies the same
  migrations independently. NOTE: since merging to `main` auto-deploys staging, a merged
  migration hits the branch immediately — for a meaningful rehearsal, reset the branch
  from parent BEFORE merging (or rehearse pre-merge via `tools/deploy-staging.sh backend`
  from the feature branch).

Because the branch is a prod copy it contains real registration PII and prod user
accounts — treat staging access accordingly, and keep the branch count down: each extra
branch is another full copy of that data. Note the flip side when deleting one — the
project's history retention is 6 hours (`neonctl projects get flat-base-74274585 -o json`,
`history_retention_seconds`), so a preserved branch is often the only copy of prod older
than that window.

## Secrets (staging app)

Set on `texas-bible-bowl-staging`; distinct from prod except where noted:

- `DATABASE_URL` — the Neon branch connection string (above). Until it's set the server
  runs in-memory (fine for smoke-testing; data resets on restart).
- `ESV_API_TOKEN` — same token as prod (same non-profit license, still server-side only):
  `fly secrets set ESV_API_TOKEN=<token> -a texas-bible-bowl-staging`. Unset → ESV
  endpoints 503.
- `JWT_SECRET` — fresh random value, deliberately different from prod so tokens are not
  valid across environments.
- `ADMIN_EMAIL` / `ADMIN_PASSWORD` — deliberately NOT set. The Neon branch is a prod copy,
  so the prod admin accounts (same email + password) already sign in on staging; a separate
  seeded staging admin would just be a second credential guarding the same PII. Only set
  these (temporarily) if you need an admin while running in-memory (no `DATABASE_URL`) —
  and remember the seed persists in a real DB once created: it survives unsetting the
  secrets and only disappears with a user delete or a branch reset from parent.
- `ALLOWED_ORIGINS` — `https://texas-bible-bowl-staging-web.fly.dev`.

## Trying live games

Set *Live games* to By link in Season settings, then host from `/app/#host` and join from a phone at `/play`. After a change
to how games connect, also leave a lobby open and untouched for 15 minutes: the host's screen and the phones should still
be connected, with no "Connection lost".

## Smoke checklist after a deploy

1. `curl https://texas-bible-bowl-staging.fly.dev/health`
2. `curl https://texas-bible-bowl-staging.fly.dev/seasons/current`
3. Open https://texas-bible-bowl-staging-web.fly.dev, browse to the app (`/app/#study`),
   sign in with your prod admin account (the branch DB carries the prod users).

Both apps scale to zero when idle; the first request after a while pays a cold start
(~40 s for the JVM backend, ~1 s for nginx).
