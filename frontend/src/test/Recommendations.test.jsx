import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import Recommendations from '../views/Recommendations.jsx';
import { activity, ok, product } from './http.js';
import { signIn } from '../session.js';

function respond(body) {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok({
    products: [product('0000000025', 'Top'), product('0000000024', 'Shorts')],
    sourcesUsed: ['POPULARITY'],
    sourcesEmpty: [],
    degraded: false,
    reason: null,
    ...body,
  })));
}

describe('Recommendations', () => {
  it('renders the recommended products in the order the API returned them', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    respond({});

    render(<Recommendations activity={activity()} />);

    const names = await screen.findAllByRole('heading', { level: 3 });
    expect(names.map((node) => node.textContent)).toEqual(['Top', 'Shorts']);
  });

  it('says the result is degraded, and which sources were empty', async () => {
    // orchestrator.md section 5.2: silent degradation is a defect. A cold-start
    // account getting popularity alone is the normal state of a fresh sign-up,
    // and the view has to be able to say so rather than look broken.
    signIn({ token: 't', role: 'CUSTOMER' });
    respond({
      sourcesUsed: ['POPULARITY'],
      sourcesEmpty: ['VISUAL', 'BPR'],
      degraded: true,
      reason: 'SOURCE_EMPTY',
    });

    render(<Recommendations activity={activity()} />);

    const notice = await screen.findByRole('status');
    expect(notice).toHaveTextContent(/VISUAL/);
    expect(notice).toHaveTextContent(/BPR/);
  });

  it('shows no policy attribution to a customer', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    respond({});

    render(<Recommendations activity={activity()} />);
    await screen.findAllByRole('heading', { level: 3 });

    expect(screen.queryByTestId('attribution')).not.toBeInTheDocument();
  });

  it('shows an admin which policies shaped the order', async () => {
    signIn({ token: 't', role: 'ADMIN' });
    respond({
      applications: [
        { productId: '0000000025', policyId: 'no-upper-body', effect: 'EXCLUDED', value: null },
      ],
    });

    render(<Recommendations activity={activity()} />);

    expect(await screen.findByTestId('attribution')).toHaveTextContent('no-upper-body');
  });
});
