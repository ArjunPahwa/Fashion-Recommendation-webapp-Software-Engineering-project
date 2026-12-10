import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import SignIn from '../views/SignIn.jsx';
import { ok, fail } from './http.js';
import * as session from '../session.js';

describe('SignIn', () => {
  it('stores the token and the role returned by the API', async () => {
    const fetch = vi.fn().mockResolvedValue(ok({
      token: 'a-token', tokenType: 'Bearer', expiresInSeconds: 3600,
      customerId: '11111111-1111-1111-1111-111111111111', role: 'CUSTOMER',
    }));
    vi.stubGlobal('fetch', fetch);
    const onSignedIn = vi.fn();

    render(<SignIn onSignedIn={onSignedIn} />);
    await userEvent.type(screen.getByLabelText(/email/i), 'demo@example.invalid');
    await userEvent.type(screen.getByLabelText(/password/i), 'a-long-password');
    await userEvent.click(screen.getByRole('button', { name: /sign in/i }));

    expect(fetch).toHaveBeenCalledWith('/api/auth/login', expect.objectContaining({
      method: 'POST',
    }));
    expect(session.token()).toBe('a-token');
    expect(session.role()).toBe('CUSTOMER');
    expect(onSignedIn).toHaveBeenCalled();
  });

  it('shows a message and stores nothing when the credentials are refused', async () => {
    // The API deliberately cannot say whether the email or the password was
    // wrong, so neither can this. A message naming which one would undo the
    // indistinguishability the backend goes to some trouble to preserve.
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(fail(401)));

    render(<SignIn onSignedIn={vi.fn()} />);
    await userEvent.type(screen.getByLabelText(/email/i), 'nobody@example.invalid');
    await userEvent.type(screen.getByLabelText(/password/i), 'wrong-password');
    await userEvent.click(screen.getByRole('button', { name: /sign in/i }));

    expect(await screen.findByRole('alert')).toBeInTheDocument();
    expect(session.isSignedIn()).toBe(false);
  });
});
