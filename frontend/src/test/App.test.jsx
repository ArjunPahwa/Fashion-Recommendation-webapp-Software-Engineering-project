import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import App from '../App.jsx';
import { ok } from './http.js';
import { signIn } from '../session.js';

describe('App', () => {
  it('shows sign-in and none of the views when nobody is signed in', () => {
    vi.stubGlobal('fetch', vi.fn());

    render(<App />);

    expect(screen.getByRole('button', { name: /sign in/i })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /catalogue/i })).not.toBeInTheDocument();
  });

  it('gives a customer the catalogue and recommendations, but not policies', async () => {
    // The policy screen is admin-only in the API too: /api/admin/** is
    // hasRole("ADMIN"), so hiding the tab is a courtesy and not the control.
    // Hiding it is still right -- a visible tab that always fails is worse
    // than no tab.
    signIn({ token: 't', role: 'CUSTOMER' });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok({
      products: [], sourcesUsed: [], sourcesEmpty: [], degraded: false, reason: null,
    })));

    render(<App />);

    expect(await screen.findByRole('button', { name: /catalogue/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /recommendations/i })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /policies/i })).not.toBeInTheDocument();
  });

  it('gives an admin all three views', async () => {
    signIn({ token: 't', role: 'ADMIN' });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok({
      products: [], sourcesUsed: [], sourcesEmpty: [], degraded: false, reason: null,
    })));

    render(<App />);

    expect(await screen.findByRole('button', { name: /policies/i })).toBeInTheDocument();
  });

  it('signing out clears the session and returns to sign-in', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok({
      products: [], sourcesUsed: [], sourcesEmpty: [], degraded: false, reason: null,
    })));

    render(<App />);
    await userEvent.click(await screen.findByRole('button', { name: /sign out/i }));

    expect(await screen.findByRole('button', { name: /sign in/i })).toBeInTheDocument();
    expect(sessionStorage.getItem('recommender.token')).toBeNull();
  });
});
