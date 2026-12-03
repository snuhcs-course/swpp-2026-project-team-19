// Load test of the public customer APIs (I5-P49). See README.md in this folder before running it
// against the deployed server.
//
//   k6 run -e BASE_URL=https://bottlemap.o-r.kr -e MODE=smoke backend/loadtest/search.js
//   k6 run -e BASE_URL=https://bottlemap.o-r.kr backend/loadtest/search.js
//
// Each virtual user acts like a customer of the current app (android/.../network/BottleMapApi.kt):
// it opens the home screen, searches a whisky, opens a bar's menu, or looks up a bar by name,
// waiting a few seconds between requests. A small share of requests goes to the map-area and
// nearby-bar APIs that older builds still call.
//
// Search counts (API spec 3.10.6): a `product` search, an `alias_exact` search, and a `none`
// search raise the daily counts behind the popular whiskies. setup() searches each query once and
// stops the run before any load when one of them resolves to such a match, so only `brand`,
// `partial`, and `similar` queries are repeated. Popular-whisky cards (productId searches) are
// never opened for the same reason.

import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import exec from 'k6/execution';
import { Counter } from 'k6/metrics';

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8000').replace(/\/+$/, '');
const MODE = __ENV.MODE || 'load';
const VUS = Number(__ENV.VUS || 30);
const RAMP = __ENV.RAMP || '30s';
const DURATION = __ENV.DURATION || '5m';
const THINK_MIN = Number(__ENV.THINK_MIN || 1);
const THINK_MAX = Number(__ENV.THINK_MAX || 3);
const SUMMARY_JSON = __ENV.SUMMARY_JSON || 'loadtest-summary.json';

// Brand names: a brand alias match stops at step 1 (`brand`), which is never counted. Any query
// can be given instead with QUERIES (comma-separated); setup() checks them all the same way.
const DEFAULT_QUERIES = [
  '발베니', '아드벡', '라프로익', '글렌모렌지', '달모어', '보모어',
  '카발란', '글렌드로낙', '킬호만', '아란', 'Ardbeg', 'Balvenie',
];
const QUERIES = splitList(__ENV.QUERIES) || DEFAULT_QUERIES;
// Match types that change the search counts (3.10.6). `alias_exact` counts only with exactly
// one product, but any `alias_exact` query is refused to keep the rule simple.
const COUNTED_MATCH_TYPES = ['product', 'alias_exact', 'none'];

const ENDPOINTS = ['popular_products', 'all_bars', 'search_bars', 'bar_names', 'bar_menu', 'map_bars', 'nearby_bars'];

const unexpectedStatus = new Counter('unexpected_status');

function splitList(value) {
  if (!value) return null;
  const items = value.split(',').map((s) => s.trim()).filter(Boolean);
  return items.length > 0 ? items : null;
}

function seconds(duration) {
  const match = /^(\d+)(s|m)$/.exec(duration);
  if (!match) throw new Error(`Use a duration like 30s or 5m, not ${duration}`);
  return Number(match[1]) * (match[2] === 'm' ? 60 : 1);
}

const RAMP_SECONDS = seconds(RAMP);
const STEADY_SECONDS = seconds(DURATION);

function scenarios() {
  if (MODE === 'smoke') {
    return { smoke: { executor: 'constant-vus', vus: 1, duration: '30s' } };
  }
  if (MODE !== 'load') throw new Error(`MODE must be smoke or load, not ${MODE}`);
  return {
    load: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: RAMP, target: VUS },
        { duration: DURATION, target: VUS },
        { duration: RAMP, target: 0 },
      ],
      gracefulRampDown: '10s',
    },
  };
}

// A threshold per endpoint makes k6 keep that endpoint's own numbers, which the summary reports.
// The limits are loose on purpose: the task records p95, it does not set a target. Only the
// overall error rate stops the run, so a struggling server is not pushed until the watchdog
// restarts it (backend/deploy/watchdog.sh).
function thresholds() {
  const result = {
    http_req_failed: [{ threshold: 'rate<0.05', abortOnFail: true, delayAbortEval: '20s' }],
    'http_req_duration{phase:steady}': ['p(95)<5000'],
    'http_req_failed{phase:steady}': ['rate<0.05'],
  };
  for (const endpoint of ENDPOINTS) {
    result[`http_req_duration{phase:steady,endpoint:${endpoint}}`] = ['p(95)<5000'];
    result[`http_req_failed{phase:steady,endpoint:${endpoint}}`] = ['rate<0.05'];
    result[`unexpected_status{phase:steady,endpoint:${endpoint}}`] = ['count>=0'];
  }
  return result;
}

export const options = {
  scenarios: scenarios(),
  thresholds: thresholds(),
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  userAgent: 'bottlemap-loadtest/1.0 (k6)',
  setupTimeout: '120s',
};

// `steady` covers the time all VUs run (between the ramps); p95 is reported for it.
function phase() {
  if (MODE === 'smoke') return 'steady';
  const elapsed = (Date.now() - exec.scenario.startTime) / 1000;
  if (elapsed < RAMP_SECONDS) return 'ramp_up';
  if (elapsed < RAMP_SECONDS + STEADY_SECONDS) return 'steady';
  return 'ramp_down';
}

function params(endpoint, currentPhase) {
  return {
    tags: { endpoint, phase: currentPhase, name: endpoint },
    timeout: '30s',
  };
}

function query(values) {
  return Object.entries(values)
    .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`)
    .join('&');
}

function errorCode(response) {
  try {
    return response.json('error.code') || '-';
  } catch (_) {
    return '-';
  }
}

function expectOk(response, endpoint, currentPhase) {
  const ok = check(response, { [`${endpoint} 200`]: (r) => r.status === 200 }, { endpoint, phase: currentPhase });
  if (!ok) {
    unexpectedStatus.add(1, { endpoint, phase: currentPhase, status: String(response.status) });
    console.warn(`${endpoint} ${response.status} ${errorCode(response)} ${response.error || ''}`.trim());
  }
  return ok;
}

function get(endpoint, path, currentPhase = phase()) {
  const response = http.get(`${BASE_URL}${path}`, params(endpoint, currentPhase));
  expectOk(response, endpoint, currentPhase);
  return response;
}

function think() {
  sleep(THINK_MIN + Math.random() * (THINK_MAX - THINK_MIN));
}

function pick(items) {
  return items[Math.floor(Math.random() * items.length)];
}

export function setup() {
  const ready = http.get(`${BASE_URL}/health/ready`, params('setup', 'setup'));
  if (ready.status !== 200) fail(`${BASE_URL}/health/ready answered ${ready.status}; not starting`);

  const allBars = get('all_bars', '/api/search/all-bars', 'setup');
  if (allBars.status !== 200) fail('GET /api/search/all-bars failed; not starting');
  const bars = allBars.json('items').map((b) => ({ id: b.barId, name: b.name, lat: b.latitude, lng: b.longitude }));
  if (bars.length === 0) fail('No active bars; the menu, map and nearby requests would have nothing to ask for');

  const counted = [];
  const resultBarIds = {};
  for (const q of QUERIES) {
    const response = get('search_bars', `/api/search/bars?${query({ query: q, source: 'input', includeSoldOut: true, limit: 50 })}`, 'setup');
    if (response.status !== 200) fail(`Search for "${q}" answered ${response.status}; not starting`);
    const matchType = response.json('matchType');
    const items = response.json('items');
    console.log(`query "${q}": matchType=${matchType}, products=${response.json('matchedProducts').length}, rows=${items.length}`);
    if (COUNTED_MATCH_TYPES.includes(matchType)) counted.push(`"${q}" (${matchType})`);
    resultBarIds[q] = [...new Set(items.map((item) => item.barId))];
  }
  if (counted.length > 0) {
    fail(`These queries change the search counts (spec 3.10.6); replace them: ${counted.join(', ')}`);
  }

  // Bar-name lookups use the first two characters of real bar names, as a customer typing would.
  const barNameQueries = splitList(__ENV.BAR_NAME_QUERIES)
    || [...new Set(bars.map((b) => b.name.trim().slice(0, 2)).filter((s) => s.trim().length > 0))].slice(0, 20);

  console.log(`${bars.length} bars, ${QUERIES.length} whisky queries, ${barNameQueries.length} bar-name queries`);
  return { bars, resultBarIds, barNameQueries };
}

// Home screen: the app loads popular whiskies and every bar together.
function home() {
  const currentPhase = phase();
  const responses = http.batch([
    ['GET', `${BASE_URL}/api/search/popular-products?limit=10`, null, params('popular_products', currentPhase)],
    ['GET', `${BASE_URL}/api/search/all-bars`, null, params('all_bars', currentPhase)],
  ]);
  expectOk(responses[0], 'popular_products', currentPhase);
  expectOk(responses[1], 'all_bars', currentPhase);
  think();
}

function openMenu(barId) {
  get('bar_menu', `/api/bars/${barId}/menu?includeSoldOut=true`);
  think();
}

// Search a whisky, then open one of the bars found about half of the time.
function searchWhisky(data) {
  const q = pick(QUERIES);
  get('search_bars', `/api/search/bars?${query({ query: q, source: 'input', includeSoldOut: true, limit: 50 })}`);
  think();
  const found = data.resultBarIds[q];
  if (found.length > 0 && Math.random() < 0.5) openMenu(pick(found));
}

function barNames(data) {
  get('bar_names', `/api/search/bar-names?${query({ query: pick(data.barNameQueries), limit: 20 })}`);
  think();
}

// Older builds: the map area around a bar (0.1 degrees, half the allowed span) or bars within 2 km.
function legacy(data) {
  const bar = pick(data.bars);
  if (Math.random() < 0.5) {
    const area = { south: bar.lat - 0.05, west: bar.lng - 0.05, north: bar.lat + 0.05, east: bar.lng + 0.05 };
    get('map_bars', `/api/search/map-bars?${query(area)}`);
  } else {
    get('nearby_bars', `/api/search/nearby-bars?${query({ lat: bar.lat, lng: bar.lng, radiusMeters: 2000 })}`);
  }
  think();
}

// Share of each kind of visit, in percent.
const FLOWS = [
  [40, searchWhisky],
  [20, home],
  [20, (data) => openMenu(pick(data.bars).id)],
  [15, barNames],
  [5, legacy],
];

export default function (data) {
  let roll = Math.random() * 100;
  for (const [weight, flow] of FLOWS) {
    roll -= weight;
    if (roll < 0) {
      flow(data);
      return;
    }
  }
}

function metric(data, name, tags) {
  return data.metrics[`${name}{${tags}}`];
}

function ms(value) {
  return value === undefined ? '-' : value.toFixed(0);
}

function row(label, duration, failed, statuses) {
  const count = failed ? failed.values.passes + failed.values.fails : undefined;
  // k6 reports zeros for an endpoint that got no request; show dashes instead.
  if (!count) return [label, '0', '-', '-', '-', '-', '-', statuses].map(String);
  const v = duration ? duration.values : {};
  const failRate = failed ? `${(failed.values.rate * 100).toFixed(2)}%` : '-';
  return [label, count === undefined ? '-' : count, ms(v.med), ms(v['p(95)']), ms(v['p(99)']), ms(v.max), failRate, statuses]
    .map(String);
}

function table(rows) {
  const widths = rows[0].map((_, i) => Math.max(...rows.map((r) => r[i].length)));
  return rows.map((r) => r.map((cell, i) => (i === 0 ? cell.padEnd(widths[i]) : cell.padStart(widths[i]))).join('  ')).join('\n');
}

export function handleSummary(data) {
  const header = ['endpoint', 'requests', 'p50 ms', 'p95 ms', 'p99 ms', 'max ms', 'failed', 'unexpected'];
  const rows = [header];
  for (const endpoint of ENDPOINTS) {
    const tags = `phase:steady,endpoint:${endpoint}`;
    const unexpected = metric(data, 'unexpected_status', tags);
    rows.push(row(endpoint, metric(data, 'http_req_duration', tags), metric(data, 'http_req_failed', tags),
      unexpected ? unexpected.values.count : 0));
  }
  rows.push(row('all (steady)', metric(data, 'http_req_duration', 'phase:steady'), metric(data, 'http_req_failed', 'phase:steady'), '-'));

  const reqs = data.metrics.http_reqs;
  const lines = [
    '',
    `BottleMap public API load test: ${BASE_URL}, mode ${MODE}` +
      (MODE === 'load' ? `, ${VUS} VUs for ${DURATION} (ramp ${RAMP} each way)` : ''),
    `Started ${new Date(Date.now() - data.state.testRunDurationMs).toISOString()}, ran ${(data.state.testRunDurationMs / 1000).toFixed(0)} s`,
    `All requests incl. setup and ramps: ${reqs ? reqs.values.count : 0} (${reqs ? reqs.values.rate.toFixed(1) : 0}/s)`,
    '',
    'Steady phase only:',
    table(rows),
    '',
    'Failures by status are in the warnings above and in SUMMARY_JSON (unexpected_status).',
    '',
  ];
  return {
    stdout: lines.join('\n'),
    [SUMMARY_JSON]: JSON.stringify(data, null, 2),
  };
}
