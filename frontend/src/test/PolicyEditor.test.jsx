import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Policies from '../views/Policies.jsx';
import { created, deferred, fail, inTurn, ok, policy, routes, sent } from './http.js';
import { signIn } from '../session.js';

const RULE = {
  when: { all: [{ field: 'product.product_group', op: 'EQ', value: 'Dresses' }] },
  then: { action: 'BOOST', value: 0.2 },
};

function serve(overrides = {}) {
  signIn({ token: 't', role: 'ADMIN' });
  const fetch = routes({
    'GET /api/admin/policies': ok([policy()]),
    ...overrides,
  });
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

// fireEvent-free typing of JSON: userEvent treats { and [ as key descriptors.
async function typeJson(field, value) {
  await userEvent.clear(field);
  await userEvent.click(field);
  await userEvent.paste(JSON.stringify(value));
}

describe('Policy create and edit', () => {
  it('creates a policy from the form, sending the definition as parsed JSON', async () => {
    const fetch = serve({
      'POST /api/admin/policies': created(policy({ id: 'no-socks', name: 'no socks', type: 'HARD' })),
    });

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /new policy/i }));
    await userEvent.type(screen.getByLabelText(/^id$/i), 'no-socks');
    await userEvent.type(screen.getByLabelText(/^name$/i), 'no socks');
    await userEvent.selectOptions(screen.getByLabelText(/scope/i), 'CANDIDATE');
    await userEvent.selectOptions(screen.getByLabelText(/^type$/i), 'HARD');
    await userEvent.clear(screen.getByLabelText(/priority/i));
    await userEvent.type(screen.getByLabelText(/priority/i), '10');
    await typeJson(screen.getByLabelText(/definition/i), RULE);
    await userEvent.click(screen.getByRole('button', { name: /^save/i }));

    expect(sent(fetch, 'POST', '/api/admin/policies')).toEqual([{
      id: 'no-socks', name: 'no socks', scope: 'CANDIDATE', type: 'HARD',
      priority: 10, enabled: false, definition: RULE,
    }]);
    expect(await screen.findByText('no-socks', { selector: 'code' })).toBeInTheDocument();
  });

  it('shows the validator\'s violations and keeps the form open', async () => {
    // The backend's validator is the only judge of a rule; the screen shows
    // its answer rather than holding a second copy of the schema.
    serve({
      'POST /api/admin/policies': fail(400, {
        error: 'policy_rejected',
        violations: [{ path: 'when.all[0].field', code: 'definition.unknownField', message: 'unknown field product.margin' }],
      }),
    });

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /new policy/i }));
    await userEvent.type(screen.getByLabelText(/^id$/i), 'bad');
    await userEvent.type(screen.getByLabelText(/^name$/i), 'bad');
    await typeJson(screen.getByLabelText(/definition/i), RULE);
    await userEvent.click(screen.getByRole('button', { name: /^save/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('when.all[0].field: unknown field product.margin');
    expect(screen.getByLabelText(/definition/i)).toBeInTheDocument();
  });

  it('refuses text that is not JSON without sending anything', async () => {
    const fetch = serve();

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /new policy/i }));
    await userEvent.type(screen.getByLabelText(/^id$/i), 'x');
    await userEvent.type(screen.getByLabelText(/^name$/i), 'x');
    await userEvent.click(screen.getByLabelText(/definition/i));
    await userEvent.paste('when: everything');
    await userEvent.click(screen.getByRole('button', { name: /^save/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/not valid JSON/i);
    expect(sent(fetch, 'POST', '/api/admin/policies')).toHaveLength(0);
  });

  it('edits a policy starting from its stored definition, with its version', async () => {
    const fetch = serve({
      'GET /api/admin/policies/summer-dresses': ok({ ...policy({ version: 3 }), definition: RULE }),
      'PUT /api/admin/policies/summer-dresses': ok(policy({ version: 4, priority: 50 })),
    });

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /edit summer-dresses/i }));

    const definition = await screen.findByLabelText(/definition/i);
    expect(JSON.parse(definition.value)).toEqual(RULE);
    expect(screen.queryByLabelText(/^id$/i)).not.toBeInTheDocument();
    await userEvent.clear(screen.getByLabelText(/priority/i));
    await userEvent.type(screen.getByLabelText(/priority/i), '50');
    await userEvent.click(screen.getByRole('button', { name: /^save/i }));

    expect(sent(fetch, 'PUT', '/api/admin/policies/summer-dresses')).toEqual([{
      name: 'summer dresses', scope: 'CANDIDATE', type: 'SOFT',
      priority: 50, enabled: false, version: 3, definition: RULE,
    }]);
    expect(await screen.findByText('50')).toBeInTheDocument();
  });

  it('says to reload when the policy changed while it was being edited', async () => {
    serve({
      'GET /api/admin/policies/summer-dresses': ok({ ...policy({ version: 3 }), definition: RULE }),
      'PUT /api/admin/policies/summer-dresses': fail(409, { error: 'version_conflict' }),
    });

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /edit summer-dresses/i }));
    await screen.findByLabelText(/definition/i);
    await userEvent.click(screen.getByRole('button', { name: /^save/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/reload/i);
  });

  it('can be cancelled without sending anything', async () => {
    const fetch = serve();

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /new policy/i }));
    await userEvent.click(screen.getByRole('button', { name: /cancel/i }));

    expect(screen.queryByLabelText(/definition/i)).not.toBeInTheDocument();
    expect(sent(fetch, 'POST', '/api/admin/policies')).toHaveLength(0);
  });

  // ---- the backend's own words (defects 43, 46, 47)

  it('sends a blank priority as no value, not as zero', async () => {
    // Defect 43: Number('') is 0, and priority 0 runs ahead of every policy.
    // The view invents no default; the backend rejects the missing value.
    const fetch = serve({
      'POST /api/admin/policies': fail(400, {
        error: 'validation_failed', message: 'The request contains invalid values',
        details: { priority: 'must not be null' },
      }),
    });

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /new policy/i }));
    await userEvent.type(screen.getByLabelText(/^id$/i), 'x');
    await userEvent.type(screen.getByLabelText(/^name$/i), 'x');
    await userEvent.clear(screen.getByLabelText(/priority/i));
    await typeJson(screen.getByLabelText(/definition/i), RULE);
    await userEvent.click(screen.getByRole('button', { name: /^save/i }));

    expect(sent(fetch, 'POST', '/api/admin/policies')[0].priority).toBeNull();
    expect(await screen.findByRole('alert')).toHaveTextContent('priority: must not be null');
  });

  it('shows each violation\'s code as well as its path and message', async () => {
    serve({
      'POST /api/admin/policies': fail(400, {
        error: 'policy_rejected',
        violations: [{ path: 'then.value', code: 'definition.outOfRange', message: 'must be between -1 and 1' }],
      }),
    });

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /new policy/i }));
    await userEvent.type(screen.getByLabelText(/^id$/i), 'x');
    await userEvent.type(screen.getByLabelText(/^name$/i), 'x');
    await typeJson(screen.getByLabelText(/definition/i), RULE);
    await userEvent.click(screen.getByRole('button', { name: /^save/i }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('then.value: must be between -1 and 1');
    expect(alert).toHaveTextContent('definition.outOfRange');
  });

  it('disables Save while the save is in flight', async () => {
    const post = deferred();
    serve({ 'POST /api/admin/policies': post.answer });

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /new policy/i }));
    await userEvent.type(screen.getByLabelText(/^id$/i), 'x');
    await userEvent.type(screen.getByLabelText(/^name$/i), 'x');
    await typeJson(screen.getByLabelText(/definition/i), RULE);
    await userEvent.click(screen.getByRole('button', { name: /^save/i }));

    expect(screen.getByRole('button', { name: /^save/i })).toBeDisabled();
    post.resolve(fail(500));
    expect(await screen.findByRole('button', { name: /^save/i })).toBeEnabled();
  });

  it('on a conflict, shows the backend\'s message and reloads the stored policy on request', async () => {
    const fetch = serve({
      'GET /api/admin/policies/summer-dresses': inTurn(
        ok({ ...policy({ version: 3 }), definition: RULE }),
        ok({ ...policy({ version: 4, priority: 70 }), definition: RULE }),
      ),
      'PUT /api/admin/policies/summer-dresses': fail(409, {
        error: 'version_conflict', message: 'policy summer-dresses is at version 4, not 3',
      }),
    });

    render(<Policies />);
    await userEvent.click(await screen.findByRole('button', { name: /edit summer-dresses/i }));
    await screen.findByLabelText(/definition/i);
    await userEvent.click(screen.getByRole('button', { name: /^save/i }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('policy summer-dresses is at version 4, not 3');
    await userEvent.click(within(alert).getByRole('button', { name: /reload/i }));

    expect(await screen.findByDisplayValue('70')).toBeInTheDocument();
    expect(sent(fetch, 'GET', '/api/admin/policies/summer-dresses')).toHaveLength(2);
  });
});
