import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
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
});
