import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Jobs from '../views/Jobs.jsx';
import { fail, job, ok, routes, run, sent } from './http.js';
import { signIn } from '../session.js';

const IMPORT = job({ name: 'CATALOGUE_IMPORT', cronExpression: null, enabled: false, version: 0 });
const RECONCILE = job();

function serve(overrides = {}) {
  signIn({ token: 't', role: 'ADMIN' });
  const fetch = routes({
    'GET /api/admin/jobs': ok([IMPORT, RECONCILE]),
    ...overrides,
  });
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

async function row(name) {
  const cell = await screen.findByText(name, { selector: 'code' });
  return within(cell.closest('tr'));
}

describe('Jobs', () => {
  it('lists every job with its schedule and whether it is enabled', async () => {
    serve();

    render(<Jobs />);

    const reconcile = await row('PROFILE_RECONCILIATION');
    expect(reconcile.getByLabelText(/schedule/i)).toHaveValue('0 0 3 * * *');
    expect(reconcile.getByRole('checkbox', { name: /enable/i })).toBeChecked();
    expect((await row('CATALOGUE_IMPORT')).getByRole('checkbox', { name: /enable/i })).not.toBeChecked();
  });

  it('enabling sends the whole definition back with the flipped value and its version', async () => {
    // PUT replaces the definition, so everything not being changed is sent
    // back as it was, with the version the row was read at.
    const fetch = serve({
      'PUT /api/admin/jobs/CATALOGUE_IMPORT': ok({ ...IMPORT, enabled: true, version: 1 }),
    });

    render(<Jobs />);
    await userEvent.click((await row('CATALOGUE_IMPORT')).getByRole('checkbox', { name: /enable/i }));

    expect(sent(fetch, 'PUT', '/api/admin/jobs/CATALOGUE_IMPORT')).toEqual([{
      cronExpression: null, enabled: true, dependsOn: null,
      maxAttempts: 3, backoffSeconds: 60, maxDurationMs: 60000, version: 0,
    }]);
    expect(await (await row('CATALOGUE_IMPORT')).findByRole('checkbox', { name: /enable/i })).toBeChecked();
  });

  it('saves a schedule, sending a blank one as null', async () => {
    const fetch = serve({
      'PUT /api/admin/jobs/PROFILE_RECONCILIATION': ok({ ...RECONCILE, cronExpression: null, version: 5 }),
    });

    render(<Jobs />);
    const reconcile = await row('PROFILE_RECONCILIATION');
    await userEvent.clear(reconcile.getByLabelText(/schedule/i));
    await userEvent.click(reconcile.getByRole('button', { name: /save schedule/i }));

    expect(sent(fetch, 'PUT', '/api/admin/jobs/PROFILE_RECONCILIATION')[0])
      .toMatchObject({ cronExpression: null, enabled: true, version: 4 });
  });

  it('shows why the backend rejected a schedule', async () => {
    serve({
      'PUT /api/admin/jobs/PROFILE_RECONCILIATION': fail(400, {
        error: 'job_definition_rejected',
        details: { cronExpression: 'not a valid cron expression: every night' },
      }),
    });

    render(<Jobs />);
    const reconcile = await row('PROFILE_RECONCILIATION');
    await userEvent.clear(reconcile.getByLabelText(/schedule/i));
    await userEvent.type(reconcile.getByLabelText(/schedule/i), 'every night');
    await userEvent.click(reconcile.getByRole('button', { name: /save schedule/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/not a valid cron expression/);
  });

  it('says to reload when the job changed underneath', async () => {
    serve({ 'PUT /api/admin/jobs/CATALOGUE_IMPORT': fail(409, { error: 'version_conflict' }) });

    render(<Jobs />);
    await userEvent.click((await row('CATALOGUE_IMPORT')).getByRole('checkbox', { name: /enable/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/reload/i);
  });

  it('runs a job now and says it was queued', async () => {
    const fetch = serve({
      'POST /api/admin/jobs/PROFILE_RECONCILIATION/runs': {
        ok: true, status: 202, text: async () => JSON.stringify(run({ status: 'PENDING', startedAt: null, finishedAt: null })),
      },
    });

    render(<Jobs />);
    await userEvent.click((await row('PROFILE_RECONCILIATION')).getByRole('button', { name: /run now/i }));

    expect(sent(fetch, 'POST', '/api/admin/jobs/PROFILE_RECONCILIATION/runs')).toHaveLength(1);
    expect(await screen.findByRole('status')).toHaveTextContent(/PROFILE_RECONCILIATION.*PENDING/);
  });

  it('says why a run was not queued', async () => {
    // 409 carries the SKIPPED run, whose reason says why (scheduler.md 11.4).
    serve({
      'POST /api/admin/jobs/CATALOGUE_IMPORT/runs': fail(409, run({
        jobName: 'CATALOGUE_IMPORT', status: 'SKIPPED', reason: 'DISABLED', startedAt: null, finishedAt: null,
      })),
    });

    render(<Jobs />);
    await userEvent.click((await row('CATALOGUE_IMPORT')).getByRole('button', { name: /run now/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/DISABLED/);
  });

  it('shows a job\'s run history with status and timings', async () => {
    serve({
      'GET /api/admin/jobs/PROFILE_RECONCILIATION/runs': ok([
        run(),
        run({ id: 'r2', status: 'FAILED', attempt: 2, message: 'reconciled 1998 customers; 2 failed', itemsProcessed: null }),
      ]),
    });

    render(<Jobs />);
    await userEvent.click((await row('PROFILE_RECONCILIATION')).getByRole('button', { name: /history/i }));

    const history = await screen.findByRole('table', { name: /runs of PROFILE_RECONCILIATION/i });
    expect(history).toHaveTextContent('SUCCEEDED');
    expect(history).toHaveTextContent('1250 ms');
    expect(history).toHaveTextContent('2000');
    expect(history).toHaveTextContent('FAILED');
    expect(history).toHaveTextContent('2 failed');
  });

  it('imports the catalogue and reports what was written', async () => {
    serve({
      'POST /api/admin/catalog/import': ok({ productsRead: 4982, productsWritten: 4982, vectorsLoaded: 4982 }),
    });

    render(<Jobs />);
    await userEvent.click(await screen.findByRole('button', { name: /import catalogue/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/4982/);
  });

  it('imports customers and reports what was written', async () => {
    serve({
      'POST /api/admin/customers/import': ok({
        customersWritten: 2000, interactionsWritten: 53509, profilesWritten: 2000,
        interactionsSkipped: 0, bprCandidatesWritten: 20000,
      }),
    });

    render(<Jobs />);
    await userEvent.click(await screen.findByRole('button', { name: /import customers/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/2000 customers/);
  });

  it('says when an import is already running', async () => {
    // Defect 36: a second import of a type is refused with 409.
    serve({
      'POST /api/admin/customers/import': fail(409, { error: 'import_already_running' }),
    });

    render(<Jobs />);
    await userEvent.click(await screen.findByRole('button', { name: /import customers/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/already running/i);
  });
});
