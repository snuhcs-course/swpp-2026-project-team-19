# Owner web browser E2E (I5-P44)

One Playwright test runs the whole owner flow in a real browser (Chromium), against the real API, owner web build,
and operator dashboard:

1. The owner signs in with "Google로 로그인" on `/owner/` (a new account).
2. The owner applies for a new bar: business number, representative, and opening date typed in, NTS check
   (faked, see below), bar name, cover photo, address, bar phone, menu photo, contact phone, and submit.
3. The operator signs in on `/admin/` and approves the application, typing in the coordinates.
4. The owner opens the approved bar, edits the one-line intro, default pour, and regular hours, and adds a second
   bar photo.
5. The owner reviews the menu photo's AI reading (the first import, which approval started) and publishes it.
6. `GET /api/bars/{barId}/menu`, called as a guest, shows the bar info, hours, photos, and published menu.
7. The owner edits a published item's price and marks another sold out, and the public menu shows the change.

The order of 5 and the menu edit follows the app: while an import is open, the menu cannot be edited.

## Run

From `e2e/` (Node 22, `uv`, and a local PostgreSQL):

```sh
npm ci            # once
npm run e2e       # builds owner-web, installs Chromium if missing, prepares the database, runs the tests
npm run e2e -- --headed      # arguments after -- go to Playwright (--ui, --debug, --repeat-each=3, ...)
npx playwright show-report   # the HTML report of the last run
```

`npm run e2e` takes about 30 seconds after the first run. `npx playwright test` alone skips the build and the
database preparation.

### The database

The tests use their own database, `bottlemap_e2e`. Every run rebuilds its schema from the migrations and loads the
product catalogue (`ai/catalog/`, no bars), and every test starts from that state
([backend/e2e_db.py](backend/e2e_db.py)). The name must end with `_e2e` and the host must be local, or the scripts
stop. The development, test, and deployed databases are never touched, and the reset scripts in
`backend/scripts/` are not used.

The connection (host, port, user, password) comes from `backend/.env`. Nothing else in that file is read, so API keys
in it never reach these runs. The `bottlemap` role usually cannot create databases, so create it once as a superuser:

```sh
sudo -u postgres createdb -O bottlemap bottlemap_e2e
```

To use another server or role, set `E2E_POSTGRES_HOST`, `E2E_POSTGRES_PORT`, `E2E_POSTGRES_USER`,
`E2E_POSTGRES_PASSWORD`, or `E2E_POSTGRES_DATABASE` (still ending with `_e2e`).

Ports: the API runs on 18000 (`E2E_API_PORT`) and the Supabase stub on 54399 (`E2E_STUB_PORT`). If something
already listens there, the run stops instead of using it.

### On GitHub Actions

[.github/workflows/owner-web-e2e.yml](../.github/workflows/owner-web-e2e.yml) runs `npm run e2e` on a pull request
that changes `e2e/`, `owner-web/`, the backend app, migrations, or catalogue, and on demand (Run workflow). The
database is a Postgres 18 service container named `bottlemap_e2e`, given to the scripts with `E2E_POSTGRES_*`. It
uses no secret. When a test fails, the HTML report, the traces, and the API request log are uploaded as the
`owner-web-e2e-report` artifact for 7 days. It is not a required check.

## What is real and what is replaced

| Part | In the E2E run |
|---|---|
| API, owner web build, `/admin` | Real, unchanged. No server or page code was changed for the tests. |
| Google login (Supabase) | [stub/supabase.mjs](stub/supabase.mjs): a local server with a key pair it makes at start-up. The API reads its public key from `SUPABASE_URL/auth/v1/.well-known/jwks.json` as it does Supabase's, like the `supabase` fixture of `backend/tests/conftest.py`. The pages run the real supabase-js PKCE flow against it; its `/authorize` comes straight back with a code for the account the test chose (an `e2e_login` cookie). |
| Operator role | A `users` row with `user_type = operator`, written by the reset step (operators are set in the database). The owner is an ordinary account and becomes the owner only through the approval. |
| Menu photo AI | `MENU_EXTRACTOR=mock`: a file name with `sample` returns the short sample menu. |
| Photo storage | `IMAGE_STORAGE=local`, in `e2e/.run/images`. |
| NTS business check | The API calls a fixed URL when `NTS_SERVICE_KEY` is set, so the key is never set, and [backend/serve.py](backend/serve.py) overrides the `get_business_verifier` dependency with a fake that matches (as backend tests do). |
| Certificate OCR (CLOVA) | Not set, so the API answers `503 OCR_UNAVAILABLE`; the test types the values ("직접 입력하기"). |
| Kakao (address search, map) | No key: the owner web takes a typed address and `/admin` typed coordinates. |
| supabase-js for `/admin` | The page loads it from jsDelivr; the test serves the same npm file from `node_modules` (`supabase-js-admin`), so the page's integrity check still passes. |
| Pictures | Drawn by [support/images.ts](support/images.ts). Nothing under `data/` is used. |

Every browser request to a host other than 127.0.0.1 or localhost is aborted, and a test that made one fails
([support/fixtures.ts](support/fixtures.ts)). Gemini, OpenRouter, CLOVA, NTS, Discord, and Supabase keys are removed
from the API's environment before it starts ([backend/e2e_env.py](backend/e2e_env.py)).

The API's request log goes to `e2e/.run/api-requests.log`. Traces and screenshots of failed tests are in
`e2e/test-results/`.

## Files

| Path | What it is |
|---|---|
| `playwright.config.ts` | Starts the Supabase stub and the API; one worker, since the tests share one database. |
| `scripts/run.mjs` | `npm run e2e`. |
| `backend/e2e_env.py` | The environment of every E2E backend process, and the checks on it. |
| `backend/e2e_db.py` | `prepare` (create, migrate, seed, snapshot) and `reset` (back to the snapshot, plus operators). |
| `backend/serve.py` | The API for the run, with the fake NTS check. |
| `stub/supabase.mjs` | The Supabase stub. |
| `support/` | Fixtures (database reset, two browser contexts, sign-in, the network guard), API helpers, test pictures. |
| `tests/owner-flow.spec.ts` | The flow above. |
