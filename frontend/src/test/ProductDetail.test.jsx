import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import App from '../App.jsx';
import { created, fail, ok, product, routes } from './http.js';
import { signIn } from '../session.js';

const SHORTS = { ...product('0000000024', 'Shorts', 'Garment Lower body'), department: 'Denim', productType: 'Shorts' };

function serve(overrides = {}) {
  const fetch = routes({
    'GET /api/recommendations': ok({
      products: [SHORTS], sourcesUsed: ['POPULARITY'], sourcesEmpty: [], degraded: false, reason: null,
    }),
    'GET /api/me/wishlist': ok([]),
    'POST /api/me/interactions': created(null),
    [`GET /api/products/${SHORTS.id}`]: ok(SHORTS),
    ...overrides,
  });
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

function views(fetch) {
  return fetch.mock.calls
    .filter(([url, options = {}]) => url === '/api/me/interactions' && options.method === 'POST')
    .map(([, options]) => JSON.parse(options.body))
    .filter((body) => body.kind === 'VIEW');
}

describe('Product detail', () => {
  it('opens from a card, shows the product, and records a view', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const fetch = serve();

    render(<App />);
    await userEvent.click(await screen.findByRole('button', { name: /details of shorts/i }));

    expect(await screen.findByRole('heading', { level: 2, name: 'Shorts' })).toBeInTheDocument();
    expect(screen.getByText(/denim/i)).toBeInTheDocument();
    expect(views(fetch)).toEqual([{ productId: SHORTS.id, kind: 'VIEW' }]);
  });

  it('records a view every time it is opened', async () => {
    // The author's decision: a VIEW per open, which is what a view is.
    signIn({ token: 't', role: 'CUSTOMER' });
    const fetch = serve();

    render(<App />);
    await userEvent.click(await screen.findByRole('button', { name: /details of shorts/i }));
    await userEvent.click(await screen.findByRole('button', { name: /back/i }));
    await userEvent.click(await screen.findByRole('button', { name: /details of shorts/i }));
    await screen.findByRole('heading', { level: 2, name: 'Shorts' });

    expect(views(fetch)).toHaveLength(2);
  });

  it('goes back to the view it was opened from', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    serve();

    render(<App />);
    await userEvent.click(await screen.findByRole('button', { name: /details of shorts/i }));
    await userEvent.click(await screen.findByRole('button', { name: /back/i }));

    expect(await screen.findByRole('button', { name: /details of shorts/i })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { level: 2, name: 'Shorts' })).not.toBeInTheDocument();
  });

  it('carries the like and wishlist controls', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    serve();

    render(<App />);
    await userEvent.click(await screen.findByRole('button', { name: /details of shorts/i }));
    await screen.findByRole('heading', { level: 2, name: 'Shorts' });

    expect(screen.getByRole('button', { name: /^like/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /add to wishlist/i })).toBeInTheDocument();
  });

  it('says so when the product cannot be loaded', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    serve({ [`GET /api/products/${SHORTS.id}`]: fail(404) });

    render(<App />);
    await userEvent.click(await screen.findByRole('button', { name: /details of shorts/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/could not be loaded/i);
  });
});
