import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import Preferences from '../views/Preferences.jsx';
import { fail, ok, routes } from './http.js';
import { signIn } from '../session.js';

describe('Preferences', () => {
  it('shows the stated preferences', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    vi.stubGlobal('fetch', routes({
      'GET /api/me/preferences': ok({
        preferredColour: 'Black', preferredProductGroup: null, shoppingFor: 'Sport', age: 41,
      }),
    }));

    render(<Preferences />);

    expect(await screen.findByLabelText(/colour/i)).toHaveValue('Black');
    expect(screen.getByLabelText(/product group/i)).toHaveValue('');
    expect(screen.getByLabelText(/shopping for/i)).toHaveValue('Sport');
    expect(screen.getByLabelText(/age/i)).toHaveValue(41);
  });

  it('saves with PUT, sending a blank answer as null rather than an empty string', async () => {
    // PreferencesRequest: the policy engine treats null as "no preference"
    // and an empty string as a value a rule could match.
    signIn({ token: 't', role: 'CUSTOMER' });
    let sent = null;
    vi.stubGlobal('fetch', routes({
      'GET /api/me/preferences': ok({
        preferredColour: 'Black', preferredProductGroup: null, shoppingFor: 'Sport', age: null,
      }),
      'PUT /api/me/preferences': (options) => {
        sent = JSON.parse(options.body);
        return ok(sent);
      },
    }));

    render(<Preferences />);
    const colour = await screen.findByLabelText(/colour/i);
    await userEvent.clear(colour);
    await userEvent.type(screen.getByLabelText(/product group/i), '  Garment Lower body ');
    await userEvent.click(screen.getByRole('button', { name: /save/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/saved/i);
    expect(sent).toEqual({
      preferredColour: null, preferredProductGroup: 'Garment Lower body', shoppingFor: 'Sport', age: null,
    });
  });

  it('changes what the customer shops for, and their age', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    let sent = null;
    vi.stubGlobal('fetch', routes({
      'GET /api/me/preferences': ok({
        preferredColour: null, preferredProductGroup: null, shoppingFor: 'Ladieswear', age: null,
      }),
      'PUT /api/me/preferences': (options) => {
        sent = JSON.parse(options.body);
        return ok(sent);
      },
    }));

    render(<Preferences />);
    await userEvent.selectOptions(await screen.findByLabelText(/shopping for/i), 'Menswear');
    await userEvent.type(screen.getByLabelText(/age/i), '30');
    await userEvent.click(screen.getByRole('button', { name: /save/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(/saved/i);
    expect(sent).toMatchObject({ shoppingFor: 'Menswear', age: 30 });
  });

  it('shows what the API said when it refuses the preferences', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    vi.stubGlobal('fetch', routes({
      'GET /api/me/preferences': ok({
        preferredColour: null, preferredProductGroup: null, shoppingFor: 'Sport', age: null,
      }),
      'PUT /api/me/preferences': fail(400, {
        error: 'validation_failed', message: 'The request contains invalid values',
        details: { age: 'must be greater than or equal to 16' },
      }),
    }));

    render(<Preferences />);
    await userEvent.type(await screen.findByLabelText(/age/i), '12');
    await userEvent.click(screen.getByRole('button', { name: /save/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('age: must be greater than or equal to 16');
  });

  it('says when the preferences could not be loaded', async () => {
    signIn({ token: 't', role: 'CUSTOMER' });
    vi.stubGlobal('fetch', routes({ 'GET /api/me/preferences': fail(500) }));

    render(<Preferences />);

    expect(await screen.findByRole('alert')).toBeInTheDocument();
  });
});
