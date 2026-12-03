# Load test of the public customer APIs (I5-P49)

`search.js` is a [k6](https://grafana.com/docs/k6/latest/) script that puts customer traffic on the public APIs (spec 2.2) and reports p50, p95, and p99 latency and the error rate per endpoint. By default it runs 30 virtual users for 5 minutes, with a 30-second ramp up and a 30-second ramp down. p95 is reported for the 5 minutes when all of them run.

Each virtual user acts like a customer of the current app, waiting 1 to 3 seconds between requests:

| Share | Visit | Requests |
|---|---|---|
| 40% | Search a whisky | `GET /api/search/bars?query=...`, then half the time `GET /api/bars/{barId}/menu` for a bar it found |
| 20% | Home screen | `GET /api/search/popular-products` and `GET /api/search/all-bars` together |
| 20% | Open a bar | `GET /api/bars/{barId}/menu` |
| 15% | Find a bar by name | `GET /api/search/bar-names` |
| 5% | Older builds | `GET /api/search/map-bars` or `GET /api/search/nearby-bars` |

Bar photo files are left out: they measure S3 more than the API.

## Search counts

A search answered `200` raises the daily counts behind the popular whiskies when it resolves to `product`, to `alias_exact` with one product, or to `none` (spec 3.10.6). Repeating such a search thousands of times would take over the ranking on the deployed server. So:

- The default queries are brand names (`brand` is never counted). Give others with `QUERIES`.
- Before any load, `setup()` searches each query once and stops the run if one of them resolves to `product`, `alias_exact`, or `none`, naming it. That single search is counted, which is harmless.
- Popular-whisky cards (`productId` searches, always `product`) are never opened.

## Before running against the deployed server

1. Pick an off-peak time and tell the team; nobody should merge to `main` during the run (a merge deploys and restarts the API).
2. Check that no menu import is processing (`/admin/`). The watchdog restarts the API after 3 failed readiness checks in a row (`backend/deploy/watchdog.sh`), and a restart interrupts imports.
3. Open CloudWatch for the run: EC2 `bottlemap-api` CPUUtilization and CPUCreditBalance (a `t3.micro` slows down once its credits run out), RDS `bottlemap-db` CPUUtilization and DatabaseConnections.

## Running

Install k6 (`brew install k6`, `winget install k6`, or the Linux packages on the k6 site). From the repository root:

```sh
# 1. Smoke run: 1 VU for 30 s. Check the matchType of each query in the log.
k6 run -e BASE_URL=https://bottlemap.o-r.kr -e MODE=smoke backend/loadtest/search.js

# 2. The load test: 30 VUs for 5 min.
k6 run -e BASE_URL=https://bottlemap.o-r.kr -e SUMMARY_JSON=loadtest-summary-$(date +%Y%m%d-%H%M).json backend/loadtest/search.js
```

Without `BASE_URL` the script runs against `http://localhost:8000`.

| Variable | Default | Meaning |
|---|---|---|
| `BASE_URL` | `http://localhost:8000` | Server to test |
| `MODE` | `load` | `smoke` (1 VU, 30 s) or `load` |
| `VUS` | `30` | Virtual users in `load` |
| `DURATION` | `5m` | Time all VUs run, as `30s` or `5m` |
| `RAMP` | `30s` | Ramp up and ramp down time each |
| `THINK_MIN`, `THINK_MAX` | `1`, `3` | Seconds between a user's requests |
| `QUERIES` | 12 brand names | Whisky queries, comma-separated |
| `BAR_NAME_QUERIES` | First two characters of up to 20 bar names | Bar-name queries, comma-separated |
| `SUMMARY_JSON` | `loadtest-summary.json` | File for the full k6 summary (git ignores `loadtest-summary*.json`) |

The run stops by itself when more than 5% of all requests fail (checked after the first 20 s), so a struggling server is not pushed until the watchdog restarts it. Stop it by hand with Ctrl+C at any time; the summary is still printed.

## Reading the result

The summary at the end has one row per endpoint for the steady phase: requests, p50, p95, p99, and max in milliseconds, the share of failed requests, and the count of responses other than `200`. Each response other than `200` is also logged as a warning with its status and `error.code`. k6 marks a threshold as failed when an endpoint's p95 is over 5 s or more than 5% of its requests fail; these limits only flag a clear problem, the task records the numbers rather than meeting a target.

Record with the result: the date and time (KST), where k6 ran (network), the server version (commit on `main`), the number of active bars, the queries, and the CloudWatch peaks for the same minutes.

## Result: 2026-12-04 (I5-P49)

**Conditions.** 30 VUs for 5 minutes (30 s ramps), 01:47 to 01:53 KST on 2026-12-04, against `https://bottlemap.o-r.kr` running `39b951a` (one `t3.micro`, one uvicorn process, RDS `db.t*.micro`). 17 active bars, the 12 default brand queries. k6 ran on a team member's laptop over the internet, so its numbers include the network round trip; the server numbers come from the request log (`scripts/request_stats.py`).

**No errors.** 0 of 5,644 k6 requests failed and the server logged 0 `5xx` of 5,652 requests. No request took 1 s or more. The steady phase held about 1,030 requests a minute (17 per second).

| Endpoint | Requests (steady, k6) | k6 p50 | k6 p95 | k6 p99 | Server p50 | Server p95 | Server p99 |
|---|---|---|---|---|---|---|---|
| `GET /api/bars/{barId}/menu` | 1,476 | 56 | **269** | 373 | 30 | **218** | 322 |
| `GET /api/search/bars` | 1,438 | 37 | 147 | 268 | 17 | 64 | 221 |
| `GET /api/search/all-bars` | 740 | 19 | 79 | 221 | 8 | 40 | 115 |
| `GET /api/search/popular-products` | 740 | 22 | 80 | 219 | 12 | 35 | 126 |
| `GET /api/search/bar-names` | 550 | 16 | 117 | 220 | 5 | 35 | 199 |
| `GET /api/search/map-bars` | 92 | 16 | 82 | 199 | 6 | 32 | 98 |
| `GET /api/search/nearby-bars` | 80 | 17 | 43 | 204 | 6 | 27 | 83 |
| **All** | 5,116 | 35 | **164** | 323 | 16 | **81** | 279 |

Times are in ms. k6 columns cover the 5-minute steady phase; server columns cover the whole run, ramps and `setup()` included.

**Resources (CloudWatch peaks during the run).** EC2 CPUUtilization 11.7%, CPUCreditBalance 288 (the `t3.micro` maximum, unchanged from before the run); RDS CPUUtilization 6.65%, DatabaseConnections 5 (unchanged: the API's pool did not need more than its 5 connections).

**Findings.**

- The public APIs handle this load with a large margin: server p95 81 ms overall, CPU near the instance's baseline, and no CPU credits spent.
- The bar menu is the slowest endpoint (server p95 218 ms against 35 to 64 ms for the others). It makes about ten database queries per request (bar, board, items, options, products, brands, hours, exceptions, photos, phone), with no external call. It needs no change at this scale; it is the first endpoint to look at if traffic grows.
- The difference between k6 and server numbers (p95 164 against 81 ms) is the network, TLS, and Caddy between the laptop and the API.
- In the smoke run before (1 VU, 2026-12-03 16:35 KST), one menu request took 1,386 ms on the server. It did not recur in 337 single requests measured afterwards nor in the 1,627 menu requests of this run, and no other work was logged at that moment; it was a transient delay outside the code (database or instance), not a property of the endpoint.

**Limits.** One client location; 30 users waiting 1 to 3 s between requests is a realistic active-customer load, not the server's maximum throughput. Bar photo files were not tested.
