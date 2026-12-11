import { useState } from 'react';
import { login, problemsOf, register } from '../api.js';
import ShoppingFields, { ageOf } from './ShoppingFields.jsx';
import { signIn } from '../session.js';

/**
 * Creates a customer account, then signs in with it, so that a new customer
 * lands on their recommendations rather than on a second form asking for
 * what they just typed.
 */
export default function Register({ onSignedIn, onCancel }) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [shoppingFor, setShoppingFor] = useState('');
  const [age, setAge] = useState('');
  const [problem, setProblem] = useState(null);
  const [busy, setBusy] = useState(false);

  async function submit(event) {
    event.preventDefault();
    setProblem(null);
    setBusy(true);
    try {
      // A blank choice is sent as no value, for the backend to refuse: the
      // view states no rule of its own.
      await register(email, password, shoppingFor || null, ageOf(age));
    } catch (error) {
      // The API's own words: it states its rules correctly (a password's
      // limit is 72 UTF-8 bytes, not characters), so they are not restated.
      setProblem(problemsOf(error, 'The account could not be created').join(' '));
      setBusy(false);
      return;
    }
    // Registered. Whatever happens now, the account exists, and saying
    // otherwise would send the user back here into a duplicate-email error
    // (defect 44).
    try {
      const response = await login(email, password);
      signIn({ token: response.token, role: response.role });
      onSignedIn();
    } catch {
      setProblem('Your account was created, but signing in failed. Go back to sign in and use it there.');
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
      <ShoppingFields
        shoppingFor={shoppingFor}
        age={age}
        onShoppingFor={setShoppingFor}
        onAge={setAge}
      />
      <button className="primary" type="submit" disabled={busy}>
        Create account
      </button>
      <button className="plain" type="button" onClick={onCancel}>
        Back to sign in
      </button>
    </form>
  );
}
