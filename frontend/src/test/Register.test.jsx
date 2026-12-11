import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Register from '../views/Register.jsx';
import { created, fail, ok, routes } from './http.js';
import * as session from '../session.js';

async function fillIn(email, password, { shoppingFor = 'Ladieswear', age = '' } = {}) {
  await userEvent.type(screen.getByLabelText(/email/i), email);
  await userEvent.type(screen.getByLabelText(/password/i), password);
  await userEvent.selectOptions(screen.getByLabelText(/shopping for/i), shoppingFor);
  if (age) {
    await userEvent.type(screen.getByLabelText(/age/i), age);
  }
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

  it('shows what the API said about the input, and signs nobody in', async () => {
    // Defect 47: the view does not restate the password rule. bcrypt limits
    // bytes, not characters, and the backend already says so correctly.
    vi.stubGlobal('fetch', routes({
      'POST /api/auth/register': fail(400, {
        error: 'validation_failed', message: 'The request contains invalid values',
        details: { passwordWithinBcryptLimit: 'password must be at most 72 UTF-8 bytes' },
      }),
    }));

    render(<Register onSignedIn={vi.fn()} onCancel={vi.fn()} />);
    await fillIn('new@example.invalid', 'ééééééééééééééééééééééééééééééééééééé');

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('password must be at most 72 UTF-8 bytes');
    expect(alert).not.toHaveTextContent(/12 to 72/);
    expect(session.isSignedIn()).toBe(false);
  });

  it('says when the email is already registered, in the API\'s words', async () => {
    vi.stubGlobal('fetch', routes({
      'POST /api/auth/register': fail(409, {
        error: 'duplicate_email', message: 'An account with this email already exists',
      }),
    }));

    render(<Register onSignedIn={vi.fn()} onCancel={vi.fn()} />);
    await fillIn('taken@example.invalid', 'a-long-enough-password');

    expect(await screen.findByRole('alert')).toHaveTextContent('An account with this email already exists');
  });

  it('says the account was created when only the sign-in after it failed', async () => {
    // Defect 44: "not created" would send them back to register, into a
    // duplicate-email error.
    const onSignedIn = vi.fn();
    vi.stubGlobal('fetch', routes({
      'POST /api/auth/register': created({ id: 'c1', email: 'new@example.invalid', role: 'CUSTOMER' }),
      'POST /api/auth/login': fail(503),
    }));

    render(<Register onSignedIn={onSignedIn} onCancel={vi.fn()} />);
    await fillIn('new@example.invalid', 'a-long-enough-password');

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent(/account was created/i);
    expect(alert).not.toHaveTextContent(/could not be created/i);
    expect(onSignedIn).not.toHaveBeenCalled();
  });

  it('asks what the customer is shopping for, offering the five index groups', () => {
    // Not gender: the dataset has none, and these groups are accurate to it.
    vi.stubGlobal('fetch', vi.fn());

    render(<Register onSignedIn={vi.fn()} onCancel={vi.fn()} />);

    const options = [...screen.getByLabelText(/shopping for/i).querySelectorAll('option')]
      .map((option) => option.value).filter(Boolean);
    expect(options).toEqual(['Ladieswear', 'Menswear', 'Divided', 'Baby/Children', 'Sport']);
  });

  it('sends what the customer shops for and their age', async () => {
    const fetch = routes({
      'POST /api/auth/register': created({ id: 'c1', email: 'new@example.invalid', role: 'CUSTOMER' }),
      'POST /api/auth/login': ok({ token: 'fresh', role: 'CUSTOMER' }),
    });
    vi.stubGlobal('fetch', fetch);

    render(<Register onSignedIn={vi.fn()} onCancel={vi.fn()} />);
    await fillIn('new@example.invalid', 'a-long-enough-password', { shoppingFor: 'Menswear', age: '30' });

    const [, options] = fetch.mock.calls.find(([url]) => url === '/api/auth/register');
    expect(JSON.parse(options.body)).toEqual({
      email: 'new@example.invalid', password: 'a-long-enough-password', shoppingFor: 'Menswear', age: 30,
    });
  });

  it('sends a blank age as no age', async () => {
    const fetch = routes({
      'POST /api/auth/register': created({ id: 'c1', email: 'new@example.invalid', role: 'CUSTOMER' }),
      'POST /api/auth/login': ok({ token: 'fresh', role: 'CUSTOMER' }),
    });
    vi.stubGlobal('fetch', fetch);

    render(<Register onSignedIn={vi.fn()} onCancel={vi.fn()} />);
    await fillIn('new@example.invalid', 'a-long-enough-password', { shoppingFor: 'Sport' });

    const [, options] = fetch.mock.calls.find(([url]) => url === '/api/auth/register');
    expect(JSON.parse(options.body).age).toBeNull();
  });
});
