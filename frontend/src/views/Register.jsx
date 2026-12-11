import { useState } from 'react';
import { login, register } from '../api.js';
import { signIn } from '../session.js';

/**
 * Creates a customer account, then signs in with it, so that a new customer
 * lands on their recommendations rather than on a second form asking for
 * what they just typed.
 */
export default function Register({ onSignedIn, onCancel }) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [problem, setProblem] = useState(null);
  const [busy, setBusy] = useState(false);

  async function submit(event) {
    event.preventDefault();
    setProblem(null);
    setBusy(true);
    try {
      await register(email, password);
      const response = await login(email, password);
      signIn({ token: response.token, role: response.role });
      onSignedIn();
    } catch (error) {
      // 409 is the API's own answer, so naming it gives nothing away that
      // the API does not already say. 400 is RegistrationRequest's rules.
      if (error.status === 409) {
        setProblem('That email is already registered. Sign in instead.');
      } else if (error.status === 400) {
        setProblem('Use a valid email and a password of 12 to 72 characters.');
      } else {
        setProblem('The account could not be created.');
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="signin" onSubmit={submit}>
      <h1>Create account</h1>
      {problem && <p role="alert">{problem}</p>}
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
          autoComplete="new-password"
          onChange={(event) => setPassword(event.target.value)}
        />
      </label>
      <button className="primary" type="submit" disabled={busy}>
        Create account
      </button>
      <button className="plain" type="button" onClick={onCancel}>
        Back to sign in
      </button>
    </form>
  );
}
