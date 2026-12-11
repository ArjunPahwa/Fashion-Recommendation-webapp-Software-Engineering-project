/**
 * Light or dark. The author's choice: follow the operating system by default,
 * with an explicit Light or Dark in the header that is remembered on this
 * device. The resolved theme is written to <html data-theme>, which is all
 * the stylesheet reads.
 *
 * localStorage rather than sessionStorage, unlike the token: a theme is a
 * preference of the device, not of a sign-in, and is nothing to protect.
 */

const KEY = 'theme';
const CHOICES = ['system', 'light', 'dark'];

let watched = null;

export function preference() {
  const stored = localStorage.getItem(KEY);
  return CHOICES.includes(stored) ? stored : 'system';
}

export function setPreference(choice) {
  if (choice === 'system') {
    localStorage.removeItem(KEY);
  } else {
    localStorage.setItem(KEY, choice);
  }
  applyTheme();
}

function systemQuery() {
  return typeof window.matchMedia === 'function'
    ? window.matchMedia('(prefers-color-scheme: dark)')
    : null;
}

function onSystemChange() {
  if (preference() === 'system') {
    resolve();
  }
}

function resolve() {
  const choice = preference();
  const dark = choice === 'dark' || (choice === 'system' && Boolean(systemQuery()?.matches));
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
}

/** Applies the current preference, and keeps following the system while it is "system". */
export function applyTheme() {
  watched?.removeEventListener('change', onSystemChange);
  watched = systemQuery();
  watched?.addEventListener('change', onSystemChange);
  resolve();
}
