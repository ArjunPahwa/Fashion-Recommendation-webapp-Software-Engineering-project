import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import App from '../App.jsx';
import { created, ok, product, routes } from './http.js';

const DRESS = product('0000000031', 'Dress', 'Garment Full body');
const SHORTS = product('0000000024', 'Shorts', 'Garment Lower body');

function serve() {
  const fetch = routes({
    'POST /api/auth/register': created({ id: 'c1', email: 'new@example.invalid', role: 'CUSTOMER' }),
    'POST /api/auth/login': ok({ token: 'fresh', role: 'CUSTOMER' }),
    'GET /api/onboarding/products': ok([DRESS, SHORTS]),
    'GET /api/me/wishlist': ok([]),
    'POST /api/me/interactions': created(null),
    'GET /api/recommendations': ok({
      products: [], sourcesUsed: ['POPULARITY'], sourcesEmpty: [], degraded: false, reason: null,
    }),
  });
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

async function register() {
  await userEvent.click(screen.getByRole('button', { name: /create an account/i }));
  await userEvent.type(screen.getByLabelText(/email/i), 'new@example.invalid');
  await userEvent.type(screen.getByLabelText(/password/i), 'a-long-enough-password');
  await userEvent.click(screen.getByRole('button', { name: /create account/i }));
}

describe('Onboarding', () => {
  it('follows registration, and each pick is recorded as a like', async () => {
    // The author's decision: shown once, after registration; a pick is a
    // LIKE, the same interaction the cards make.
    const fetch = serve();

    render(<App />);
    await register();

    const dress = within((await screen.findByRole('heading', { level: 3, name: 'Dress' })).closest('article'));
    expect(screen.queryByRole('button', { name: /^wishlist$/i })).not.toBeInTheDocument();
    await userEvent.click(dress.getByRole('button', { name: /^like/i }));

    const posted = fetch.mock.calls.filter(([url, options = {}]) =>
      url === '/api/me/interactions' && options.method === 'POST');
    expect(JSON.parse(posted[0][1].body)).toEqual({ productId: DRESS.id, kind: 'LIKE' });
    expect(await dress.findByRole('button', { name: /liked/i })).toBeDisabled();
  });

  it('can be skipped, and leads to recommendations', async () => {
    serve();

    render(<App />);
    await register();
    await userEvent.click(await screen.findByRole('button', { name: /skip/i }));

    expect(await screen.findByRole('button', { name: /^recommendations$/i })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { level: 3, name: 'Dress' })).not.toBeInTheDocument();
  });

  it('says continue rather than skip once something is picked', async () => {
    serve();

    render(<App />);
    await register();
    const dress = within((await screen.findByRole('heading', { level: 3, name: 'Dress' })).closest('article'));
    await userEvent.click(dress.getByRole('button', { name: /^like/i }));
    await userEvent.click(await screen.findByRole('button', { name: /continue/i }));

    expect(await screen.findByRole('button', { name: /^recommendations$/i })).toBeInTheDocument();
  });

  it('is not shown on an ordinary sign-in', async () => {
    serve();

    render(<App />);
    await userEvent.type(screen.getByLabelText(/email/i), 'new@example.invalid');
    await userEvent.type(screen.getByLabelText(/password/i), 'a-long-enough-password');
    await userEvent.click(screen.getByRole('button', { name: /^sign in$/i }));

    expect(await screen.findByRole('button', { name: /^recommendations$/i })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /skip/i })).not.toBeInTheDocument();
  });
});
