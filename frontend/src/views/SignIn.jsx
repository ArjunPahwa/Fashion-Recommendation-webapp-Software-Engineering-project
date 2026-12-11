import { useState } from 'react';
import { login } from '../api.js';
import { signIn } from '../session.js';

export default function SignIn({ onSignedIn, onRegister }) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [refused, setRefused] = useState(false);
  const [busy, setBusy] = useState(false);

  async function submit(event) {
    event.preventDefault();
    setRefused(false);
    setBusy(true);
    try {
      const response = await login(email, password);
      signIn({ token: response.token, role: response.role });
      onSignedIn();
    } catch {
      // Deliberately not "unknown email" or "wrong password". The API makes
      // those two indistinguishable in both body and timing so that an
      // attacker cannot discover which addresses are registered; a more
      // helpful message here would hand back what the backend withholds.
      setRefused(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="signin" onSubmit={submit}>
      <h1>Sign in</h1>
      {refused && <p role="alert">Those credentials were not accepted.</p>}
      <label>
        Email
        <input
          type="email"
          value={email}
          autoComplete="username"
          onChange={(event) => setEmail(event.target.value)}
        />
      </label>
      <label>
        Password
        <input
          type="password"
          value={password}
          autoComplete="current-password"
          onChange={(event) => setPassword(event.target.value)}
        />
      </label>
      <button className="primary" type="submit" disabled={busy}>
        Sign in
      </button>
      {onRegister && (
        <button className="plain" type="button" onClick={onRegister}>
          Create an account
        </button>
      )}
    </form>
  );
}
