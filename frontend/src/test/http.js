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
