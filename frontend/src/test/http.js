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
