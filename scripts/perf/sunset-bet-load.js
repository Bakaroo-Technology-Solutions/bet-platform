import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

// Run only against an isolated, simulated non-production environment. This deliberately
// does not create financial records unless PERF_BET_PAYLOAD is supplied by the operator.
const baseUrl = __ENV.BASE_URL || 'http://127.0.0.1:8080';
const token = __ENV.PLAYER_TOKEN || '';
const eventIds = (__ENV.EVENT_IDS || '').split(',').filter(Boolean);
const failures = new Rate('sunset_http_failures');
const browseLatency = new Trend('sunset_browse_latency', true);
const oddsLatency = new Trend('sunset_odds_latency', true);
const betAttempts = new Counter('sunset_bet_attempts');

if (__ENV.PERF_ALLOW_NONPROD !== 'true') {
  throw new Error('Set PERF_ALLOW_NONPROD=true after confirming this is an isolated simulated environment.');
}
if (!token) {
  throw new Error('PLAYER_TOKEN must be a short-lived token for a seeded, eligible simulated player.');
}
if (/prod(uction)?|real-money/i.test(baseUrl)) {
  throw new Error('Production-looking hosts are forbidden by this harness.');
}

export const options = {
  scenarios: {
    sports_browse: {
      executor: 'ramping-vus', startVUs: 1,
      stages: [{ duration: '2m', target: 25 }, { duration: '5m', target: 100 }, { duration: '2m', target: 0 }],
      exec: 'browse',
    },
    odds_reads: {
      executor: 'constant-arrival-rate', rate: 40, timeUnit: '1s', duration: '5m',
      preAllocatedVUs: 20, maxVUs: 100, exec: 'readOdds', startTime: '30s',
    },
    bet_submit: {
      executor: 'constant-arrival-rate', rate: Number(__ENV.BET_RATE || 5), timeUnit: '1s', duration: '2m',
      preAllocatedVUs: 10, maxVUs: 50, exec: 'submitBet', startTime: '1m',
      tags: { workload: 'simulated_financial_write' },
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{workload:read}': ['p(95)<500', 'p(99)<1500'],
    'http_req_duration{workload:simulated_financial_write}': ['p(95)<1500', 'p(99)<4000'],
  },
};

function headers() {
  const result = { Accept: 'application/json' };
  if (token) result.Authorization = `Bearer ${token}`;
  return result;
}

export function browse() {
  const started = Date.now();
  const response = http.get(`${baseUrl}/api/v1/player/sports/events?page=${__ITER % 4}&size=25`, {
    headers: headers(), tags: { workload: 'read' }, timeout: '10s',
  });
  browseLatency.add(Date.now() - started);
  const ok = check(response, { 'events response is 200': (r) => r.status === 200 });
  failures.add(!ok);
  sleep(0.2);
}

export function readOdds() {
  if (eventIds.length === 0) return;
  const eventId = eventIds[__ITER % eventIds.length];
  const started = Date.now();
  const response = http.get(`${baseUrl}/api/v1/player/events/${eventId}/odds`, {
    headers: headers(), tags: { workload: 'read' }, timeout: '10s',
  });
  oddsLatency.add(Date.now() - started);
  const ok = check(response, { 'odds response is 200': (r) => r.status === 200 });
  failures.add(!ok);
}

export function submitBet() {
  if (!token || !__ENV.PERF_BET_PAYLOAD) return;
  const payload = JSON.parse(__ENV.PERF_BET_PAYLOAD);
  payload.idempotencyKey = `perf-${__VU}-${__ITER}-${Date.now()}`;
  const response = http.post(`${baseUrl}/api/v1/player/bet-slip/submit`, JSON.stringify(payload), {
    headers: { ...headers(), 'Content-Type': 'application/json' },
    tags: { workload: 'simulated_financial_write' }, timeout: '15s',
    responseCallback: http.expectedStatuses(200, 201, 409, 422),
  });
  betAttempts.add(1);
  const ok = check(response, { 'bet accepted or safely rejected': (r) => [200, 201, 409, 422].includes(r.status) });
  failures.add(!ok);
}
