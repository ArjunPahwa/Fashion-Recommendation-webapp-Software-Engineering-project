import { useEffect, useState } from 'react';
import { policies as loadPolicies, problemsOf, setPolicyEnabled, ApiError } from '../api.js';
import PolicyEditor from './PolicyEditor.jsx';

export default function Policies() {
  const [rows, setRows] = useState(null);
  const [problem, setProblem] = useState(null);
  // undefined: no editor open; null: a new policy; an id: editing that one.
  const [editing, setEditing] = useState(undefined);

  // Ids whose toggle is in flight. A second click would send the same
  // version and come back as a conflict the administrator caused (defect 46).
  const [pending, setPending] = useState(() => new Set());
  const [stale, setStale] = useState(false);

  function load() {
    let live = true;
    loadPolicies()
      .then((result) => {
        if (!live) return;
        setRows(result);
        setProblem(null);
        setStale(false);
      })
      .catch(() => { if (live) setProblem('The policies could not be loaded.'); });
    return () => { live = false; };
  }

  useEffect(load, []);

  async function toggle(row) {
    setProblem(null);
    setPending((current) => new Set(current).add(row.id));
    try {
      // The version is the one on the row being looked at. The backend answers
      // 409 if the policy moved on since, which is the only thing stopping two
      // administrators on this screen from overwriting each other.
      const updated = await setPolicyEnabled(row.id, !row.enabled, row.version);
      setRows((current) =>
        current.map((candidate) => (candidate.id === updated.id ? updated : candidate)));
    } catch (error) {
      if (error instanceof ApiError && error.status === 409) {
        // Deliberately not retried with the fresh version: the policy changed
        // since it was read, and repeating the click would apply an intention
        // formed against a rule that no longer exists. The administrator is
        // offered a reload instead, and decides again.
        setProblem(problemsOf(error, `${row.id} could not be changed`).join(' '));
        setStale(true);
      } else {
        setProblem(problemsOf(error, `${row.id} could not be changed`).join(' '));
      }
    } finally {
      setPending((current) => {
        const next = new Set(current);
        next.delete(row.id);
        return next;
      });
    }
  }

  if (rows === null) {
    return problem
      ? <p role="alert">{problem}</p>
      : <p>Loading policies…</p>;
  }

  function saved(row) {
    setRows((current) => {
      const others = current.filter((candidate) => candidate.id !== row.id);
      return [...others, row].sort((a, b) => a.id.localeCompare(b.id));
    });
    setEditing(undefined);
  }

  return (
    <>
      {problem && (
        <p role="alert">
          {problem}
          {stale && (
            <>
              {' '}
              <button className="plain" type="button" onClick={load}>Reload</button>
            </>
          )}
        </p>
      )}
      {editing === undefined
        ? (
          <p>
            <button className="plain" type="button" onClick={() => setEditing(null)}>New policy</button>
          </p>
        )
        : (
          <PolicyEditor
            key={editing ?? 'new'}
            editing={editing}
            onSaved={saved}
            onCancel={() => setEditing(undefined)}
          />
        )}
      {rows.length === 0
        ? <p role="status">No policies yet.</p>
        : (
          <table className="policies">
            <thead>
              <tr>
                <th>Policy</th>
                <th>Scope</th>
                <th>Type</th>
                <th>Priority</th>
                <th>Enabled</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.id}>
                  <td>
                    <code>{row.id}</code>
                    <div className="meta">{row.name}</div>
                    {/*
                      policy-engine.md keeps a policy that cannot be used
                      visible, with its reasons, because an administrator has
                      to see it in order to fix it. Filtering it out here
                      would quietly undo that decision.
                    */}
                    {!row.usable && (
                      <ul className="violations">
                        {row.violations.map((violation) => (
                          <li key={`${violation.path}-${violation.code}`}>
                            {violation.path}: {violation.message}
                          </li>
                        ))}
                      </ul>
                    )}
                  </td>
                  <td>{row.scope}</td>
                  <td>{row.type}</td>
                  <td>{row.priority}</td>
                  <td>
                    <input
                      type="checkbox"
                      aria-label={`Enable ${row.id}`}
                      checked={row.enabled}
                      disabled={pending.has(row.id)}
                      onChange={() => toggle(row)}
                    />
                  </td>
                  <td>
                    <button
                      className="plain"
                      type="button"
                      aria-label={`Edit ${row.id}`}
                      onClick={() => setEditing(row.id)}
                    >
                      Edit
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
    </>
  );
}
