import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Jobs from '../views/Jobs.jsx';
import { deferred, fail, inTurn, job, ok, routes, run, sent } from './http.js';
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
      'POST /api/admin/customers/import': fail(409, {
        error: 'import_already_running', message: 'an import is already running',
      }),
    });

    render(<Jobs />);
    await userEvent.click(await screen.findByRole('button', { name: /import customers/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/already running/i);
  });

  // ---- the backend's own words (defects 45 to 48)

  it('keeps an unsaved schedule when Enabled is ticked', async () => {
    // Defect 45: the toggle saves only enabled, so the typed schedule is
    // still the administrator's, not the server's.
    serve({
      'PUT /api/admin/jobs/PROFILE_RECONCILIATION': ok({ ...RECONCILE, enabled: false, version: 5 }),
    });

    render(<Jobs />);
    const reconcile = await row('PROFILE_RECONCILIATION');
    await userEvent.clear(reconcile.getByLabelText(/schedule/i));
    await userEvent.type(reconcile.getByLabelText(/schedule/i), '0 30 2 * * *');
    await userEvent.click(reconcile.getByRole('checkbox', { name: /enable/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/saved/i);
    expect(reconcile.getByLabelText(/schedule/i)).toHaveValue('0 30 2 * * *');
  });

  it('disables a row\'s controls while its change is in flight', async () => {
    // Defect 46: a second click would send the same version and come back
    // as a conflict the administrator caused.
    const put = deferred();
    serve({ 'PUT /api/admin/jobs/CATALOGUE_IMPORT': put.answer });

    render(<Jobs />);
    const catalogue = await row('CATALOGUE_IMPORT');
    await userEvent.click(catalogue.getByRole('checkbox', { name: /enable/i }));

    expect(catalogue.getByRole('checkbox', { name: /enable/i })).toBeDisabled();
    expect(catalogue.getByRole('button', { name: /run now/i })).toBeDisabled();
    expect(catalogue.getByRole('button', { name: /save schedule/i })).toBeDisabled();

    put.resolve(ok({ ...IMPORT, enabled: true, version: 1 }));
    expect(await catalogue.findByRole('checkbox', { name: /enable/i })).toBeEnabled();
  });

  it('disables Run now while the trigger is in flight', async () => {
    const post = deferred();
    serve({ 'POST /api/admin/jobs/PROFILE_RECONCILIATION/runs': post.answer });

    render(<Jobs />);
    const reconcile = await row('PROFILE_RECONCILIATION');
    await userEvent.click(reconcile.getByRole('button', { name: /run now/i }));

    expect(reconcile.getByRole('button', { name: /run now/i })).toBeDisabled();
    post.resolve({ ok: true, status: 202, text: async () => JSON.stringify(run({ status: 'PENDING' })) });
    expect(await reconcile.findByRole('button', { name: /run now/i })).toBeEnabled();
  });

  it('shows the backend\'s conflict message and offers a reload that fetches the jobs again', async () => {
    const fetch = serve({
      'GET /api/admin/jobs': inTurn(ok([IMPORT, RECONCILE]), ok([{ ...IMPORT, enabled: true, version: 7 }, RECONCILE])),
      'PUT /api/admin/jobs/CATALOGUE_IMPORT': fail(409, {
        error: 'version_conflict', message: 'job CATALOGUE_IMPORT is at version 7, not 0',
      }),
    });

    render(<Jobs />);
    await userEvent.click((await row('CATALOGUE_IMPORT')).getByRole('checkbox', { name: /enable/i }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('job CATALOGUE_IMPORT is at version 7, not 0');
    await userEvent.click(within(alert).getByRole('button', { name: /reload/i }));

    expect(sent(fetch, 'GET', '/api/admin/jobs')).toHaveLength(2);
    expect(await (await row('CATALOGUE_IMPORT')).findByRole('checkbox', { name: /enable/i })).toBeChecked();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('names the field the backend rejected', async () => {
    serve({
      'PUT /api/admin/jobs/PROFILE_RECONCILIATION': fail(400, {
        error: 'job_definition_rejected',
        message: 'the job definition is not valid',
        details: { cronExpression: 'not a valid cron expression: every night' },
      }),
    });

    render(<Jobs />);
    await userEvent.click((await row('PROFILE_RECONCILIATION')).getByRole('button', { name: /save schedule/i }));

    expect(await screen.findByRole('alert'))
      .toHaveTextContent('cronExpression: not a valid cron expression: every night');
  });

  it('shows the backend\'s message when an import fails', async () => {
    // The message names the missing fixture: the one actionable thing.
    serve({
      'POST /api/admin/catalog/import': fail(500, {
        error: 'catalog_import_failed', message: 'products.csv not found under /data/catalog',
      }),
    });

    render(<Jobs />);
    await userEvent.click(await screen.findByRole('button', { name: /import catalogue/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('products.csv not found under /data/catalog');
  });

  it('reports the interactions a customer import skipped', async () => {
    // Defect 48: the one count in the summary that reports lost data.
    serve({
      'POST /api/admin/customers/import': ok({
        customersWritten: 2000, interactionsWritten: 53497, profilesWritten: 2000,
        interactionsSkipped: 12, bprCandidatesWritten: 20000,
      }),
    });

    render(<Jobs />);
    await userEvent.click(await screen.findByRole('button', { name: /import customers/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/12 interactions skipped/);
  });
});
