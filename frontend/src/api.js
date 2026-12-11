// Every call to Spring Boot goes through here.
//
// One place that attaches the token and one place that interprets a failure.
// Spread across the views, a 401 would be handled four slightly different
// ways and the fourth would be the one that silently rendered an empty list.

import { token } from './session.js';

export class ApiError extends Error {
  constructor(status, body) {
    super(`Request failed with ${status}`);
    this.status = status;
    this.body = body;
  }
}

/**
 * What the backend said about a failed request, as lines to show.
 *
 * The screens show the backend's own words: a policy violation's path, code
 * and message; a rejected field's name and reason; an error's message. A
 * screen that maps an error to text of its own asserts something the backend
 * did not say (defects 43 to 48). The fallback is used only when the response
 * carries nothing to show, and then names the status or the error code.
 */
export function problemsOf(error, fallback) {
  if (!(error instanceof ApiError)) {
    return [fallback];
  }
  const body = error.body !== null && typeof error.body === 'object' ? error.body : {};
  if (Array.isArray(body.violations) && body.violations.length > 0) {
    return body.violations.map((violation) => `${violation.path}: ${violation.message} (${violation.code})`);
  }
  const details = Object.entries(body.details ?? {}).map(([field, message]) => `${field}: ${message}`);
  if (details.length > 0) {
    return body.message ? [body.message, ...details] : details;
  }
  if (body.message) {
    return [body.message];
  }
  return [body.error ? `${fallback} (${body.error})` : `${fallback} (HTTP ${error.status})`];
}

async function request(path, options = {}) {
  const headers = { ...(options.headers ?? {}) };
  const bearer = token();
  if (bearer) {
    headers.Authorization = `Bearer ${bearer}`;
  }
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }

  const response = await fetch(path, {
    ...options,
    headers,
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
  });

  // A 204 and an empty body are not errors, and JSON.parse would throw on
  // both. Read the text first and only parse when there is something to parse.
  const text = await response.text();
  const parsed = text.length === 0 ? null : JSON.parse(text);

  if (!response.ok) {
    throw new ApiError(response.status, parsed);
  }
  return parsed;
}

export function login(email, password) {
  return request('/api/auth/login', {
    method: 'POST',
    body: { email, password },
  });
}

export function products({ page = 0, size = 20, indexGroup = null } = {}) {
  const filter = indexGroup ? `&indexGroup=${encodeURIComponent(indexGroup)}` : '';
  return request(`/api/products?page=${page}&size=${size}${filter}`);
}

export function recommendations({ limit = 20 } = {}) {
  return request(`/api/recommendations?limit=${limit}`);
}

export function policies() {
  return request('/api/admin/policies');
}

export function setPolicyEnabled(id, enabled, version) {
  return request(`/api/admin/policies/${encodeURIComponent(id)}/enabled`, {
    method: 'PATCH',
    body: { enabled, version },
  });
}

/**
 * The answers to "what are you shopping for?": the dataset's five index
 * groups, spelled as the backend validates them. Not gender: the dataset has
 * none, and these groups are accurate to it.
 */
export const SHOPPING_FOR = ['Ladieswear', 'Menswear', 'Divided', 'Baby/Children', 'Sport'];

export function register(email, password, shoppingFor, age) {
  return request('/api/auth/register', {
    method: 'POST',
    body: { email, password, shoppingFor, age },
  });
}

// LIKE, WISHLIST and VIEW (from the product page) are the interactions this
// UI can honestly produce. PURCHASE needs a checkout, and there is none.
function interact(productId, kind) {
  return request('/api/me/interactions', {
    method: 'POST',
    body: { productId, kind },
  });
}

export function like(productId) {
  return interact(productId, 'LIKE');
}

export function addToWishlist(productId) {
  return interact(productId, 'WISHLIST');
}

export function removeFromWishlist(productId) {
  return request(`/api/me/wishlist/${encodeURIComponent(productId)}`, { method: 'DELETE' });
}

export function wishlist() {
  return request('/api/me/wishlist');
}

export function preferences() {
  return request('/api/me/preferences');
}

export function setPreferences(body) {
  return request('/api/me/preferences', { method: 'PUT', body });
}

// A VIEW is recorded each time a product is opened: the author's decision,
// because that is what a view is.
export function view(productId) {
  return interact(productId, 'VIEW');
}

export function product(id) {
  return request(`/api/products/${encodeURIComponent(id)}`);
}

export function onboardingProducts() {
  return request('/api/onboarding/products');
}

// ---------------------------------------------------------- administration

export function jobs() {
  return request('/api/admin/jobs');
}

export function updateJob(name, body) {
  return request(`/api/admin/jobs/${encodeURIComponent(name)}`, { method: 'PUT', body });
}

export function triggerJob(name) {
  return request(`/api/admin/jobs/${encodeURIComponent(name)}/runs`, { method: 'POST' });
}

export function jobRuns(name) {
  return request(`/api/admin/jobs/${encodeURIComponent(name)}/runs`);
}

export function importCatalogue() {
  return request('/api/admin/catalog/import', { method: 'POST' });
}

export function importCustomers() {
  return request('/api/admin/customers/import', { method: 'POST' });
}

export function policy(id) {
  return request(`/api/admin/policies/${encodeURIComponent(id)}`);
}

export function createPolicy(body) {
  return request('/api/admin/policies', { method: 'POST', body });
}

export function updatePolicy(id, body) {
  return request(`/api/admin/policies/${encodeURIComponent(id)}`, { method: 'PUT', body });
}
