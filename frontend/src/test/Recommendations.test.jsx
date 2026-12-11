import { describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Recommendations from '../views/Recommendations.jsx';
import { activity, deferred, fail, ok, product } from './http.js';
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

  // ------------------------------------------- updating after an action
  //
  // The author's decision (increment 9): after a like or a wishlist change
  // on this tab, the list is fetched again. The backend rebuilds the profile
  // in the same transaction as the interaction, so the next request already
  // reflects it.

  function listing(...names) {
    return ok({
      products: names.map((name, index) => product(String(index + 1).padStart(10, '0'), name)),
      sourcesUsed: ['POPULARITY', 'VISUAL'], sourcesEmpty: [], degraded: false, reason: null,
    });
  }

  /** Answers recommendation requests in turn; anything else (images) gets an empty body. */
  function serve(...answers) {
    let call = 0;
    const fetch = vi.fn(async (url) => {
      if (!url.startsWith('/api/recommendations')) return ok({});
      const answer = answers[Math.min(call++, answers.length - 1)];
      return typeof answer === 'function' ? answer() : answer;
    });
    vi.stubGlobal('fetch', fetch);
    return () => fetch.mock.calls.filter(([url]) => url.startsWith('/api/recommendations')).length;
  }

  const names = () => screen.getAllByRole('heading', { level: 3 }).map((node) => node.textContent);

  it('fetches the list again after a like, and shows the new order', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const requests = serve(listing('Top', 'Shorts'), listing('Shorts', 'Dress'));

    render(<Recommendations activity={activity()} />);
    await screen.findByText('Top');
    await userEvent.click(screen.getAllByRole('button', { name: 'Like' })[0]);

    expect(await screen.findByText('Dress')).toBeInTheDocument();
    expect(names()).toEqual(['Shorts', 'Dress']);
    expect(requests()).toBe(2);
  });

  it('fetches the list again after a wishlist change', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const requests = serve(listing('Top', 'Shorts'), listing('Dress', 'Top'));

    render(<Recommendations activity={activity()} />);
    await screen.findByText('Top');
    await userEvent.click(screen.getAllByRole('button', { name: /add to wishlist/i })[0]);

    expect(await screen.findByText('Dress')).toBeInTheDocument();
    expect(requests()).toBe(2);
  });

  it('keeps showing the current list while the new one loads', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const later = deferred();
    serve(listing('Top', 'Shorts'), later.answer);

    render(<Recommendations activity={activity()} />);
    await screen.findByText('Top');
    await userEvent.click(screen.getAllByRole('button', { name: 'Like' })[0]);

    expect(names()).toEqual(['Top', 'Shorts']);
    later.resolve(listing('Dress'));
    expect(await screen.findByText('Dress')).toBeInTheDocument();
  });

  it('keeps the current list when the update fails, and says it could not be updated', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    serve(listing('Top', 'Shorts'), fail(500));

    render(<Recommendations activity={activity()} />);
    await screen.findByText('Top');
    await userEvent.click(screen.getAllByRole('button', { name: 'Like' })[0]);

    expect(await screen.findByRole('status')).toHaveTextContent(/could not be updated/i);
    expect(names()).toEqual(['Top', 'Shorts']);
  });

  it('does not fetch again when the like itself was refused', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    const requests = serve(listing('Top', 'Shorts'), listing('Dress'));
    const refusing = activity({ like: vi.fn().mockRejectedValue(new Error('refused')) });

    render(<Recommendations activity={refusing} />);
    await screen.findByText('Top');
    await userEvent.click(screen.getAllByRole('button', { name: 'Like' })[0]);

    expect(await screen.findByRole('alert')).toHaveTextContent(/could not be saved/i);
    await waitFor(() => expect(requests()).toBe(1));
    expect(screen.queryByText('Dress')).not.toBeInTheDocument();
  });
});
