import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Policies from '../views/Policies.jsx';
import { deferred, fail, inTurn, ok, policy, routes } from './http.js';
import { signIn } from '../session.js';

describe('Policies', () => {
  it('lists every policy with its current state', async () => {
    signIn({ token: 't', role: 'ADMIN' });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok([
      policy({ id: 'summer-dresses', enabled: false }),
      policy({ id: 'hide-socks', enabled: true, version: 3 }),
    ])));

    render(<Policies />);

    expect(await screen.findByText('summer-dresses')).toBeInTheDocument();
    expect(screen.getByText('hide-socks')).toBeInTheDocument();
    expect(screen.getByLabelText(/enable summer-dresses/i)).not.toBeChecked();
    expect(screen.getByLabelText(/enable hide-socks/i)).toBeChecked();
  });

  it('toggling sends the flipped value with the version it is looking at', async () => {
    // The version is what stops two administrators on the same list from
    // overwriting each other. If the view ever sent a stale one the backend
    // answers 409, so sending the one from the row that was clicked is the
    // whole contract.
    signIn({ token: 't', role: 'ADMIN' });
    const fetch = vi.fn()
      .mockResolvedValueOnce(ok([policy({ enabled: false, version: 2 })]))
      .mockResolvedValueOnce(ok(policy({ enabled: true, version: 3 })));
    vi.stubGlobal('fetch', fetch);

    render(<Policies />);
    await userEvent.click(await screen.findByLabelText(/enable summer-dresses/i));

    expect(fetch).toHaveBeenLastCalledWith(
      '/api/admin/policies/summer-dresses/enabled',
      expect.objectContaining({
        method: 'PATCH',
        body: JSON.stringify({ enabled: true, version: 2 }),
      }),
    );
    expect(await screen.findByLabelText(/enable summer-dresses/i)).toBeChecked();
  });

  it('shows a policy that cannot be used, with its violations', async () => {
    // policy-engine.md: a policy stored broken is listed with its reasons
    // rather than dropped, because an administrator has to see it to fix it.
    // A view that filtered it out would undo that decision.
    signIn({ token: 't', role: 'ADMIN' });
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(ok([
      policy({
        usable: false,
        violations: [{ path: 'then.value', code: 'magnitude_out_of_range', message: 'needs a magnitude greater than 0' }],
      }),
    ])));

    render(<Policies />);

    expect(await screen.findByText('summer-dresses')).toBeInTheDocument();
    expect(screen.getByText(/magnitude/i)).toBeInTheDocument();
  });

  it('tells the administrator to reload when the policy changed underneath them', async () => {
    signIn({ token: 't', role: 'ADMIN' });
    const fetch = vi.fn()
      .mockResolvedValueOnce(ok([policy({ enabled: false, version: 0 })]))
      .mockResolvedValueOnce(fail(409));
    vi.stubGlobal('fetch', fetch);

    render(<Policies />);
    await userEvent.click(await screen.findByLabelText(/enable summer-dresses/i));

    expect(await screen.findByRole('alert')).toHaveTextContent(/reload|changed|someone else/i);
    expect(screen.getByLabelText(/enable summer-dresses/i)).not.toBeChecked();
  });

  it('disables a policy\'s toggle while the change is in flight', async () => {
    signIn({ token: 't', role: 'ADMIN' });
    const patch = deferred();
    vi.stubGlobal('fetch', routes({
      'GET /api/admin/policies': ok([policy({ enabled: false, version: 0 })]),
      'PATCH /api/admin/policies/summer-dresses/enabled': patch.answer,
    }));

    render(<Policies />);
    await userEvent.click(await screen.findByLabelText(/enable summer-dresses/i));

    expect(screen.getByLabelText(/enable summer-dresses/i)).toBeDisabled();
    patch.resolve(ok(policy({ enabled: true, version: 1 })));
    expect(await screen.findByLabelText(/enable summer-dresses/i)).toBeEnabled();
  });

  it('after a conflict, offers a reload that fetches the policies again', async () => {
    signIn({ token: 't', role: 'ADMIN' });
    const fetch = routes({
      'GET /api/admin/policies': inTurn(
        ok([policy({ enabled: false, version: 0 })]),
        ok([policy({ enabled: true, version: 1 })]),
      ),
      'PATCH /api/admin/policies/summer-dresses/enabled': fail(409, {
        error: 'version_conflict', message: 'policy summer-dresses is at version 1, not 0',
      }),
    });
    vi.stubGlobal('fetch', fetch);

    render(<Policies />);
    await userEvent.click(await screen.findByLabelText(/enable summer-dresses/i));
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('policy summer-dresses is at version 1, not 0');
    await userEvent.click(within(alert).getByRole('button', { name: /reload/i }));

    expect(await screen.findByLabelText(/enable summer-dresses/i)).toBeChecked();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });
});
