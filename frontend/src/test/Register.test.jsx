import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Register from '../views/Register.jsx';
import { created, fail, ok, routes } from './http.js';
import * as session from '../session.js';

async function fillIn(email, password) {
  await userEvent.type(screen.getByLabelText(/email/i), email);
  await userEvent.type(screen.getByLabelText(/password/i), password);
  await userEvent.click(screen.getByRole('button', { name: /create account/i }));
}

describe('Register', () => {
  it('creates the account and then signs in with it', async () => {
    const fetch = routes({
      'POST /api/auth/register': created({ id: 'c1', email: 'new@example.invalid', role: 'CUSTOMER' }),
      'POST /api/auth/login': ok({ token: 'fresh', role: 'CUSTOMER' }),
    });
    vi.stubGlobal('fetch', fetch);
    const onSignedIn = vi.fn();

    render(<Register onSignedIn={onSignedIn} onCancel={vi.fn()} />);
    await fillIn('new@example.invalid', 'a-long-enough-password');

    expect(fetch).toHaveBeenCalledWith('/api/auth/register', expect.objectContaining({ method: 'POST' }));
    expect(session.token()).toBe('fresh');
    expect(onSignedIn).toHaveBeenCalled();
  });

  it('says what the API needs when it rejects the input, and signs nobody in', async () => {
    vi.stubGlobal('fetch', routes({ 'POST /api/auth/register': fail(400, { error: 'validation_failed' }) }));

    render(<Register onSignedIn={vi.fn()} onCancel={vi.fn()} />);
    await fillIn('new@example.invalid', 'short');

    expect(await screen.findByRole('alert')).toHaveTextContent(/12/);
    expect(session.isSignedIn()).toBe(false);
  });

  it('says when the email is already registered', async () => {
    // The API answers 409 duplicate_email, so registration already reveals
    // whether an address is in use; the view says so rather than pretending.
    vi.stubGlobal('fetch', routes({ 'POST /api/auth/register': fail(409, { error: 'duplicate_email' }) }));

    render(<Register onSignedIn={vi.fn()} onCancel={vi.fn()} />);
    await fillIn('taken@example.invalid', 'a-long-enough-password');

    expect(await screen.findByRole('alert')).toHaveTextContent(/already/i);
  });
});
