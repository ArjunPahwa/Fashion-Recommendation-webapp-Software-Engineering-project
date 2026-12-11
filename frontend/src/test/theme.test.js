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
  it('is dark by default, whatever the system prefers', () => {
    // The author's decision: dark is the default. Following the system is
    // still offered, as a choice.
    systemPrefersDark(false);

    applyTheme();

    expect(preference()).toBe('dark');
    expect(theme()).toBe('dark');
  });

  it('follows the system when that is chosen, and remembers the choice', () => {
    const system = systemPrefersDark(false);
    setPreference('system');
    expect(theme()).toBe('light');
    expect(localStorage.getItem('theme')).toBe('system');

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

    expect(preference()).toBe('dark');
    expect(theme()).toBe('dark');
  });

  it('works where the browser cannot report a preference', () => {
    // jsdom, and older browsers, have no matchMedia.
    applyTheme();

    expect(theme()).toBe('dark');
  });
});
