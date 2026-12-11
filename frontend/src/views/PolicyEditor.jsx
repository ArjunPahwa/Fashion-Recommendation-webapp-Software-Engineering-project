import { useEffect, useState } from 'react';
import { ApiError, createPolicy, policy as loadPolicy, updatePolicy } from '../api.js';

const SCOPES = ['PRE_RETRIEVAL', 'CANDIDATE', 'POST_RANKING'];
const TYPES = ['HARD', 'SOFT'];

/**
 * Creates a policy, or edits one starting from its stored definition.
 *
 * The rule itself is a JSON text area, by the author's decision. The backend's
 * validator is the only judge of a definition; this screen checks only that
 * the text is JSON at all, and otherwise shows the validator's violations as
 * they come back. A structured form would have been a second copy of the
 * closed schema, free to disagree with the first.
 */
export default function PolicyEditor({ editing, onSaved, onCancel }) {
  const creating = editing === null;
  const [form, setForm] = useState(creating
    ? { id: '', name: '', scope: 'CANDIDATE', type: 'SOFT', priority: '100', enabled: false, definition: '' }
    : null);
  const [version, setVersion] = useState(null);
  const [problems, setProblems] = useState([]);

  useEffect(() => {
    if (creating) return undefined;
    let live = true;
    loadPolicy(editing)
      .then((stored) => {
        if (!live) return;
        setVersion(stored.version);
        setForm({
          id: stored.id,
          name: stored.name,
          scope: stored.scope,
          type: stored.type,
          priority: String(stored.priority),
          enabled: stored.enabled,
          definition: JSON.stringify(stored.definition, null, 2),
        });
      })
      .catch(() => { if (live) setProblems([`${editing} could not be loaded.`]); });
    return () => { live = false; };
  }, [creating, editing]);

  function field(key) {
    return (event) => {
      const value = event.target.type === 'checkbox' ? event.target.checked : event.target.value;
      setForm((current) => ({ ...current, [key]: value }));
    };
  }

  async function save(event) {
    event.preventDefault();
    let definition;
    try {
      definition = JSON.parse(form.definition);
    } catch (error) {
      setProblems([`The definition is not valid JSON: ${error.message}`]);
      return;
    }
    const common = {
      name: form.name,
      scope: form.scope,
      type: form.type,
      priority: Number(form.priority),
      enabled: form.enabled,
    };
    setProblems([]);
    try {
      const saved = creating
        ? await createPolicy({ id: form.id, ...common, definition })
        : await updatePolicy(form.id, { ...common, version, definition });
      onSaved(saved);
    } catch (error) {
      setProblems(describe(error, creating));
    }
  }

  if (form === null) {
    return problems.length > 0
      ? <p role="alert">{problems[0]}</p>
      : <p>Loading the policy…</p>;
  }

  return (
    <form className="editor" onSubmit={save}>
      <h2>{creating ? 'New policy' : `Edit ${form.id}`}</h2>
      {problems.length > 0 && (
        <div role="alert">
          <ul className="violations">
            {problems.map((problem) => <li key={problem}>{problem}</li>)}
          </ul>
        </div>
      )}
      {creating && (
        <label>
          Id
          <input value={form.id} onChange={field('id')} />
        </label>
      )}
      <label>
        Name
        <input value={form.name} onChange={field('name')} />
      </label>
      <label>
        Scope
        <select value={form.scope} onChange={field('scope')}>
          {SCOPES.map((scope) => <option key={scope}>{scope}</option>)}
        </select>
      </label>
      <label>
        Type
        <select value={form.type} onChange={field('type')}>
          {TYPES.map((type) => <option key={type}>{type}</option>)}
        </select>
      </label>
      <label>
        Priority
        <input type="number" value={form.priority} onChange={field('priority')} />
      </label>
      <label className="inline">
        <input type="checkbox" checked={form.enabled} onChange={field('enabled')} />
        Enabled
      </label>
      <label>
        Definition (JSON: when and then)
        <textarea rows={12} spellCheck={false} value={form.definition} onChange={field('definition')} />
      </label>
      <div>
        <button className="primary" type="submit">Save</button>
        {' '}
        <button className="plain" type="button" onClick={onCancel}>Cancel</button>
      </div>
    </form>
  );
}

function describe(error, creating) {
  if (!(error instanceof ApiError)) {
    return ['The policy could not be saved.'];
  }
  const body = error.body ?? {};
  if (error.status === 400 && Array.isArray(body.violations)) {
    return body.violations.map((violation) => `${violation.path}: ${violation.message}`);
  }
  if (error.status === 400 && body.details) {
    return Object.entries(body.details).map(([key, message]) => `${key}: ${message}`);
  }
  if (error.status === 409) {
    return creating
      ? ['A policy with that id already exists.']
      : ['This policy was changed by someone else. Reload before saving.'];
  }
  return ['The policy could not be saved.'];
}
