import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import App from '../App.jsx';
import { created, noContent, ok, product, routes } from './http.js';
import { signIn } from '../session.js';

const TOP = product('0000000025', 'Top');
const SHORTS = product('0000000024', 'Shorts', 'Garment Lower body');

function serve(overrides = {}) {
  const fetch = routes({
    'GET /api/recommendations': ok({
      products: [TOP, SHORTS], sourcesUsed: ['POPULARITY'], sourcesEmpty: [], degraded: false, reason: null,
    }),
    'GET /api/products': ok({ content: [TOP, SHORTS], totalElements: 2 }),
    'GET /api/me/wishlist': ok([]),
    'POST /api/me/interactions': created(null),
    [`DELETE /api/me/wishlist/${SHORTS.id}`]: noContent(),
    ...overrides,
  });
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

function calls(fetch, method, path) {
  return fetch.mock.calls.filter(([url, options = {}]) =>
    url.split('?')[0] === path && (options.method ?? 'GET') === method);
}

async function card(name) {
  const heading = await screen.findByRole('heading', { level: 3, name });
  return within(heading.closest('article'));
}

describe('Interactions on product cards', () => {
  it('records a like and then shows it as done, not as a toggle', async () => {
    // There is no DELETE for a like in the API, so the control must not
    // offer to undo one.
    signIn({ token: 't', role: 'CUSTOMER' });
    const fetch = serve();

    render(<App />);
    const top = await card('Top');
    await userEvent.click(top.getByRole('button', { name: /^like/i }));

    expect(JSON.parse(calls(fetch, 'POST', '/api/me/interactions')[0][1].body))
      .toEqual({ productId: TOP.id, kind: 'LIKE' });
    const done = await top.findByRole('button', { name: /liked/i });
    expect(done).toBeDisabled();
  });

  it('adds to the wishlist with POST and removes with DELETE', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const fetch = serve();

    render(<App />);
    const shorts = await card('Shorts');
    await userEvent.click(shorts.getByRole('button', { name: /add to wishlist/i }));

    expect(JSON.parse(calls(fetch, 'POST', '/api/me/interactions')[0][1].body))
      .toEqual({ productId: SHORTS.id, kind: 'WISHLIST' });
    const remove = await shorts.findByRole('button', { name: /remove from wishlist/i });
    expect(remove).toHaveAttribute('aria-pressed', 'true');

    await userEvent.click(remove);

    expect(calls(fetch, 'DELETE', `/api/me/wishlist/${SHORTS.id}`)).toHaveLength(1);
    expect(await shorts.findByRole('button', { name: /add to wishlist/i }))
      .toHaveAttribute('aria-pressed', 'false');
  });

  it('fetches the wishlist once after sign-in, and every view shares it', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const fetch = serve({ 'GET /api/me/wishlist': ok([SHORTS]) });

    render(<App />);
    expect(await (await card('Shorts')).findByRole('button', { name: /remove from wishlist/i }))
      .toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /^catalogue$/i }));
    expect(await (await card('Shorts')).findByRole('button', { name: /remove from wishlist/i }))
      .toBeInTheDocument();
    expect((await card('Top')).getByRole('button', { name: /add to wishlist/i })).toBeInTheDocument();

    expect(calls(fetch, 'GET', '/api/me/wishlist')).toHaveLength(1);
  });

  it('shows the wishlist in a view of its own, and removing there takes the card away', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    serve({ 'GET /api/me/wishlist': ok([SHORTS]) });

    render(<App />);
    await userEvent.click(await screen.findByRole('button', { name: /^wishlist$/i }));

    const shorts = await card('Shorts');
    expect(screen.queryByRole('heading', { level: 3, name: 'Top' })).not.toBeInTheDocument();
    await userEvent.click(shorts.getByRole('button', { name: /remove from wishlist/i }));

    expect(await screen.findByText(/wishlist is empty/i)).toBeInTheDocument();
  });

  it('a wishlisted product appears in the wishlist view without fetching again', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const fetch = serve();

    render(<App />);
    await userEvent.click((await card('Top')).getByRole('button', { name: /add to wishlist/i }));
    await userEvent.click(screen.getByRole('button', { name: /^wishlist$/i }));

    expect(await screen.findByRole('heading', { level: 3, name: 'Top' })).toBeInTheDocument();
    expect(calls(fetch, 'GET', '/api/me/wishlist')).toHaveLength(1);
  });

  it('says so when an interaction is refused, and leaves the control as it was', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    serve({ 'POST /api/me/interactions': { ok: false, status: 404, text: async () => '' } });

    render(<App />);
    const top = await card('Top');
    await userEvent.click(top.getByRole('button', { name: /^like/i }));

    expect(await top.findByRole('alert')).toBeInTheDocument();
    expect(top.getByRole('button', { name: /^like/i })).toBeEnabled();
  });
});
