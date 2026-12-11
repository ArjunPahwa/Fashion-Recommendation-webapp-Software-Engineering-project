import { vi } from 'vitest';

// Fake fetch responses.
//
// text() rather than json(), because api.js reads the body as text and only
// parses when there is something to parse. A fake that only offered json()
// would pass tests that the real client would fail on a 204.

export function ok(body) {
  return { ok: true, status: 200, text: async () => JSON.stringify(body) };
}

export function created(body) {
  return { ok: true, status: 201, text: async () => JSON.stringify(body) };
}

export function fail(status, body = null) {
  return {
    ok: false,
    status,
    text: async () => (body === null ? '' : JSON.stringify(body)),
  };
}

/** A policy as /api/admin/policies returns it. */
export function policy(overrides = {}) {
  return {
    id: 'summer-dresses',
    name: 'summer dresses',
    scope: 'CANDIDATE',
    type: 'SOFT',
    priority: 100,
    enabled: false,
    version: 0,
    usable: true,
    violations: [],
    ...overrides,
  };
}

/** A product as /api/products and /api/recommendations return it. */
export function product(id, name, group = 'Garment Upper body') {
  return {
    id,
    name,
    productType: 'Vest top',
    productGroup: group,
    colourGroup: 'Black',
    department: 'Jersey Basic',
    available: true,
    purchaseCount: 10,
  };
}

export function noContent() {
  return { ok: true, status: 204, text: async () => '' };
}

/**
 * A fetch fake that answers by method and path, so a test of a whole screen
 * can serve the several endpoints it calls. Unknown requests fail loudly
 * rather than returning something plausible.
 */
export function routes(table) {
  return vi.fn(async (path, options = {}) => {
    const key = `${options.method ?? 'GET'} ${path.split('?')[0]}`;
    const answer = table[key];
    if (answer === undefined) {
      throw new Error(`No fake response for ${key}`);
    }
    return typeof answer === 'function' ? answer(options) : answer;
  });
}

/** What App passes every view: nothing liked, an empty wishlist. */
export function activity(overrides = {}) {
  return {
    wishlist: [],
    wishlistFailed: false,
    liked: new Set(),
    like: vi.fn(),
    toggleWishlist: vi.fn(),
    ...overrides,
  };
}

/** A job definition as /api/admin/jobs returns it. */
export function job(overrides = {}) {
  return {
    name: 'PROFILE_RECONCILIATION',
    cronExpression: '0 0 3 * * *',
    enabled: true,
    dependsOn: null,
    maxAttempts: 3,
    backoffSeconds: 60,
    maxDurationMs: 60000,
    lastSucceededAt: null,
    version: 4,
    ...overrides,
  };
}

/** One run as /api/admin/jobs/{name}/runs returns it. */
export function run(overrides = {}) {
  return {
    id: 'r1',
    jobName: 'PROFILE_RECONCILIATION',
    status: 'SUCCEEDED',
    attempt: 1,
    triggerType: 'MANUAL',
    triggeredBy: 'admin',
    queuedAt: '2026-12-11T10:00:00Z',
    startedAt: '2026-12-11T10:00:01Z',
    finishedAt: '2026-12-11T10:00:02.250Z',
    nextAttemptAt: null,
    reason: null,
    message: null,
    itemsProcessed: 2000,
    ...overrides,
  };
}

/** The requests a routes() fake received for one method and path, bodies parsed. */
export function sent(fetch, method, path) {
  return fetch.mock.calls
    .filter(([url, options = {}]) => url.split('?')[0] === path && (options.method ?? 'GET') === method)
    .map(([, options = {}]) => (options.body === undefined ? undefined : JSON.parse(options.body)));
}

/**
 * A response that arrives only when the test says so, for asserting what the
 * screen does while a request is in flight.
 */
export function deferred() {
  let resolve;
  const promise = new Promise((done) => { resolve = done; });
  return { answer: () => promise, resolve };
}

/** Answers each call with the next response in turn, repeating the last. */
export function inTurn(...responses) {
  let call = 0;
  return () => responses[Math.min(call++, responses.length - 1)];
}
