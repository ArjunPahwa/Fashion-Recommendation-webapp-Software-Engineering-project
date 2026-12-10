// The signed-in identity, as the browser holds it.
//
// sessionStorage rather than localStorage: it survives a page refresh, which
// a demonstration needs, and is cleared when the tab closes. Both are readable
// by any script running on the page, so neither protects the token against an
// XSS hole; the difference is only how long the exposure lasts. A real
// deployment would use an HttpOnly cookie, which this does not, and that is a
// stated limitation rather than an oversight.

const TOKEN = 'recommender.token';
const ROLE = 'recommender.role';

export function signIn({ token, role }) {
  sessionStorage.setItem(TOKEN, token);
  sessionStorage.setItem(ROLE, role);
}

export function signOut() {
  sessionStorage.removeItem(TOKEN);
  sessionStorage.removeItem(ROLE);
}

export function token() {
  return sessionStorage.getItem(TOKEN);
}

export function role() {
  return sessionStorage.getItem(ROLE);
}

export function isAdmin() {
  return role() === 'ADMIN';
}

export function isSignedIn() {
  return token() !== null;
}
