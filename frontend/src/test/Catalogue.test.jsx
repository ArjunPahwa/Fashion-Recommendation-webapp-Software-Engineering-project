import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Catalogue from '../views/Catalogue.jsx';
import { activity, ok, product } from './http.js';
import { signIn } from '../session.js';

describe('Catalogue', () => {
  it('renders a page of products', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok({
      content: [product('0000000001', 'Top'), product('0000000002', 'Shorts')],
      totalElements: 2,
      number: 0,
      totalPages: 1,
    })));

    render(<Catalogue activity={activity()} />);

    expect(await screen.findByText('Top')).toBeInTheDocument();
    expect(screen.getByText('Shorts')).toBeInTheDocument();
  });

  it('says so when the catalogue is empty instead of rendering nothing', async () => {
    // An empty grid and a failed request look identical on screen. Saying
    // which one it is costs one line and saves the demonstration.
    signIn({ token: 't', role: 'CUSTOMER' });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok({
      content: [], totalElements: 0, number: 0, totalPages: 0,
    })));

    render(<Catalogue activity={activity()} />);

    expect(await screen.findByRole('status')).toHaveTextContent(/no products|empty/i);
  });

  it('filters by what the customer shops for, asking the API rather than filtering the page', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const fetch = vi.fn().mockImplementation(async (url) => ok({
      content: [product(url.includes('indexGroup=Menswear') ? '0000000009' : '0000000001',
        url.includes('indexGroup=Menswear') ? 'Shirt' : 'Top')],
      totalElements: 1, number: 0, totalPages: 1,
    }));
    vi.stubGlobal('fetch', fetch);

    render(<Catalogue activity={activity()} />);
    expect(await screen.findByText('Top')).toBeInTheDocument();
    await userEvent.selectOptions(screen.getByLabelText(/shopping for/i), 'Menswear');

    expect(await screen.findByText('Shirt')).toBeInTheDocument();
    const listings = fetch.mock.calls.map(([url]) => url).filter((url) => url.startsWith('/api/products?'));
    expect(listings.at(-1)).toContain('indexGroup=Menswear');
  });

  it('shows the whole catalogue when no index group is chosen', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const fetch = vi.fn().mockResolvedValue(ok({
      content: [product('0000000001', 'Top')], totalElements: 1, number: 0, totalPages: 1,
    }));
    vi.stubGlobal('fetch', fetch);

    render(<Catalogue activity={activity()} />);

    expect(await screen.findByText('Top')).toBeInTheDocument();
    const listings = fetch.mock.calls.map(([url]) => url).filter((url) => url.startsWith('/api/products?'));
    expect(listings).toHaveLength(1);
    expect(listings[0]).not.toContain('indexGroup');
  });
});
