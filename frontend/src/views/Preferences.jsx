import { useEffect, useState } from 'react';
import { preferences, setPreferences } from '../api.js';

// A blank answer is sent as null. PreferencesRequest: the policy engine
// treats null as "no preference" and an empty string as a value that a rule
// could match.
function answer(text) {
  const trimmed = text.trim();
  return trimmed.length === 0 ? null : trimmed;
}

export default function Preferences() {
  const [colour, setColour] = useState(null);
  const [group, setGroup] = useState('');
  const [failed, setFailed] = useState(false);
  const [saved, setSaved] = useState(false);
  const [refused, setRefused] = useState(false);

  useEffect(() => {
    let live = true;
    preferences()
      .then((stated) => {
        if (!live) return;
        setColour(stated.preferredColour ?? '');
        setGroup(stated.preferredProductGroup ?? '');
      })
      .catch(() => { if (live) setFailed(true); });
    return () => { live = false; };
  }, []);

  async function save(event) {
    event.preventDefault();
    setSaved(false);
    setRefused(false);
    try {
      await setPreferences({ preferredColour: answer(colour), preferredProductGroup: answer(group) });
      setSaved(true);
    } catch {
      setRefused(true);
    }
  }

  if (failed) {
    return <p role="alert">Your preferences could not be loaded.</p>;
  }
  if (colour === null) {
    return <p>Loading your preferences…</p>;
  }

  return (
    <form className="signin" onSubmit={save}>
      <h2>Preferences</h2>
      <p className="meta">Both are optional. Leave one blank for no preference.</p>
      <label>
        Preferred colour
        <input value={colour} onChange={(event) => { setColour(event.target.value); setSaved(false); }} />
      </label>
      <label>
        Preferred product group
        <input value={group} onChange={(event) => { setGroup(event.target.value); setSaved(false); }} />
      </label>
      <button className="primary" type="submit">Save</button>
      {saved && <p role="status">Saved.</p>}
      {refused && <p role="alert">Your preferences could not be saved.</p>}
    </form>
  );
}
