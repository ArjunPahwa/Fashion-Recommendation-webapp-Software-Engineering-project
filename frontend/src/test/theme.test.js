import { describe, expect, it, vi } from 'vitest';
import { applyTheme, preference, setPreference } from '../theme.js';

function systemPrefersDark(dark) {
  const listeners = [];
  const query = {
    matches: dark,
    addEventListener: (_, listener) => listeners.push(listener),
    removeEventListener: vi.fn(),
  };
  vi.stubGlobal('matchMedia', vi.fn(() => query));
  return {
    change(nowDark) {
      query.matches = nowDark;
      listeners.forEach((listener) => listener({ matches: nowDark }));
    },
  };
}

const theme = () => document.documentElement.dataset.theme;

describe('theme', () => {
  it('follows the system by default', () => {
    systemPrefersDark(true);

    applyTheme();

    expect(preference()).toBe('system');
    expect(theme()).toBe('dark');
  });

  it('keeps following the system when it changes, while the preference is system', () => {
    const system = systemPrefersDark(false);
    applyTheme();
    expect(theme()).toBe('light');

    system.change(true);

    expect(theme()).toBe('dark');
  });

  it('an explicit choice overrides the system and is remembered', () => {
    const system = systemPrefersDark(true);

    setPreference('light');

    expect(theme()).toBe('light');
    expect(preference()).toBe('light');
    expect(localStorage.getItem('theme')).toBe('light');
    system.change(true);
    expect(theme()).toBe('light');
  });

  it('ignores a stored value it does not know', () => {
    systemPrefersDark(false);
    localStorage.setItem('theme', 'purple');

    applyTheme();

    expect(preference()).toBe('system');
    expect(theme()).toBe('light');
  });

  it('works where the browser cannot report a preference', () => {
    // jsdom, and older browsers, have no matchMedia.
    applyTheme();

    expect(theme()).toBe('light');
  });
});
