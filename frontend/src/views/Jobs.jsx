import { useEffect, useState } from 'react';
import {
  ApiError, importCatalogue, importCustomers, jobRuns, jobs as loadJobs, problemsOf, triggerJob, updateJob,
} from '../api.js';

// PUT replaces a definition, so every field not being changed is sent back as
// it was read, with the version it was read at. The backend answers 409 if
// the job moved on since.
function definitionOf(row, changes) {
  return {
    cronExpression: row.cronExpression,
    enabled: row.enabled,
    dependsOn: row.dependsOn,
    maxAttempts: row.maxAttempts,
    backoffSeconds: row.backoffSeconds,
    maxDurationMs: row.maxDurationMs,
    version: row.version,
    ...changes,
  };
}

function when(instant) {
  return instant ? new Date(instant).toLocaleString() : '—';
}

function duration(run) {
  if (!run.startedAt || !run.finishedAt) {
    return '—';
  }
  return `${new Date(run.finishedAt) - new Date(run.startedAt)} ms`;
}

/**
 * The scheduler and the imports, for an administrator. Tables and buttons:
 * the scheduler.md and orchestrator.md rules all live in the backend, and
 * this screen only shows what it answers.
 */
export default function Jobs() {
  const [rows, setRows] = useState(null);
  const [schedules, setSchedules] = useState({});
  const [problem, setProblem] = useState(null);
  const [notice, setNotice] = useState(null);
  const [history, setHistory] = useState(null);
  const [busy, setBusy] = useState(false);
  // Jobs with a request in flight. Their controls are disabled, so a second
  // click cannot send the same version and come back as a conflict the
  // administrator caused (defect 46).
  const [pending, setPending] = useState(() => new Set());
  const [stale, setStale] = useState(false);

  function load() {
    let live = true;
    loadJobs()
      .then((result) => {
        if (!live) return;
        setRows(result);
        setSchedules(Object.fromEntries(result.map((row) => [row.name, row.cronExpression ?? ''])));
        setProblem(null);
        setStale(false);
      })
      .catch(() => { if (live) setProblem('The jobs could not be loaded.'); });
    return () => { live = false; };
  }

  useEffect(load, []);

  function say(message) {
    setProblem(null);
    setStale(false);
    setNotice(message);
  }

  function complain(message) {
    setNotice(null);
    setProblem(message);
  }

  async function whilePending(name, action) {
    setPending((current) => new Set(current).add(name));
    try {
      await action();
    } finally {
      setPending((current) => {
        const next = new Set(current);
        next.delete(name);
        return next;
      });
    }
  }

  function update(row, changes) {
    return whilePending(row.name, async () => {
      try {
        const saved = await updateJob(row.name, definitionOf(row, changes));
        setRows((current) => current.map((candidate) => (candidate.name === saved.name ? saved : candidate)));
        // Only a schedule change resets the schedule box. Ticking Enabled
        // must not throw away a schedule typed and not yet saved (defect 45).
        if ('cronExpression' in changes) {
          setSchedules((current) => ({ ...current, [saved.name]: saved.cronExpression ?? '' }));
        }
        say(`${saved.name} saved.`);
      } catch (error) {
        complain(problemsOf(error, `${row.name} could not be changed`).join(' '));
        // Not retried with the fresh version: the change was decided against
        // a definition that no longer exists. A reload lets the administrator
        // decide again.
        setStale(error instanceof ApiError && error.status === 409);
      }
    });
  }

  function runNow(row) {
    return whilePending(row.name, async () => {
      try {
        const queued = await triggerJob(row.name);
        say(`${row.name}: run queued (${queued.status}).`);
      } catch (error) {
        // 409 carries the SKIPPED run, whose reason says why nothing was queued.
        if (error instanceof ApiError && error.status === 409 && error.body?.reason) {
          complain(`${row.name} was not queued: ${error.body.reason}.`);
        } else {
          complain(problemsOf(error, `${row.name} could not be run`).join(' '));
        }
      }
    });
  }

  async function showHistory(row) {
    try {
      setHistory({ name: row.name, runs: await jobRuns(row.name) });
    } catch {
      complain(`The runs of ${row.name} could not be loaded.`);
    }
  }

  async function runImport(label, action, report) {
    setBusy(true);
    try {
      say(`${label} imported: ${report(await action())}.`);
    } catch (error) {
      // The backend's message: for a failed catalogue import it names the
      // missing file, and for a 409 it says an import is already running.
      complain(problemsOf(error, `The ${label.toLowerCase()} import failed`).join(' '));
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      {problem && (
        <p role="alert">
          {problem}
          {stale && (
            <>
              {' '}
              <button type="button" className="plain" onClick={load}>Reload</button>
            </>
          )}
        </p>
      )}
      {notice && <p role="status">{notice}</p>}

      <section className="admin-section">
        <h2>Imports</h2>
        <p className="meta">Rewrite the catalogue or the imported customers from the fixtures.</p>
        <button
          type="button"
          className="plain"
          disabled={busy}
          onClick={() => runImport('Catalogue', importCatalogue,
            (summary) => `${summary.productsWritten} products, ${summary.vectorsLoaded} vectors`)}
        >
          Import catalogue
        </button>
        {' '}
        <button
          type="button"
          className="plain"
          disabled={busy}
          onClick={() => runImport('Customers', importCustomers,
            (summary) => `${summary.customersWritten} customers, ${summary.interactionsWritten} interactions, `
              + `${summary.interactionsSkipped} interactions skipped, `
              + `${summary.profilesWritten} profiles, ${summary.bprCandidatesWritten} BPR candidates`)}
        >
          Import customers
        </button>
      </section>

      <section className="admin-section">
        <h2>Jobs</h2>
        {rows === null && !problem && <p>Loading jobs…</p>}
        {rows !== null && (
          <table className="policies">
            <thead>
              <tr>
                <th>Job</th>
                <th>Schedule (cron, UTC)</th>
                <th>Enabled</th>
                <th>Last succeeded</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.name}>
                  <td>
                    <code>{row.name}</code>
                    {row.dependsOn && <div className="meta">after {row.dependsOn}</div>}
                  </td>
                  <td>
                    <input
                      aria-label={`Schedule for ${row.name}`}
                      value={schedules[row.name] ?? ''}
                      placeholder="none"
                      onChange={(event) => setSchedules((current) => ({ ...current, [row.name]: event.target.value }))}
                    />
                    <button
                      type="button"
                      className="plain"
                      disabled={pending.has(row.name)}
                      onClick={() => {
                        const text = (schedules[row.name] ?? '').trim();
                        update(row, { cronExpression: text.length === 0 ? null : text });
                      }}
                    >
                      Save schedule
                    </button>
                  </td>
                  <td>
                    <input
                      type="checkbox"
                      aria-label={`Enable ${row.name}`}
                      checked={row.enabled}
                      disabled={pending.has(row.name)}
                      onChange={() => update(row, { enabled: !row.enabled })}
                    />
                  </td>
                  <td>{when(row.lastSucceededAt)}</td>
                  <td>
                    <button
                      type="button"
                      className="plain"
                      disabled={pending.has(row.name)}
                      onClick={() => runNow(row)}
                    >
                      Run now
                    </button>
                    {' '}
                    <button type="button" className="plain" onClick={() => showHistory(row)}>History</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>

      {history && (
        <section className="admin-section">
          <h2>Runs of {history.name}</h2>
          {history.runs.length === 0
            ? <p role="status">No runs yet.</p>
            : (
              <table className="policies" aria-label={`Runs of ${history.name}`}>
                <thead>
                  <tr>
                    <th>Status</th>
                    <th>Attempt</th>
                    <th>Trigger</th>
                    <th>Queued</th>
                    <th>Duration</th>
                    <th>Items</th>
                    <th>Reason or message</th>
                  </tr>
                </thead>
                <tbody>
                  {history.runs.map((run) => (
                    <tr key={run.id}>
                      <td>{run.status}</td>
                      <td>{run.attempt}</td>
                      <td>{run.triggerType}</td>
                      <td>{when(run.queuedAt)}</td>
                      <td>{duration(run)}</td>
                      <td>{run.itemsProcessed ?? '—'}</td>
                      <td>{[run.reason, run.message].filter(Boolean).join(': ') || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
        </section>
      )}
    </>
  );
}
